package com.eventslooped.klyph.gradle

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Checks the targets, SDL3 lookup, assets and distribution tasks the plugin registers. */
class KlyphPluginFunctionalTest : PluginFunctionalTest() {
    @Test
    fun registersRunCopyAssetsAndDistribute() {
        writeProject(prefixBlock())
        val output = runner("tasks", "--all").build().output
        for (task in listOf(
            "run",
            "runRelease",
            "copyAssets",
            "copyAssetsDebugExecutable$hostTargetTitle",
            "copyAssetsReleaseExecutable$hostTargetTitle",
            "distribute",
            "distribute$hostTargetTitle",
            "prepareDistribution$hostTargetTitle",
            "linkDebugExecutable$hostTargetTitle",
        )) {
            assertTrue(Regex("^$task - ", RegexOption.MULTILINE).containsMatchIn(output), "Task $task is missing:\n$output")
        }
        assertFalse(Regex("^fetchSdl3", RegexOption.MULTILINE).containsMatchIn(output), "fetchSdl3 is registered although the prefix has SDL3.")
    }

    @Test
    fun configurationCacheIsReused() {
        writeProject(prefixBlock())
        val first = runner("help", "--configuration-cache").build().output
        assertContains(first, "Configuration cache entry stored.")
        val second = runner("help", "--configuration-cache").build().output
        assertContains(second, "Configuration cache entry reused.")
    }

    private fun malformedScreenshot(source: String): String =
        "$source is not of the form <frame>:<path>, with the frame counted from 1, " +
            "so the game would ignore it. Pass one such as -Pklyph.screenshot=20:shot.png."

    private fun linked(output: String): Boolean = Regex("^> Task :link", RegexOption.MULTILINE).containsMatchIn(output)

    private fun withScreenshotVariable(value: String): Map<String, String> = System.getenv() + ("KLYPH_SCREENSHOT" to value)

    @Test
    fun aMalformedScreenshotStopsTheRunTasksBeforeTheLink() {
        writeProject(prefixBlock())
        val links = listOf("run" to "linkDebugExecutable$hostTargetTitle", "runRelease" to "linkReleaseExecutable$hostTargetTitle")
        for ((task, link) in links) {
            val output = runner(task, "-Pklyph.screenshot=shot.png").buildAndFail().output
            assertContains(output, malformedScreenshot("-Pklyph.screenshot=shot.png"))
            assertFalse(linked(output), "A link ran before the stop:\n$output")
            val plan = runner(task, "--dry-run").build().output.lines()
                .filter { it.endsWith(" SKIPPED") }
                .map { it.removeSuffix(" SKIPPED") }
            assertTrue(plan.indexOf(":checkRun") in 0 until plan.indexOf(":$link"), "checkRun does not come before $link: $plan")
        }
        val fromShell = runner("run").withEnvironment(withScreenshotVariable("bad")).buildAndFail().output
        assertContains(fromShell, malformedScreenshot("The environment variable KLYPH_SCREENSHOT=bad"))
        assertFalse(linked(fromShell), "A link ran before the stop:\n$fromShell")
    }

    @Test
    fun aMalformedScreenshotLeavesBuildsThatDoNotRunTheGameAlone() {
        writeProject(prefixBlock())
        runner("tasks", "--all", "-Pklyph.screenshot=shot.png").build()
        runner("help", "-Pklyph.screenshot=shot.png").build()
        runner("tasks").withEnvironment(withScreenshotVariable("bad")).build()
        val plan = runner("distribute", "--dry-run", "-Pklyph.screenshot=shot.png").build().output
        assertFalse(plan.contains(":checkRun"), "distribute runs checkRun:\n$plan")
    }

