package com.eventslooped.klyph.gradle

import org.gradle.testkit.runner.GradleRunner
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest

/**
 * A one-file project with a fake SDL3 prefix that a test applies the plugin to, with the helpers
 * the functional tests share. Nothing is compiled: the tests check the tasks the plugin
 * registers and that configuration is cache-safe.
 */
abstract class PluginFunctionalTest {
    protected val projectDir: File = createTempDirectory("klyph-plugin-test").toFile()
    protected val sdl3Prefix = File(projectDir, "fake-sdl3")

    protected val hostOs = System.getProperty("os.name")
    protected val hostTarget = when {
        hostOs == "Mac OS X" -> "macosArm64"
        hostOs.startsWith("Windows") -> "mingwX64"
        System.getProperty("os.arch") == "aarch64" -> "linuxArm64"
        else -> "linuxX64"
    }
    protected val hostTargetTitle = hostTarget.replaceFirstChar { it.uppercase() }

    @AfterTest
    fun cleanUp() {
        projectDir.deleteRecursively()
    }

    protected fun writeProject(klyphBlock: String) {
        File(sdl3Prefix, "include/SDL3").mkdirs()
        File(sdl3Prefix, "include/SDL3/SDL.h").writeText("// fake\n")
        File(sdl3Prefix, "lib").mkdirs()
        File(projectDir, "settings.gradle.kts").writeText(
            """
            dependencyResolutionManagement { repositories { mavenCentral() } }
            rootProject.name = "hello"
            """.trimIndent(),
        )
        // A test rewrites its build file between runs faster than file watching reports it, and a
        // missed change makes Gradle reuse a stale configuration cache entry.
        File(projectDir, "gradle.properties").writeText("org.gradle.configuration-cache=true\norg.gradle.vfs.watch=false\n")
        File(projectDir, "build.gradle.kts").writeText(
            """
            plugins { id("com.eventslooped.klyph") }
            $klyphBlock
            """.trimIndent(),
        )
        File(projectDir, "src/nativeMain/kotlin").mkdirs()
        File(projectDir, "src/nativeMain/kotlin/Main.kt").writeText("package hello\n\nfun main() = println(\"hello\")\n")
    }

    protected fun prefixBlock(): String =
        """
        klyph {
            entryPoint = "hello.main"
            sdl3Prefix = "${sdl3Prefix.invariantSeparatorsPath}"
        }
        """.trimIndent()

    protected fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDir)
        .withPluginClasspath()
        .withArguments(*arguments, "--stacktrace")
        .forwardOutput()


    /** A target other than the host's, whose executables cannot link against the host's SDL3. */
    protected val foreignTarget = if (hostTarget == "mingwX64") "linuxX64" else "mingwX64"
    protected val foreignTargetTitle = foreignTarget.replaceFirstChar { it.uppercase() }

    protected fun hasTask(output: String, task: String): Boolean = Regex("^$task - ", RegexOption.MULTILINE).containsMatchIn(output)


    protected val isMac = hostTarget == "macosArm64"

    /** Returns a folder laid out as `SDL3.xcframework` is, with the header of each iOS framework and nothing else. */
    protected fun fakeXcframework(): File {
        val xcframework = File(projectDir, "fake-sdl3/SDL3.xcframework")
        for (slice in listOf("ios-arm64", "ios-arm64_x86_64-simulator")) {
            File(xcframework, "$slice/SDL3.framework/Headers").mkdirs()
            File(xcframework, "$slice/SDL3.framework/Headers/SDL.h").writeText("// fake\n")
        }
        return xcframework
    }

    protected fun useLibraryPlugin() {
        val buildFile = File(projectDir, "build.gradle.kts")
        buildFile.writeText(buildFile.readText().replace("com.eventslooped.klyph\")", "com.eventslooped.klyph.library\")"))
    }

    protected val enabledTasks =
        """

        tasks.register("enabledTasks") {
            val names = providers.gradleProperty("names").map { it.split(',') }
            val enabled = provider { names.get().map { it to (tasks.findByName(it)?.enabled) } }
            doLast { println("enabled: " + enabled.get()) }
        }
        """.trimIndent()
}
