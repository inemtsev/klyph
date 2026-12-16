package com.eventslooped.klyph.gradle

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Applies the plugin to a one-file project with a fake SDL3 prefix. Nothing is compiled: these
 * tests check the tasks the plugin registers and that configuration is cache-safe.
 */
class KlyphPluginFunctionalTest {
    private val projectDir: File = createTempDirectory("klyph-plugin-test").toFile()
    private val sdl3Prefix = File(projectDir, "fake-sdl3")

    private val hostOs = System.getProperty("os.name")
    private val hostTarget = when {
        hostOs == "Mac OS X" -> "macosArm64"
        hostOs.startsWith("Windows") -> "mingwX64"
        System.getProperty("os.arch") == "aarch64" -> "linuxArm64"
        else -> "linuxX64"
    }
    private val hostTargetTitle = hostTarget.replaceFirstChar { it.uppercase() }

    @AfterTest
    fun cleanUp() {
        projectDir.deleteRecursively()
    }

    private fun writeProject(klyphBlock: String) {
        File(sdl3Prefix, "include/SDL3").mkdirs()
        File(sdl3Prefix, "include/SDL3/SDL.h").writeText("// fake\n")
        File(sdl3Prefix, "lib").mkdirs()
        File(projectDir, "settings.gradle.kts").writeText(
            """
            dependencyResolutionManagement { repositories { mavenCentral() } }
            rootProject.name = "hello"
            """.trimIndent(),
        )
        File(projectDir, "gradle.properties").writeText("org.gradle.configuration-cache=true\n")
        File(projectDir, "build.gradle.kts").writeText(
            """
            plugins { id("com.eventslooped.klyph") }
            $klyphBlock
            """.trimIndent(),
        )
        File(projectDir, "src/nativeMain/kotlin").mkdirs()
        File(projectDir, "src/nativeMain/kotlin/Main.kt").writeText("package hello\n\nfun main() = println(\"hello\")\n")
    }

    private fun prefixBlock(): String =
        """
        klyph {
            entryPoint = "hello.main"
            sdl3Prefix = "${sdl3Prefix.invariantSeparatorsPath}"
        }
        """.trimIndent()