    @Test
    fun theScreenshotCheckFollowsTheValueWithTheConfigurationCache() {
        writeProject(prefixBlock())
        val first = runner("checkRun", "-Pklyph.screenshot=shot.png").buildAndFail().output
        assertContains(first, malformedScreenshot("-Pklyph.screenshot=shot.png"))
        assertContains(first, "Configuration cache entry stored.")
        assertContains(runner("checkRun", "-Pklyph.screenshot=20:shot.png").build().output, "BUILD SUCCESSFUL")
        val again = runner("checkRun", "-Pklyph.screenshot=shot.png").buildAndFail().output
        assertContains(again, "Configuration cache entry reused.")
        assertContains(again, malformedScreenshot("-Pklyph.screenshot=shot.png"))
        // The shell variable, which the run tasks read too.
        val bad = runner("checkRun").withEnvironment(withScreenshotVariable("bad")).buildAndFail().output
        assertContains(bad, malformedScreenshot("The environment variable KLYPH_SCREENSHOT=bad"))
        assertContains(runner("checkRun").withEnvironment(withScreenshotVariable("20:shot.png")).build().output, "BUILD SUCCESSFUL")
        val badAgain = runner("checkRun").withEnvironment(withScreenshotVariable("bad")).buildAndFail().output
        assertContains(badAgain, malformedScreenshot("The environment variable KLYPH_SCREENSHOT=bad"))
        // The run task reads the value at configuration; a reused entry still stops it.
        runner("run", "-Pklyph.screenshot=shot.png").buildAndFail()
        val reused = runner("run", "-Pklyph.screenshot=shot.png").buildAndFail().output
        assertContains(reused, "Configuration cache entry reused.")
        assertContains(reused, malformedScreenshot("-Pklyph.screenshot=shot.png"))
        assertFalse(linked(reused), "A link ran before the stop:\n$reused")
    }

    @Test
    fun missingEntryPointFails() {
        writeProject("klyph { sdl3Prefix = \"${sdl3Prefix.invariantSeparatorsPath}\" }")
        val output = runner("help").buildAndFail().output
        assertContains(output, "Set klyph { entryPoint = \"my.game.main\" }.")
    }

    @Test
    fun libraryHasNoExecutableOrItsTasks() {
        writeProject("klyph { sdl3Prefix = \"${sdl3Prefix.invariantSeparatorsPath}\" }")
        val buildFile = File(projectDir, "build.gradle.kts")
        buildFile.writeText(
            buildFile.readText().replace("com.eventslooped.klyph\")", "com.eventslooped.klyph.library\")") + """

            tasks.register("describe") {
                val host = klyph.hostTarget
                val configured = klyph.configuredTargets
                val include = klyph.sdl3IncludeDir.map { it.asFile.invariantSeparatorsPath }
                val library = klyph.sdl3LibraryDir.map { it.asFile.invariantSeparatorsPath }
                doLast {
                    println("host: " + host.get() + ", targets: " + configured.get() + ", include: " + include.get() + ", library: " + library.get())
                }
            }
            """.trimIndent(),
        )
        val output = runner("tasks", "--all").build().output
        assertTrue(hasTask(output, "linkDebugTest$hostTargetTitle"), "The test binary's link task is missing:\n$output")
        for (task in listOf("run", "runRelease", "copyAssets", "distribute", "linkDebugExecutable$hostTargetTitle")) {
            assertFalse(hasTask(output, task), "A library registers $task:\n$output")
        }
        // A library that names no target builds for the host alone, on a Mac with Xcode too.
        for (task in listOf("fetchSdl3Xcframework", "compileKotlinIosArm64", "compileKotlinIosSimulatorArm64")) {
            assertFalse(hasTask(output, task), "A library without ios registers $task:\n$output")
        }
        val described = runner("describe").build().output
        val prefix = sdl3Prefix.invariantSeparatorsPath
        // The fake prefix holds no library, so the folder is the one every system tries first.
        assertContains(described, "host: $hostTarget, targets: [$hostTarget], include: $prefix/include, library: $prefix/lib")
        assertContains(runner("describe").build().output, "Configuration cache entry reused.")
    }

