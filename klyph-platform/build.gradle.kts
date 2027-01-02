import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.Family

plugins {
    id("klyph.native")
    id("klyph.publish")
}

description = "The SDL3, stb_image, stb_image_write and stb_vorbis bindings and the thin Kotlin API over them that the klyph engine is built on."

kotlin {
    explicitApi()

    // For one internal type, MappedMemory: an expect class that nativeMain actualizes with a pointer and
    // jvmMain with a FloatArray, so that MappedFloats' stores stay as fast as with a pointer.
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    // commonMain, the part of the module that needs no interop, also builds for the JVM.
    klyphJvm()

    targets.withType<KotlinNativeTarget>().configureEach {
        val target = this
        compilations.getByName("main") {
            cinterops.create("sdl3") {
                definitionFile.set(file("src/nativeInterop/cinterop/sdl3.def"))
                packageName("sdl3")
                // The SDL3 the klyph plugin found (klyph.native applies it): an include folder
                // for a desktop target, and for an iOS target the folder of its SDL3.framework,
                // whose headers the compiler finds as <SDL3/...> through -F.
                if (target.konanTarget.family == Family.IOS) {
                    compilerOpts("-F" + klyph.sdl3FrameworkDirOf(target.name).get().asFile)
                } else {
                    includeDirs(klyph.sdl3IncludeDir)
                }
            }
            // stb_image and stb_image_write, vendored; their implementations are compiled into the interop stubs.
            cinterops.create("stb") {
                definitionFile.set(file("src/nativeInterop/cinterop/stb.def"))
                packageName("stb")
                includeDirs("src/nativeInterop/c/stb")
            }
            // stb_vorbis, vendored and compiled into the interop stubs the same way.
            cinterops.create("vorbis") {
                definitionFile.set(file("src/nativeInterop/cinterop/vorbis.def"))
                packageName("vorbis")
                includeDirs("src/nativeInterop/c/stb")
            }
        }
    }

    sourceSets {
        all {
            // The module defines the platform plumbing and calls it everywhere.
            languageSettings.optIn("klyph.platform.KlyphPlatformApi")
        }
        // The common and JVM source sets have no cinterop, so naming its marker there warns.
        matching { !it.name.startsWith("common") && !it.name.startsWith("jvm") }.configureEach {
            languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// libklyphjni, the C half of the JVM target's native calls (src/jvmMain/c): for Android with the
// NDK, one library for each ABI in build/jni/<abi>/, and for this machine, for the JVM tests only,
// in build/jni/host/.
val jniSources = fileTree("src/jvmMain/c") { include("*.c") }
val stbDirectory = file("src/nativeInterop/c/stb")
val jniHeaders = files(
    fileTree("src/jvmMain/c") { include("*.h") },
    fileTree(stbDirectory) { include("stb_image.h", "stb_image_write.h", "stb_vorbis.c") },
)

val ndk = androidNdk()
val sdl3AndroidDirectory = layout.buildDirectory.dir("sdl3-android")
// Without an NDK nothing is compiled for Android, so SDL's Android package is not asked for.
val sdl3Aar = if (ndk.problem == null) klyph.sdl3AndroidAar() else null
val unpackSdl3Android = tasks.register<Sync>("unpackSdl3Android") {
    description = "Unpacks SDL's headers and libraries from its Android package."
    into(sdl3AndroidDirectory)
    includeEmptyDirs = false
    if (sdl3Aar != null) {
        from(zipTree(sdl3Aar)) {
            include("prefab/modules/SDL3-Headers/include/**")
            include("prefab/modules/SDL3-shared/libs/android.arm64-v8a/*.so")
            include("prefab/modules/SDL3-shared/libs/android.x86_64/*.so")
        }
    }
    val found = ndk.problem == null
    onlyIf("an Android NDK was found") { found }
}

val androidAbis = mapOf("arm64-v8a" to "aarch64-linux-android24", "x86_64" to "x86_64-linux-android24")
val compileAndroidJni = androidAbis.map { (abi, triple) ->
    val suffix = abi.split('-', '_').joinToString("") { part -> part.replaceFirstChar { it.uppercase() } }
    tasks.register<CompileJniTask>("compileJni$suffix") {
        description = "Compiles libklyphjni.so for Android $abi with the NDK."
        group = "build"
        dependsOn(unpackSdl3Android)
        val sdlInclude = sdl3AndroidDirectory.map { it.dir("prefab/modules/SDL3-Headers/include") }
        sources.from(jniSources)
        headers.from(jniHeaders, sdlInclude)
        includeDirectories.add(sdlInclude.map { it.asFile.path })
        systemIncludeDirectories.add(stbDirectory.path)
        libraries.from(sdl3AndroidDirectory.map { it.file("prefab/modules/SDL3-shared/libs/android.$abi/libSDL3.so") })
        compiler.set(ndk.clang.orEmpty())
        compilerVersion.set(ndk.revision.orEmpty())
        flags.set(
            jniCompileFlags + listOf(
                "--target=$triple",
                "-Wl,--no-undefined",
                "-Wl,-soname,libklyphjni.so",
                // Android phones with 16 KB memory pages load only libraries laid out for them.
                "-Wl,-z,max-page-size=16384",
                // Keeps the symbols of the compiler's own static libraries out of the exports.
                "-Wl,--exclude-libs,ALL",
            ),
        )
        output.set(layout.buildDirectory.file("jni/$abi/libklyphjni.so"))
        val found = ndk.problem == null
        onlyIf("an Android NDK was found") { found }
    }
}
val compileJni = tasks.register("compileJni") {
    description = "Compiles libklyphjni.so for every Android ABI."
    group = "build"
    dependsOn(compileAndroidJni)
    val warning = ndk.skipWarning()
    doLast { if (warning != null) logger.warn(warning) }
}
tasks.named("check") { dependsOn(compileJni) }

/** Sets what every compile for this machine has, and has the task skip where the host's library cannot be built. */
fun CompileJniTask.compileForHost(unavailable: String?) {
    flags.set(jniCompileFlags)
    compiler.set("")
    compilerVersion.set("")
    if (unavailable != null) return

    val os = providers.systemProperty("os.name").get()
    val jdkInclude = jvmTestHome().resolve("include")
    val jniPlatformInclude = jdkInclude.resolve(if (os.startsWith("Mac")) "darwin" else "linux")
    val sdlInclude = klyph.sdl3IncludeDir.get().asFile
    val sdlLibrary = checkNotNull(hostSdlLibraryOrNull())
    val sdlLibraryDirectory = sdlLibrary.parentFile
    val (command, version) = cCompiler()
    // Only SDL3's own folder: the prefix may be /usr, whose include folder holds everything.
    headers.from(jdkInclude, sdlInclude.resolve("SDL3"))
    includeDirectories.set(listOf(jdkInclude.path, jniPlatformInclude.path, sdlInclude.path))
    libraries.from(sdlLibrary)
    compiler.set(command)
    compilerVersion.set(version)
    flags.addAll("-Wl,-rpath,${sdlLibraryDirectory.path}")
    if (os.startsWith("Mac")) {
        // Without it the library records the folder it was built in.
        flags.add("-Wl,-install_name,@rpath/${output.get().asFile.name}")
    } else {
        flags.addAll("-Wl,--no-undefined", "-Wl,--exclude-libs,ALL")
    }
}

tasks.register<CompileJniTask>("compileJniHost") {
    description = "Compiles libklyphjni for this machine, which only the JVM tests load."
    group = "build"
    // Evaluated when the task graph is made, after the klyph plugin has located SDL3.
    val unavailable = hostJniUnavailableReason()
    onlyIf("the host's JNI library can be built") { task ->
        if (unavailable != null) {
            task.logger.warn(
                "klyph: libklyphjni is not built for the JVM tests: $unavailable. The JVM tests that need it are left out; " +
                    "they still run on Kotlin/Native.",
            )
        }
        unavailable == null
    }
    output.set(layout.buildDirectory.file(hostJniLibraryPath()))
    sources.from(jniSources)
    headers.from(jniHeaders)
    systemIncludeDirectories.add(stbDirectory.path)
    compileForHost(unavailable)
}

// What the JVM tests ask SDL themselves (src/jvmTest/c), in a library of its own that nothing ships.
val compileJniTestLibrary = tasks.register<CompileJniTask>("compileJniTestLibrary") {
    description = "Compiles the C of this module's JVM tests for this machine."
    val unavailable = hostJniUnavailableReason()
    onlyIf("the host's JNI library can be built") { unavailable == null }
    output.set(layout.buildDirectory.file("jni/host-test/libklyphjnitest"))
    sources.from(fileTree("src/jvmTest/c") { include("*.c") })
    compileForHost(unavailable)
    // The virtual machine finds these functions by their exported names, which no header declares.
    flags.set(flags.get() - setOf("-Wmissing-prototypes", "-Werror=missing-prototypes"))
}

// The tests that reach a native function: without the host's libklyphjni they run on Native only.
klyphJniTests(
    "klyph.platform.FilesTest",
    "klyph.platform.ImageFileTest",
    "klyph.platform.AudioFileTest",
    "klyph.platform.AudioPlaybackTest",
    "klyph.platform.VorbisStreamTest",
    "klyph.platform.EventsTest.aPumpWhoseWatchCannotBeAddedClosesItsSourceAndTouchScreensAndFails",
    "klyph.platform.EventsTest.negativeWaitIsRejected",
    "klyph.platform.EventSourceTest",
    "klyph.platform.EventSourceJvmTest",
    "klyph.platform.FingerEventsTest",
    "klyph.platform.GpuFailureTest",
    "klyph.platform.GpuResourcesTest",
    "klyph.platform.HapticDeviceTest.aPumpWithNoGamepadRumblesNothing",
    "klyph.platform.LifecycleWatchTest",
    "klyph.platform.SafeAreaTest",
    "klyph.platform.SafeAreaJvmTest",
    "klyph.platform.WindowSystemTest",
    "klyph.platform.AudioDeviceJvmTest",
    "klyph.platform.FilesJvmTest",
    "klyph.platform.JniRegistrationTest",
    "klyph.platform.LifecycleWatchJvmTest",
    "klyph.platform.MappedMemoryTest.mappingAndStoringEveryFrameAllocatesNothing",
    "klyph.platform.MappedMemoryTest.theEndOfAMappingCopiesTheFloatsWritten",
    "klyph.platform.SdlJvmTest",
)

tasks.named<Test>("jvmTest") {
    // SDL's audio driver that needs no hardware, which the native tests choose with a hint of SDL's.
    environment("SDL_AUDIO_DRIVER", "dummy")
    val testLibrary = compileJniTestLibrary.flatMap { it.output }
    dependsOn(compileJniTestLibrary)
    inputs.files(testLibrary).withPropertyName("klyphJniTestLibrary").withPathSensitivity(PathSensitivity.NONE)
    systemProperty("klyph.testLibrary", testLibrary.get().asFile.path)
}

// This is the one module that is allowed to touch native interop.
tasks.named("checkNoInteropImports") {
    enabled = false
}