    private fun runner(vararg arguments: String): GradleRunner = GradleRunner.create()
        .withProjectDir(projectDir)
        .withPluginClasspath()
        .withArguments(*arguments, "--stacktrace")
        .forwardOutput()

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
                doLast { println("host: " + host.get() + ", targets: " + configured.get() + ", include: " + include.get()) }
            }
            """.trimIndent(),
        )
        val output = runner("tasks", "--all").build().output
        assertTrue(hasTask(output, "linkDebugTest$hostTargetTitle"), "The test binary's link task is missing:\n$output")
        for (task in listOf("run", "runRelease", "copyAssets", "distribute", "linkDebugExecutable$hostTargetTitle")) {
            assertFalse(hasTask(output, task), "A library registers $task:\n$output")
        }
        val described = runner("describe").build().output
        // On a Mac with Xcode a library also compiles for iOS, for the app of a game that uses it.
        val targets = if (isMac) "[$hostTarget, iosArm64, iosSimulatorArm64]" else "[$hostTarget]"
        assertContains(described, "host: $hostTarget, targets: $targets, include: ${sdl3Prefix.invariantSeparatorsPath}/include")
        assertContains(runner("describe").build().output, "Configuration cache entry reused.")
    }

    @Test
    fun noDownloadPropertyStopsWithoutSdl3() {
        writeProject("klyph { entryPoint = \"hello.main\" }")
        val output = runner("help", "-Pklyph.sdl3.ignoreSystem=true", "-Pklyph.sdl3.download=false").buildAndFail().output
        assertContains(output, "Cannot find SDL3: no include/SDL3/SDL.h under")
    }

    /** A target other than the host's, whose executables cannot link against the host's SDL3. */
    private val foreignTarget = if (hostTarget == "mingwX64") "linuxX64" else "mingwX64"
    private val foreignTargetTitle = foreignTarget.replaceFirstChar { it.uppercase() }

    private fun hasTask(output: String, task: String): Boolean = Regex("^$task - ", RegexOption.MULTILINE).containsMatchIn(output)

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

    private val isMac = hostTarget == "macosArm64"

    /** Returns a folder laid out as `SDL3.xcframework` is, with the header of each iOS framework and nothing else. */
    private fun fakeXcframework(): File {
        val xcframework = File(projectDir, "fake-sdl3/SDL3.xcframework")
        for (slice in listOf("ios-arm64", "ios-arm64_x86_64-simulator")) {
            File(xcframework, "$slice/SDL3.framework/Headers").mkdirs()
            File(xcframework, "$slice/SDL3.framework/Headers/SDL.h").writeText("// fake\n")
        }
        return xcframework
    }

    private fun useLibraryPlugin() {
        val buildFile = File(projectDir, "build.gradle.kts")
        buildFile.writeText(buildFile.readText().replace("com.eventslooped.klyph\")", "com.eventslooped.klyph.library\")"))
    }

    private val enabledTasks =
        """

        tasks.register("enabledTasks") {
            val names = providers.gradleProperty("names").map { it.split(',') }
            val enabled = provider { names.get().map { it to (tasks.findByName(it)?.enabled) } }
            doLast { println("enabled: " + enabled.get()) }
        }
        """.trimIndent()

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
        File(projectDir, "gradle.properties").writeText("org.gradle.configuration-cache=true\n")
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

    private fun iosBlock(ios: String): String =
        """
        klyph {
            entryPoint = "hello.main"
            sdl3Prefix = "${sdl3Prefix.invariantSeparatorsPath}"
            ios { $ios }
        }
        """.trimIndent()

    private val iosTasks = listOf(
        "generateIosProject",
        "assembleIosSimulator",
        "assembleIosSimulatorDebug",
        "assembleIosDevice",
        "assembleIosDeviceDebug",
        "openIosProject",
    )

    /** Returns the arguments that point the iOS targets at a fake xcframework, on a Mac; nothing elsewhere. */
    private fun xcframeworkArguments(): Array<String> =
        if (isMac) arrayOf("-Psdl3.xcframework=${fakeXcframework().invariantSeparatorsPath}") else emptyArray()

    @Test
    fun iosTasksExistWithTheBlockAndNotWithout() {
        writeProject(prefixBlock())
        val without = runner("tasks", "--all").build().output
        for (task in iosTasks) assertFalse(hasTask(without, task), "$task is registered without an ios block:\n$without")

        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val with = runner("tasks", "--all", *xcframeworkArguments()).build().output
        for (task in iosTasks) assertTrue(hasTask(with, task), "$task is missing:\n$with")
        if (isMac) {
            // The bundle id adds both iOS targets next to the host, and their executables link.
            assertTrue(hasTask(with, "linkReleaseExecutableIosArm64"), "The iosArm64 link task is missing:\n$with")
            assertTrue(hasTask(with, "linkDebugExecutableIosSimulatorArm64"), "The simulator link task is missing:\n$with")
        }
    }

    @Test
    fun generateIosProjectWritesTheProjectAndReusesTheCache() {
        if (!isMac) return
        writeProject(
            iosBlock(
                """
                bundleId = "com.example.hello"
                displayName = "Hello World"
                icon = layout.projectDirectory.file("icon.png")
                """.trimIndent(),
            ),
        )
        File(projectDir, "build.gradle.kts").appendText("\nversion = \"2.3.4-beta\"\n")
        File(projectDir, "icon.png").writeBytes(pngHeader(1024, 1024))
        File(projectDir, "assets").mkdirs()
        File(projectDir, "assets/README.md").writeText("Where the art comes from.\n")
        File(projectDir, "assets/ship.png").writeText("not really a png\n")
        val arguments = arrayOf("generateIosProject", "--configuration-cache", *xcframeworkArguments())

        val first = runner(*arguments).build().output
        assertContains(first, "Configuration cache entry stored.")
        val ios = File(projectDir, "build/klyph/ios")
        assertContains(first, "Xcode project: ${File(ios, "hello.xcodeproj").canonicalPath}")
        val project = File(ios, "hello.xcodeproj/project.pbxproj").readText()
        assertContains(project, "PRODUCT_BUNDLE_IDENTIFIER = com.example.hello;")
        assertContains(project, "INFOPLIST_KEY_CFBundleDisplayName = \"Hello World\";")
        assertContains(project, "MARKETING_VERSION = 2.3.4;")
        assertContains(project, "ASSETCATALOG_COMPILER_APPICON_NAME = AppIcon;")
        assertContains(project, "path = ${fakeXcframework().invariantSeparatorsPath};")
        assertContains(project, "build/bin/iosArm64/releaseExecutable/hello.kexe")
        assertTrue(File(ios, "Info.plist").readText().contains("CADisableMinimumFrameDurationOnPhone"))
        assertTrue(File(ios, "Assets.xcassets/AppIcon.appiconset/icon.png").isFile)
        assertTrue(File(ios, "Assets.xcassets/AppIcon.appiconset/Contents.json").isFile)
        assertTrue(File(ios, "assets/ship.png").isFile, "The assets were not copied.")
        assertFalse(File(ios, "assets/README.md").exists(), "README.md was copied although assetExcludes leaves it out.")

        val second = runner(*arguments).build().output
        assertContains(second, "Configuration cache entry reused.")
    }

    @Test
    fun aWrongIconStopsTheProject() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\"\nicon = layout.projectDirectory.file(\"icon.png\")"))
        File(projectDir, "icon.png").writeBytes(pngHeader(512, 512))
        val output = runner("generateIosProject", *xcframeworkArguments()).buildAndFail().output
        assertContains(output, "from klyph { ios { icon } } is 512 by 512 pixels. Export it at 1024 by 1024")
    }

    /** Returns whether [output] shows any link task running. */
    private fun linked(output: String): Boolean = Regex("^> Task :link", RegexOption.MULTILINE).containsMatchIn(output)

    @Test
    fun missingBundleIdStopsBeforeAnythingLinks() {
        writeProject(iosBlock("displayName = \"Hello\""))
        val output = runner("assembleIosSimulator", *xcframeworkArguments()).buildAndFail().output
        if (isMac) {
            assertContains(
                output,
                "Building an iOS app needs a bundle id. Set klyph { ios { bundleId = \"com.example.mygame\" } } in the build file.",
            )
        } else {
            assertContains(output, "iOS apps build only on a Mac with Xcode, and this machine builds $hostTarget.")
        }
        assertFalse(linked(output), "A link ran before the stop:\n$output")
    }

    @Test
    fun bundleIdPropertyWinsAndIsChecked() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val output = runner("assembleIosSimulator", "-Pklyph.ios.bundleId=my game", *xcframeworkArguments()).buildAndFail().output
        assertContains(output, "The bundle id \"my game\" from -Pklyph.ios.bundleId may hold only letters, digits, hyphens and periods")
        assertFalse(linked(output), "A link ran before the stop:\n$output")
    }

    @Test
    fun bundleIdPropertyReplacesOnlyTheIdOfABlockThatSetsOne() {
        if (!isMac) return
        // No block: the property switches nothing on.
        writeProject(prefixBlock())
        val tasks = runner("tasks", "--all", "-Pklyph.ios.bundleId=com.example.other").build().output
        for (task in iosTasks) assertFalse(hasTask(tasks, task), "$task is registered without an ios block:\n$tasks")
        assertFalse(hasTask(tasks, "linkReleaseExecutableIosArm64"), "The property added the iOS targets:\n$tasks")

        // A block without a bundle id still needs one in the build file.
        writeProject(iosBlock("displayName = \"Hello\""))
        val output = runner("generateIosProject", "-Pklyph.ios.bundleId=com.example.other", *xcframeworkArguments())
            .buildAndFail().output
        assertContains(output, "Building an iOS app needs a bundle id.")

        // A block with one takes the property's.
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        runner("generateIosProject", "-Pklyph.ios.bundleId=com.example.other", *xcframeworkArguments()).build()
        val project = File(projectDir, "build/klyph/ios/hello.xcodeproj/project.pbxproj").readText()
        assertContains(project, "PRODUCT_BUNDLE_IDENTIFIER = com.example.other;")
    }

    @Test
    fun aMissingIconNamesTheSettingAndThePath() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\"\nicon = layout.projectDirectory.file(\"art/icon.png\")"))
        val output = runner("generateIosProject", *xcframeworkArguments()).buildAndFail().output
        val icon = File(projectDir, "art/icon.png").canonicalFile.path
        assertContains(output, "The icon $icon from klyph { ios { icon } } does not exist.")
    }

    @Test
    fun generateIosProjectIgnoresXcodesFilesAndFollowsItsSettings() {
        if (!isMac) return
        fun block(displayName: String, icon: Boolean): String = iosBlock(
            "bundleId = \"com.example.hello\"\ndisplayName = \"$displayName\"" +
                if (icon) "\nicon = layout.projectDirectory.file(\"icon.png\")" else "",
        )
        writeProject(block("Hello", icon = true))
        File(projectDir, "icon.png").writeBytes(pngHeader(1024, 1024))
        val ios = File(projectDir, "build/klyph/ios")
        val pbxproj = File(ios, "hello.xcodeproj/project.pbxproj")
        fun generate(vararg extra: String): TaskOutcome? =
            runner("generateIosProject", *xcframeworkArguments(), *extra).build().task(":generateIosProject")?.outcome

        assertEquals(TaskOutcome.SUCCESS, generate())
        // What Xcode writes into the project folder when it builds or opens it.
        File(ios, "hello.xcodeproj/project.xcworkspace/x").apply { parentFile.mkdirs() }.writeText("Xcode's own\n")
        assertEquals(TaskOutcome.UP_TO_DATE, generate())

        writeProject(block("Hello Again", icon = true))
        assertEquals(TaskOutcome.SUCCESS, generate())
        assertContains(pbxproj.readText(), "INFOPLIST_KEY_CFBundleDisplayName = \"Hello Again\";")

        assertEquals(TaskOutcome.SUCCESS, generate("-Pklyph.ios.teamId=ABCDE12345"))
        assertContains(pbxproj.readText(), "DEVELOPMENT_TEAM = ABCDE12345;")

        File(projectDir, "build.gradle.kts").appendText("\nversion = \"3.1\"\n")
        assertEquals(TaskOutcome.SUCCESS, generate())
        assertContains(pbxproj.readText(), "MARKETING_VERSION = 3.1;")

        assertTrue(File(ios, "Assets.xcassets").isDirectory)
        writeProject(block("Hello Again", icon = false))
        assertEquals(TaskOutcome.SUCCESS, generate())
        assertFalse(File(ios, "Assets.xcassets").exists(), "The asset catalog stayed after the icon was removed.")
        assertFalse(pbxproj.readText().contains("ASSETCATALOG_COMPILER_APPICON_NAME"))
    }

    @Test
    fun everyXcodebuildTaskWaitsForTheOneService() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val builds = listOf("assembleIosSimulator", "assembleIosSimulatorDebug", "assembleIosDevice", "assembleIosDeviceDebug")
        File(projectDir, "build.gradle.kts").appendText(
            """

            afterEvaluate {
                val registration = gradle.sharedServices.registrations.getByName("klyphXcodebuild")
                println("xcodebuild service allows " + registration.maxParallelUsages.get())
                for (name in listOf(${builds.joinToString { "\"$it\"" }})) {
                    val service = (tasks.getByName(name).property("xcodebuildService") as Provider<*>).get()
                    println(name + " waits for it: " + (service === registration.service.get()))
                }
            }
            """.trimIndent(),
        )
        val output = runner("help", "--no-configuration-cache", "-Pklyph.ios.teamId=ABCDE12345", *xcframeworkArguments())
            .build().output
        assertContains(output, "xcodebuild service allows 1")
        for (name in builds) assertContains(output, "$name waits for it: true")
    }

    /** Returns the tasks a dry run of [task] would run, in order, without the project's path. */
    private fun plan(task: String): List<String> =
        runner(task, "--dry-run", "-Pklyph.ios.teamId=ABCDE12345", *xcframeworkArguments()).build().output.lines()
            .filter { it.endsWith(" SKIPPED") && it.startsWith(":") && !it.startsWith(":klyph-gradle-plugin") }
            .map { it.removeSuffix(" SKIPPED").substringAfterLast(':') }

    @Test
    fun phoneTasksPickThePhoneBeforeAnyLink() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val links = listOf(
            "assembleIosDevice" to "linkReleaseExecutableIosArm64",
            "assembleIosDeviceDebug" to "linkDebugExecutableIosArm64",
        )
        for ((task, link) in links) {
            val plan = plan(task)
            assertEquals(task, plan.last(), "$plan")
            for (first in listOf("generateIosProject", "selectIosDevice")) {
                assertTrue(plan.indexOf(first) in 0 until plan.indexOf(link), "$first does not run before $link: $plan")
            }
            assertFalse(plan.any { it.startsWith("link") && it != link }, "$task links more than $link: $plan")
        }
        val open = plan("openIosProject")
        for (needed in listOf("generateIosProject", "linkDebugExecutableIosArm64", "linkReleaseExecutableIosArm64")) {
            assertTrue(needed in open, "openIosProject does not run $needed: $open")
        }
        assertFalse(open.any { it.endsWith("IosSimulatorArm64") || it == "selectIosDevice" }, "openIosProject runs too much: $open")
        val simulator = plan("assembleIosSimulator")
        assertFalse("selectIosDevice" in simulator, "The simulator build asks for a phone: $simulator")
        assertFalse(simulator.any { it.startsWith("link") && it != "linkReleaseExecutableIosSimulatorArm64" }, "$simulator")
    }

    @Test
    fun missingTeamIdStopsThePhoneBuildBeforeAnythingLinks() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        for (task in listOf("assembleIosDevice", "assembleIosDeviceDebug")) {
            val output = runner(task, *xcframeworkArguments()).buildAndFail().output
            assertContains(output, "$task signs the app with your Apple team, and no team id is set.")
            assertContains(output, "klyph.ios.teamId=ABCDE12345")
            assertFalse(linked(output), "A link ran before the stop:\n$output")
        }
    }

    @Test
    fun targetsPropertyWithoutIosStopsTheIosTasks() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val output = runner("generateIosProject", "-Pklyph.targets=host").buildAndFail().output
        assertContains(output, "-Pklyph.targets leaves out iosArm64 or iosSimulatorArm64, which the iOS app tasks link.")
        val one = runner("generateIosProject", "-Pklyph.target=$hostTarget").buildAndFail().output
        assertContains(
            one,
            "-Pklyph.target names one target, and the iOS app tasks link two, iosArm64 and iosSimulatorArm64. " +
                "Drop it, or pass -Pklyph.targets=host,iosArm64,iosSimulatorArm64 instead.",
        )
    }

    @Test
    fun iosTasksOffAMacNameMacOS() {
        if (isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        // The desktop build is untouched.
        val tasks = runner("tasks", "--all").build().output
        assertTrue(hasTask(tasks, "run"), "run is missing:\n$tasks")
        val output = runner("assembleIosDevice").buildAndFail().output
        assertContains(output, "iOS apps build only on a Mac with Xcode, and this machine builds $hostTarget.")
    }

    /** Returns the first bytes of a PNG whose header says [width] by [height] pixels. */
    private fun pngHeader(width: Int, height: Int): ByteArray {
        val bytes = java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(bytes).apply {
            write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
            writeInt(13)
            writeBytes("IHDR")
            writeInt(width)
            writeInt(height)
            write(byteArrayOf(8, 2, 0, 0, 0))
        }
        return bytes.toByteArray()
    }
}