    private val describeAar =
        """

        // Asked for while the script runs: the first call registers a task, which Gradle refuses inside register { }.
        val aar = klyph.sdl3AndroidAar()
        tasks.register("describeAar") {
            inputs.files(aar)
            val path = aar.map { it.asFile.invariantSeparatorsPath }
            doLast { println("aar: " + path.get()) }
        }
        """.trimIndent()

    /** Writes a zip at [path] under the project that holds [entries], as an `.aar` is one. */
    private fun writeAar(path: String, entries: List<String>): File {
        val aar = File(projectDir, path).apply { parentFile.mkdirs() }
        ZipOutputStream(aar.outputStream()).use { zip ->
            for (name in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.closeEntry()
            }
        }
        return aar
    }

    /** What the plugin asks of SDL's `.aar`: its header and `libSDL3.so` for both ABIs. */
    private val aarEntries = listOf(
        "prefab/modules/SDL3-Headers/include/SDL3/SDL.h",
        "prefab/modules/SDL3-shared/libs/android.arm64-v8a/libSDL3.so",
        "prefab/modules/SDL3-shared/libs/android.x86_64/libSDL3.so",
    )

    @Test
    fun aGivenAndroidAarIsUsedAsItIsWithoutAFetchTask() {
        writeProject(prefixBlock() + describeAar)
        val aar = writeAar("libs/SDL3.aar", aarEntries)
        val argument = "-Psdl3.android=libs/SDL3.aar"
        val tasks = runner("tasks", "--all", argument).build().output
        assertFalse(tasks.contains("fetchSdl3Android"), "A fetch task is registered although the .aar was given:\n$tasks")
        // Gradle resolves the settings folder, which the property's path is read against.
        assertContains(runner("describeAar", argument).build().output, "aar: ${aar.canonicalFile.invariantSeparatorsPath}")
        assertContains(runner("describeAar", argument).build().output, "Configuration cache entry reused.")
        // The file is read again when it changes, and one that is not SDL's stops the build.
        writeAar("libs/SDL3.aar", aarEntries.dropLast(1))
        val output = runner("describeAar", argument).buildAndFail().output
        assertContains(output, "is not SDL's SDL3-")
        assertContains(output, "it must be an .aar that holds ${aarEntries.joinToString()}")
    }

    @Test
    fun withoutAGivenAarTheAndroidPackageIsFetchedBeforeItIsRead() {
        writeProject(prefixBlock() + describeAar)
        val tasks = runner("tasks", "--all").build().output
        assertTrue(hasTask(tasks, "fetchSdl3Android"), "fetchSdl3Android is missing:\n$tasks")
        // A dry run, so nothing is downloaded.
        val plan = runner("describeAar", "--dry-run").build().output.lines()
            .filter { it.endsWith(" SKIPPED") }
            .map { it.removeSuffix(" SKIPPED") }
        assertTrue(plan.indexOf(":fetchSdl3Android") in 0 until plan.indexOf(":describeAar"), "fetchSdl3Android does not come first: $plan")
    }

    @Test
    fun aBuildThatNeverAsksForTheAndroidAarRegistersNoFetchForIt() {
        writeProject(prefixBlock())
        val tasks = runner("tasks", "--all").build().output
        assertFalse(tasks.contains("fetchSdl3Android"), "fetchSdl3Android is registered although nothing asked for the .aar:\n$tasks")
    }

    @Test
    fun noDownloadPropertyStopsWithoutSdl3() {
        writeProject("klyph { entryPoint = \"hello.main\" }")
        val output = runner("help", "-Pklyph.sdl3.ignoreSystem=true", "-Pklyph.sdl3.download=false").buildAndFail().output
        assertContains(output, "Cannot find SDL3: no include/SDL3/SDL.h under")
    }

