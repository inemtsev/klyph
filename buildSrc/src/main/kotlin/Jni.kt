import com.eventslooped.klyph.gradle.KlyphExtension
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import org.gradle.api.Project
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.process.ExecOperations

// The JVM target's native library, libklyphjni, built for the machine running the build so that the
// JVM tests of the engine modules can run. klyph-platform compiles it (compileJniHost); it is never
// published, and nothing but those tests loads it. Android gets its own builds with the NDK.

/** Flags every build of libklyphjni has, for Android and for the host. */
val jniCompileFlags: List<String> = listOf(
    "-shared",
    "-fPIC",
    "-O2",
    "-DNDEBUG",
    "-std=c11",
    "-Wall",
    "-Wextra",
    // A JNI function has its env and self parameters whether it needs them or not.
    "-Wno-unused-parameter",
    "-Wmissing-prototypes",
    // Each of these is a bug: a function the table in methods.h does not list, or that does not match it.
    "-Werror=missing-prototypes",
    "-Werror=implicit-function-declaration",
    "-Werror=incompatible-pointer-types",
    // Only JNI_OnLoad, which jni.h marks, is exported, and on Android SDL_main, which SDL_main.h does.
    "-fvisibility=hidden",
)

/** The path of the host's build of libklyphjni, relative to klyph-platform's build folder. */
fun Project.hostJniLibraryPath(): String =
    "jni/host/" + if (providers.systemProperty("os.name").get().startsWith("Mac")) "libklyphjni.dylib" else "libklyphjni.so"

/** The first system C compiler that answers, as its command and the first line it says about itself. */
abstract class CCompilerSource @Inject constructor(private val exec: ExecOperations) :
    ValueSource<List<String>, CCompilerSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val candidates: ListProperty<String>
    }

    override fun obtain(): List<String> {
        for (candidate in parameters.candidates.get()) {
            val output = ByteArrayOutputStream()
            val answered = runCatching {
                exec.exec {
                    commandLine(candidate, "--version")
                    standardOutput = output
                    errorOutput = ByteArrayOutputStream()
                    isIgnoreExitValue = true
                }.exitValue == 0
            }.getOrDefault(false)
            if (answered) return listOf(candidate, output.toString(Charsets.UTF_8).lineSequence().first())
        }
        return emptyList()
    }
}

/** Returns the system's C compiler and its version line, or an empty list when there is none. */
fun Project.cCompiler(): List<String> = providers.of(CCompilerSource::class.java) {
    parameters.candidates.set(listOf("cc", "clang"))
}.get()

/** Returns the home folder of the JDK that runs this project's `jvmTest`. */
fun Project.jvmTestHome(): File = tasks.named<Test>("jvmTest").get().javaLauncher.orNull
    ?.metadata?.installationPath?.asFile
    ?: File(providers.systemProperty("java.home").get())

/** Names the host's SDL3 shared library goes by, the one every linker finds first. */
fun hostSdlLibraryNames(os: String): List<String> =
    if (os.startsWith("Mac")) listOf("libSDL3.dylib", "libSDL3.0.dylib") else listOf("libSDL3.so", "libSDL3.so.0")

/**
 * Returns the host's SDL3 shared library, under the first of [hostSdlLibraryNames] its folder
 * holds, or `null` when it holds none, as an install with only `SDL3.framework` does. Call it once
 * the klyph plugin has located SDL3.
 */
fun Project.hostSdlLibraryOrNull(): File? {
    val directory = extensions.getByType<KlyphExtension>().sdl3LibraryDir.orNull?.asFile ?: return null
    return hostSdlLibraryNames(providers.systemProperty("os.name").get()).map { File(directory, it) }.firstOrNull { it.isFile }
}

/**
 * Returns why the host's build of libklyphjni cannot be made here, or `null` when it can. Call it
 * once the klyph plugin has located SDL3, after the build script has run.
 */
fun Project.hostJniUnavailableReason(): String? {
    val klyph = extensions.getByType<KlyphExtension>()
    val os = providers.systemProperty("os.name").get()
    val headers = klyph.sdl3IncludeDir.orNull?.asFile
    return when {
        providers.gradleProperty("klyph.jni.host").orNull == "false" -> "-Pklyph.jni.host=false turns it off"
        os.startsWith("Windows") -> "it is built on macOS and Linux only"
        klyph.hostTarget.get() !in klyph.configuredTargets.get() -> "the build targets leave out the host, whose SDL3 it links"
        headers == null || !File(headers, "SDL3/SDL.h").isFile -> "there is no SDL3 for the host"
        hostSdlLibraryOrNull() == null ->
            "${klyph.sdl3LibraryDir.get().asFile} holds none of ${hostSdlLibraryNames(os).joinToString()} to link against"
        cCompiler().isEmpty() -> "there is no C compiler (cc or clang)"
        !File(jvmTestHome(), "include/jni.h").isFile -> "the JDK that runs the tests has no include/jni.h"
        else -> null
    }
}

/**
 * Gives `jvmTest` the host's build of libklyphjni, built first, and a base path it can write to.
 * Where the library cannot be built, the tests [needingLibrary] (filter patterns) are left out
 * instead; they still run on Kotlin/Native.
 */
fun Project.klyphJniTests(vararg needingLibrary: String) {
    val patterns = needingLibrary.toList()
    // After the klyph plugin's own afterEvaluate, which locates SDL3 and was registered first.
    afterEvaluate {
        val available = hostJniUnavailableReason() == null
        val library = project(":klyph-platform").layout.buildDirectory.file(hostJniLibraryPath())
        // Files.basePath is the folder of the program, which for a JVM is the JDK's own.
        val basePath = layout.buildDirectory.dir("jni-base").get().asFile.path + File.separator
        tasks.named<Test>("jvmTest") {
            // Also when the library is left out, so that the reason is printed.
            dependsOn(":klyph-platform:compileJniHost")
            if (available) {
                inputs.files(library).withPropertyName("klyphJniLibrary").withPathSensitivity(PathSensitivity.NONE)
                systemProperty("java.library.path", library.get().asFile.parent)
                systemProperty("klyph.basePath", basePath)
                doFirst { File(basePath).mkdirs() }
            } else {
                filter { patterns.forEach { excludeTestsMatching(it) } }
            }
        }
    }
}