    @Test
    fun foreignExecutablesNextToTheHostCompileButDoNotLink() {
        writeProject(
            prefixBlock() + """

            tasks.register("linkEnabled") {
                val enabled = provider {
                    listOf("$hostTargetTitle", "$foreignTargetTitle").map { it to tasks.getByName("linkReleaseExecutable" + it).enabled }
                }
                doLast { println("link enabled: " + enabled.get()) }
            }
            """.trimIndent(),
        )
        val arguments = arrayOf("-Pklyph.targets=host,$foreignTarget")
        val tasks = runner("tasks", "--all", *arguments).build().output
        assertTrue(hasTask(tasks, "linkReleaseExecutable$foreignTargetTitle"), "The $foreignTarget link task is missing:\n$tasks")
        assertTrue(hasTask(tasks, "distribute$hostTargetTitle"), "distribute$hostTargetTitle is missing:\n$tasks")
        assertFalse(hasTask(tasks, "distribute$foreignTargetTitle"), "distribute$foreignTargetTitle is registered although its link is off:\n$tasks")
        val enabled = runner("linkEnabled", "--no-configuration-cache", *arguments).build().output
        assertContains(enabled, "link enabled: [($hostTargetTitle, true), ($foreignTargetTitle, false)]")
    }

    @Test
    fun crossBuildWithoutTheHostLinksEverything() {
        writeProject(prefixBlock())
        val output = runner("tasks", "--all", "-Pklyph.target=$foreignTarget").build().output
        assertTrue(hasTask(output, "distribute$foreignTargetTitle"), "distribute$foreignTargetTitle is missing:\n$output")
        assertFalse(hasTask(output, "run"), "run is registered for a target that cannot run here:\n$output")
    }

    @Test
    fun libraryRunsSimulatorTestsNextToTheHost() {
        if (!isMac) return // Kotlin/Native builds iOS targets only on macOS.
        val xcframework = fakeXcframework()
        writeProject(
            "klyph { sdl3Prefix = \"${sdl3Prefix.invariantSeparatorsPath}\" }" + enabledTasks + """

            tasks.register("describe") {
                val all = klyph.allTargets
                val configured = klyph.configuredTargets
                val phone = klyph.sdl3FrameworkDirOf("iosArm64").map { it.asFile.invariantSeparatorsPath }
                val simulator = klyph.sdl3FrameworkDirOf("iosSimulatorArm64").map { it.asFile.invariantSeparatorsPath }
                doLast {
                    println("all: " + all.get() + ", targets: " + configured.get() + ", frameworks: " + phone.get() + " " + simulator.get())
                }
            }
            """.trimIndent(),
        )
        useLibraryPlugin()
        val arguments = arrayOf("-Pklyph.targets=all", "-Psdl3.xcframework=${xcframework.invariantSeparatorsPath}")
        val tasks = runner("tasks", "--all", *arguments).build().output
        assertFalse(tasks.contains("fetchSdl3"), "A fetch task is registered although SDL3 and the xcframework were given:\n$tasks")
        val names =
            "linkDebugTestMacosArm64,linkDebugTestIosSimulatorArm64,linkDebugTestIosArm64,linkDebugTestMingwX64,iosSimulatorArm64Test"
        val enabled = runner("enabledTasks", "-Pnames=$names", "--no-configuration-cache", *arguments).build().output
        assertContains(
            enabled,
            "enabled: [(linkDebugTestMacosArm64, true), (linkDebugTestIosSimulatorArm64, true), (linkDebugTestIosArm64, false), " +
                "(linkDebugTestMingwX64, false), (iosSimulatorArm64Test, true)]",
        )
        val six = "[macosArm64, linuxX64, linuxArm64, mingwX64, iosArm64, iosSimulatorArm64]"
        val described = runner("describe", *arguments).build().output
        val path = xcframework.invariantSeparatorsPath
        assertContains(described, "all: $six, targets: $six, frameworks: $path/ios-arm64 $path/ios-arm64_x86_64-simulator")
        assertContains(runner("describe", *arguments).build().output, "Configuration cache entry reused.")
    }

    /** Writes a library whose klyph block sets [targets] and prints the targets it configures. */
    private fun writeLibrary(targets: String) {
        writeProject(
            "klyph {\n    sdl3Prefix = \"${sdl3Prefix.invariantSeparatorsPath}\"\n    targets = $targets\n}" + enabledTasks + """

            tasks.register("describe") {
                val configured = klyph.configuredTargets
                doLast { println("targets: " + configured.get()) }
            }
            """.trimIndent(),
        )
        useLibraryPlugin()
    }

    @Test
    fun libraryOptsInToIosWhereItCanBeBuilt() {
        writeLibrary("listOf(\"host\", \"ios\")")
        val tasks = runner("tasks", "--all").build().output
        val described = runner("describe").build().output
        if (isMac) {
            // This Mac has Xcode, as every Mac that runs these tests must.
            assertContains(described, "targets: [$hostTarget, iosArm64, iosSimulatorArm64]")
            assertTrue(hasTask(tasks, "fetchSdl3Xcframework"), "fetchSdl3Xcframework is missing:\n$tasks")
            assertTrue(hasTask(tasks, "compileKotlinIosArm64"), "The iosArm64 compile is missing:\n$tasks")
            // ios alone compiles the simulator's tests; naming the target runs them.
            val names = "linkDebugTestIosSimulatorArm64,iosSimulatorArm64Test"
            val off = runner("enabledTasks", "-Pnames=$names", "--no-configuration-cache").build().output
            assertContains(off, "enabled: [(linkDebugTestIosSimulatorArm64, false), (iosSimulatorArm64Test, false)]")
            val on = runner("enabledTasks", "-Pnames=$names", "-Pklyph.targets=host,iosSimulatorArm64", "--no-configuration-cache")
                .build().output
            assertContains(on, "enabled: [(linkDebugTestIosSimulatorArm64, true), (iosSimulatorArm64Test, true)]")
        } else {
            // Off a Mac the same build file builds for the host alone, with no error.
            assertContains(described, "targets: [$hostTarget]")
            assertFalse(hasTask(tasks, "fetchSdl3Xcframework"), "fetchSdl3Xcframework is registered off a Mac:\n$tasks")
        }
    }

    @Test
    fun libraryOptedInToIosOnAMacWithoutXcodeBuildsForTheHost() {
        if (!isMac) return
        writeLibrary("listOf(\"host\", \"ios\")")
        // A developer folder that does not exist makes xcrun fail as on a Mac with no Xcode.
        val environment = System.getenv() + ("DEVELOPER_DIR" to File(projectDir, "no-xcode").path)
        val described = runner("describe").withEnvironment(environment).build().output
        assertContains(described, "targets: [$hostTarget]")
        val tasks = runner("tasks", "--all").withEnvironment(environment).build().output
        assertFalse(hasTask(tasks, "fetchSdl3Xcframework"), "fetchSdl3Xcframework is registered without Xcode:\n$tasks")
        writeLibrary("listOf(\"ios\")")
        val alone = runner("describe").withEnvironment(environment).buildAndFail().output
        assertContains(alone, "No klyph target is selected: ios selects iosArm64 and iosSimulatorArm64 only on a Mac with Xcode's")
    }

    @Test
    fun gameCompilesIosNextToTheHostAndLinksItAlone() {
        if (!isMac) return
        val xcframework = fakeXcframework()
        writeProject("klyph { entryPoint = \"hello.main\" }" + enabledTasks)
        val given = "-Psdl3.xcframework=${xcframework.invariantSeparatorsPath}"
        val names =
            "linkDebugExecutableMacosArm64,linkDebugExecutableIosSimulatorArm64,linkDebugTestIosSimulatorArm64,iosSimulatorArm64Test"
        val beside = arrayOf("-Pklyph.targets=host,iosSimulatorArm64", "-Psdl3.prefix=${sdl3Prefix.invariantSeparatorsPath}", given)
        val enabled = runner("enabledTasks", "-Pnames=$names", "--no-configuration-cache", *beside).build().output
        assertContains(
            enabled,
            "enabled: [(linkDebugExecutableMacosArm64, true), (linkDebugExecutableIosSimulatorArm64, false), " +
                "(linkDebugTestIosSimulatorArm64, false), (iosSimulatorArm64Test, false)]",
        )
        // Alone, an iOS target is a cross build: everything links, and the desktop SDL3 is not looked for.
        val alone = arrayOf("-Pklyph.target=iosArm64", "-Pklyph.sdl3.ignoreSystem=true", "-Pklyph.sdl3.download=false", given)
        val tasks = runner("tasks", "--all", *alone).build().output
        assertTrue(hasTask(tasks, "linkReleaseExecutableIosArm64"), "The iosArm64 link task is missing:\n$tasks")
        val absent = listOf("run", "distribute", "distributeIosArm64", "prepareDistributionIosArm64", "fetchSdl3", "fetchSdl3Xcframework")
        for (task in absent) {
            assertFalse(hasTask(tasks, task), "An iOS build registers $task:\n$tasks")
        }
        val linked = runner("enabledTasks", "-Pnames=linkReleaseExecutableIosArm64", "--no-configuration-cache", *alone).build().output
        assertContains(linked, "enabled: [(linkReleaseExecutableIosArm64, true)]")
    }

    @Test
    fun iosWithoutAnXcframeworkFetchesItWhateverTheDownloadProperty() {
        if (!isMac) return
        writeProject(prefixBlock())
        val tasks = runner("tasks", "--all", "-Pklyph.targets=host,iosArm64", "-Pklyph.sdl3.download=false").build().output
        assertTrue(hasTask(tasks, "fetchSdl3Xcframework"), "fetchSdl3Xcframework is missing:\n$tasks")
        assertFalse(hasTask(tasks, "fetchSdl3"), "fetchSdl3 is registered although the prefix has SDL3:\n$tasks")
    }

    @Test
    fun xcframeworkPropertyWithoutTheIosFrameworksFails() {
        if (!isMac) return
        writeProject(prefixBlock())
        val empty = File(projectDir, "not-an-xcframework").apply { mkdirs() }
        val output = runner("help", "-Pklyph.target=iosArm64", "-Psdl3.xcframework=${empty.invariantSeparatorsPath}").buildAndFail().output
        assertContains(output, "-Psdl3.xcframework=${empty.path} is not SDL's SDL3.xcframework")
    }

    @Test
    fun iosTargetsStayOffOtherHosts() {
        if (isMac) return
        writeProject(
            prefixBlock() + """

            tasks.register("describe") {
                val all = klyph.allTargets
                val configured = klyph.configuredTargets
                doLast { println("all: " + all.get() + ", targets: " + configured.get()) }
            }
            """.trimIndent(),
        )
        val desktop = "[macosArm64, linuxX64, linuxArm64, mingwX64]"
        assertContains(runner("describe", "-Pklyph.targets=all").build().output, "all: $desktop, targets: $desktop")
        val output = runner("help", "-Pklyph.target=iosArm64").buildAndFail().output
        assertContains(output, "Cannot build iosArm64 on this machine: an iOS target needs macOS, and this host builds $hostTarget.")
    }

    @Test
    fun bothTargetPropertiesFail() {
        writeProject(prefixBlock())
        val output = runner("help", "-Pklyph.targets=host", "-Pklyph.target=$foreignTarget").buildAndFail().output
        assertContains(output, "Set klyph.targets or klyph.target, not both: klyph.targets=host, klyph.target=$foreignTarget.")
    }

    @Test
    fun assetSyncLeavesTheReadmeOut() {
        writeProject(prefixBlock())
        File(projectDir, "assets/sounds").mkdirs()
        File(projectDir, "assets/README.md").writeText("Where the art comes from.\n")
        File(projectDir, "assets/ship.png").writeText("not really a png\n")
        File(projectDir, "assets/sounds/shot.wav").writeText("not really a wav\n")
        val copied = File(projectDir, "build/bin/$hostTarget/debugExecutable/assets")
        val sync = "copyAssetsDebugExecutable$hostTargetTitle"

        runner(sync).build()
        assertTrue(File(copied, "ship.png").isFile, "ship.png was not copied.")
        assertTrue(File(copied, "sounds/shot.wav").isFile, "sounds/shot.wav was not copied.")
        assertFalse(File(copied, "README.md").exists(), "README.md was copied although assetExcludes leaves it out.")

        File(projectDir, "build.gradle.kts").appendText("\nklyph { assetExcludes = listOf(\"*.png\") }\n")
        runner(sync).build()
        assertTrue(File(copied, "README.md").isFile, "README.md was not copied once assetExcludes no longer names it.")
        assertFalse(File(copied, "ship.png").exists(), "ship.png was copied although assetExcludes names *.png.")
    }

    @Test
    fun blankPrefixPropertyIsIgnoredAndOthersNameTheirSource() {
        writeProject(prefixBlock())
        val blank = runner("help", "-Psdl3.prefix=").build().output
        assertFalse(blank.contains("has no include/SDL3/SDL.h"), "A blank -Psdl3.prefix logged a warning:\n$blank")
        val missing = File(projectDir, "no-sdl3").invariantSeparatorsPath
        val wrong = runner("help", "-Psdl3.prefix=$missing").build().output
        assertContains(wrong, "klyph: SDL3 prefix $missing from -Psdl3.prefix has no include/SDL3/SDL.h; looking further.")
    }

    @Test
    fun oneFetchForEveryProjectOfTheBuild() {
        if (hostTarget.startsWith("linux")) return // Linux has no SDL3 release to download.
        File(projectDir, "settings.gradle.kts").writeText(
            """
            dependencyResolutionManagement { repositories { mavenCentral() } }
            rootProject.name = "games"
            include("first", "second")
            """.trimIndent(),
        )
        // A test rewrites its build file between runs faster than file watching reports it, and a
        // missed change makes Gradle reuse a stale configuration cache entry.
        File(projectDir, "gradle.properties").writeText("org.gradle.configuration-cache=true\norg.gradle.vfs.watch=false\n")
        for (game in listOf("first", "second")) {
            File(projectDir, "$game/src/nativeMain/kotlin").mkdirs()
            File(projectDir, "$game/src/nativeMain/kotlin/Main.kt").writeText("package $game\n\nfun main() = println(\"$game\")\n")
            File(projectDir, "$game/build.gradle.kts").writeText(
                """
                plugins { id("com.eventslooped.klyph") }
                klyph { entryPoint = "$game.main" }
                """.trimIndent(),
            )
        }
        val output = runner("tasks", "--all", "-Pklyph.sdl3.ignoreSystem=true").build().output
        val fetches = Regex("^(\\S*:)?fetchSdl3 - ", RegexOption.MULTILINE).findAll(output).map { it.value }.toList()
        assertEquals(listOf("fetchSdl3 - "), fetches, "Expected one fetchSdl3, on the root project:\n$output")
        assertTrue(hasTask(output, "first:linkDebugExecutable$hostTargetTitle"), "first has no link task:\n$output")
        assertTrue(hasTask(output, "second:linkDebugExecutable$hostTargetTitle"), "second has no link task:\n$output")
    }

    @Test
    fun noSdl3RegistersFetchOrNamesLinuxPackages() {
        writeProject(
            """
            klyph { entryPoint = "hello.main" }
            """.trimIndent(),
        )
        val arguments = arrayOf("tasks", "--all", "-Pklyph.sdl3.ignoreSystem=true")
        if (hostTarget.startsWith("linux")) {
            val output = runner(*arguments).buildAndFail().output
            assertContains(output, "libsdl3-dev")
        } else {
            val output = runner(*arguments).build().output
            assertTrue(Regex("^fetchSdl3 - ", RegexOption.MULTILINE).containsMatchIn(output), "fetchSdl3 is missing:\n$output")
        }
    }
}
