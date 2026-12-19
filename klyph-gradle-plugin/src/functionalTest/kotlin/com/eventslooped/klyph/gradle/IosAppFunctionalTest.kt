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

/** Checks the iOS app tasks: when they exist, what they stop with, and how they are wired. */
class IosAppFunctionalTest : PluginFunctionalTest() {
    private fun iosBlock(ios: String): String =
        """
        klyph {
            entryPoint = "hello.main"
            sdl3Prefix = "${sdl3Prefix.invariantSeparatorsPath}"
            ios { $ios }
        }
        """.trimIndent()

    private val iosTasks = listOf(
        "checkIosSetup",
        "generateIosProject",
        "assembleIosSimulator",
        "assembleIosSimulatorDebug",
        "assembleIosDevice",
        "assembleIosDeviceDebug",
        "runIosDevice",
        "runIosDeviceDebug",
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
                orientation = portrait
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
        assertContains(project, "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone = UIInterfaceOrientationPortrait;")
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
    fun aBlankBundleIdPropertyLeavesTheBuildFilesIdAndItsName() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"my game\""))
        val output = runner("assembleIosSimulator", "-Pklyph.ios.bundleId=", *xcframeworkArguments()).buildAndFail().output
        assertContains(output, "The bundle id \"my game\" from klyph { ios { bundleId } } may hold only")
    }

    @Test
    fun iosExecutablesLinkOnlyWhenTheBuildCanMakeAnApp() {
        if (!isMac) return
        val names = "linkReleaseExecutableIosArm64,linkDebugExecutableIosSimulatorArm64"
        fun enabled(ios: String, vararg arguments: String): String {
            writeProject(iosBlock(ios) + enabledTasks)
            val output = runner("enabledTasks", "-Pnames=$names", "--no-configuration-cache", *arguments, *xcframeworkArguments())
                .build().output
            return output.lines().first { it.startsWith("enabled: ") }
        }
        // No team id stops only the phone builds; the simulator builds and openIosProject still link.
        val on = "enabled: [(linkReleaseExecutableIosArm64, true), (linkDebugExecutableIosSimulatorArm64, true)]"
        assertEquals(on, enabled("bundleId = \"com.example.hello\""))
        // A stop replaces every iOS app task, so nothing would use the executables.
        val off = "enabled: [(linkReleaseExecutableIosArm64, false), (linkDebugExecutableIosSimulatorArm64, false)]"
        assertEquals(off, enabled("bundleId = \"my game\""))
        assertEquals(off, enabled("bundleId = \"com.example.hello\"", "-Pklyph.ios.bundleId=my game"))
        assertFalse("true" in enabled("displayName = \"Hello\""), "A block without a bundle id links the iOS executables.")
    }

    @Test
    fun theTeamIdPropertyWinsOverTheBuildFile() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\"\nteamId = \"OWNERTEAM1\""))
        val pbxproj = File(projectDir, "build/klyph/ios/hello.xcodeproj/project.pbxproj")
        runner("generateIosProject", *xcframeworkArguments()).build()
        assertContains(pbxproj.readText(), "DEVELOPMENT_TEAM = OWNERTEAM1;")
        // A contributor signs the owner's project with their own team.
        runner("generateIosProject", "-Pklyph.ios.teamId=ABCDE12345", *xcframeworkArguments()).build()
        assertContains(pbxproj.readText(), "DEVELOPMENT_TEAM = ABCDE12345;")
        // A blank property counts as not set.
        runner("generateIosProject", "-Pklyph.ios.teamId=", *xcframeworkArguments()).build()
        assertContains(pbxproj.readText(), "DEVELOPMENT_TEAM = OWNERTEAM1;")
        // A wrong id names the place it came from.
        val output = runner("generateIosProject", "-Pklyph.ios.teamId=My Team", *xcframeworkArguments()).buildAndFail().output
        assertContains(output, "The team id \"My Team\" from the Gradle property klyph.ios.teamId is not ten")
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
        assertContains(pbxproj.readText(), "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone = \"UIInterfaceOrientationLandscapeLeft")

        // The names are offered inside the block, so `any` needs no import or quotes.
        val icon = "icon = layout.projectDirectory.file(\"icon.png\")"
        writeProject(iosBlock("bundleId = \"com.example.hello\"\ndisplayName = \"Hello Again\"\n$icon\norientation = any"))
        assertEquals(TaskOutcome.SUCCESS, generate())
        val anyWay = "\"UIInterfaceOrientationPortrait UIInterfaceOrientationLandscapeLeft"
        assertContains(pbxproj.readText(), "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone = $anyWay")
        writeProject(block("Hello Again", icon = true))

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
    fun orientationNamesWorkInAGroovyBuildFile() {
        if (!isMac) return
        writeProject("")
        File(projectDir, "build.gradle.kts").delete()
        // Groovy has a method `any` on every object; the extension's property must still win.
        File(projectDir, "build.gradle").writeText(
            """
            plugins { id 'com.eventslooped.klyph' }
            klyph {
                entryPoint = 'hello.main'
                sdl3Prefix = '${sdl3Prefix.invariantSeparatorsPath}'
                ios {
                    bundleId = 'com.example.hello'
                    orientation = any
                }
            }
            """.trimIndent(),
        )
        runner("generateIosProject", *xcframeworkArguments()).build()
        val project = File(projectDir, "build/klyph/ios/hello.xcodeproj/project.pbxproj").readText()
        val anyWay = "\"UIInterfaceOrientationPortrait UIInterfaceOrientationLandscapeLeft"
        assertContains(project, "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone = $anyWay")
        assertFalse(project.contains("UIRequiresFullScreen"))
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

    @Test
    fun phoneRunsTakeTurnsThroughOneService() {
        if (!isMac) return
        // Without it, a root runIosDevice in a build of several games, or both run tasks in one
        // command, would start two apps at once on the same phone.
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val runs = listOf("runIosDevice", "runIosDeviceDebug")
        File(projectDir, "build.gradle.kts").appendText(
            """

            afterEvaluate {
                val registration = gradle.sharedServices.registrations.getByName("klyphIosDeviceRun")
                println("phone run service allows " + registration.maxParallelUsages.get())
                for (name in listOf(${runs.joinToString { "\"$it\"" }})) {
                    val service = (tasks.getByName(name).property("deviceRunService") as Provider<*>).get()
                    println(name + " waits for it: " + (service === registration.service.get()))
                }
            }
            """.trimIndent(),
        )
        val output = runner("help", "--no-configuration-cache", "-Pklyph.ios.teamId=ABCDE12345", *xcframeworkArguments())
            .build().output
        assertContains(output, "phone run service allows 1")
        for (name in runs) assertContains(output, "$name waits for it: true")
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
    fun runTasksBuildTheAppFirstAndCheckTheirPropertiesBeforeAnything() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        for ((task, assemble, link) in listOf(
            Triple("runIosDevice", "assembleIosDevice", "linkReleaseExecutableIosArm64"),
            Triple("runIosDeviceDebug", "assembleIosDeviceDebug", "linkDebugExecutableIosArm64"),
        )) {
            val plan = plan(task)
            assertEquals(listOf(assemble, task), plan.takeLast(2), "$plan")
            assertEquals("checkIosRun", plan.first(), "$plan")
            assertTrue(plan.indexOf("selectIosDevice") < plan.indexOf(link), "$plan")
            // Nothing about the lock stops a run before the build: the launch waits for the unlock.
            assertFalse("checkIosPhoneUnlocked" in plan, "$plan")
            assertFalse(plan.any { it.startsWith("link") && it != link }, "$task links more than $link: $plan")
        }
    }

    @Test
    fun runTasksWorkWithTheConfigurationCache() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val arguments = arrayOf(
            "runIosDevice", "--dry-run", "--configuration-cache", "-Pklyph.ios.teamId=ABCDE12345", "-Pklyph.frames=300",
            *xcframeworkArguments(),
        )
        assertContains(runner(*arguments).build().output, "Configuration cache entry stored.")
        assertContains(runner(*arguments).build().output, "Configuration cache entry reused.")
    }

    @Test
    fun anAbsoluteScreenshotPathStopsTheRunBeforeAnything() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val output = runner(
            "runIosDevice", "-Pklyph.ios.teamId=ABCDE12345", "-Pklyph.screenshot=20:/tmp/shot.png", *xcframeworkArguments(),
        ).buildAndFail().output
        assertContains(output, "klyph.screenshot=20:/tmp/shot.png saves to a path on this Mac, which an app on a phone cannot write to.")
        assertContains(output, "-Pklyph.screenshot=20:shot.png")
        assertFalse(linked(output), "A link ran before the stop:\n$output")
        assertFalse(output.contains("> Task :selectIosDevice"), "The phone was asked for before the stop:\n$output")
    }

    @Test
    fun missingTeamIdStopsThePhoneBuildBeforeAnythingLinks() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        for (task in listOf("assembleIosDevice", "assembleIosDeviceDebug", "runIosDevice", "runIosDeviceDebug")) {
            val output = runner(task, *xcframeworkArguments()).buildAndFail().output
            assertContains(output, "$task signs the app with your Apple team, and no team id is set.")
            // The keychain decides which hint comes: a line per team, or how to get a certificate.
            assertContains(output, "klyph.ios.teamId=")
            assertContains(output, "~/.gradle/gradle.properties")
            assertFalse(linked(output), "A link ran before the stop:\n$output")
        }
        val plain = runner("assembleIosSimulator", "--dry-run", *xcframeworkArguments()).build().output
        assertFalse(plain.contains("signs the app with your Apple team"), plain)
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
            "-Pklyph.target leaves out iosArm64 or iosSimulatorArm64, which the iOS app tasks link. " +
                "Drop it, or pass -Pklyph.targets=host,ios instead.",
        )
    }

    @Test
    fun iosTasksOffAMacNameMacOS() {
        if (isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        // The desktop build is untouched.
        val tasks = runner("tasks", "--all").build().output
        assertTrue(hasTask(tasks, "run"), "run is missing:\n$tasks")
        for (task in listOf("assembleIosDevice", "runIosDevice", "checkIosSetup")) {
            val output = runner(task).buildAndFail().output
            assertContains(output, "iOS apps build only on a Mac with Xcode, and this machine builds $hostTarget.")
        }
    }

    /** The requirement names of checkIosSetup, in the order it prints them. */
    private val requirements = listOf(
        "Mac", "Xcode selected", "Xcode version", "iPhone SDK", "Signing certificate", "Team id", "iPhone", "Developer Mode",
        "Phone lock", "Provisioning profile",
    )

    /** Returns where each requirement's line starts in [output], which must hold them all, in order. */
    private fun assertEveryLine(output: String) {
        val positions = requirements.map { requirement ->
            Regex("^(ok|FAIL|UNKNOWN|note) +${Regex.escape(requirement)}(:| of )", RegexOption.MULTILINE).find(output)?.range?.first ?: -1
        }
        assertFalse(-1 in positions, "A requirement has no line:\n$output")
        assertEquals(positions.sorted(), positions, "The lines are out of order:\n$output")
    }

    @Test
    fun checkIosSetupPrintsEveryLineAndKeepsTheConfigurationCache() {
        if (!isMac) return
        // The property wins over the build file's team, and the line says where the id came from.
        writeProject(iosBlock("bundleId = \"com.example.hello\"\nteamId = \"ZYXWV98765\""))
        val arguments = arrayOf("checkIosSetup", "--configuration-cache", "-Pklyph.ios.teamId=ABCDE12345", *xcframeworkArguments())
        // This Mac's keychain and phone decide whether it passes, so either outcome is right
        // as long as every line is there and a failure comes at the end.
        val first = runner(*arguments).run()
        assertEveryLine(first.output)
        assertContains(first.output, "Configuration cache entry stored.")
        assertContains(first.output, "Team id: ABCDE12345, from the Gradle property klyph.ios.teamId.")
        if (first.task(":checkIosSetup")?.outcome == TaskOutcome.FAILED) {
            assertTrue(Regex("could not be checked|requirements? (is|are) not met").containsMatchIn(first.output), first.output)
        }
        assertContains(runner(*arguments).run().output, "Configuration cache entry reused.")
    }

    @Test
    fun checkIosSetupNamesAMissingXcodeAndStillChecksTheRest() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        // DEVELOPER_DIR wins over xcode-select; a folder that does not exist leaves no Xcode at all.
        val output = runner("checkIosSetup", *xcframeworkArguments())
            .withEnvironment(System.getenv() + ("DEVELOPER_DIR" to "/nonexistent"))
            .buildAndFail().output
        assertEveryLine(output)
        assertContains(output, "FAIL    Xcode selected: DEVELOPER_DIR=/nonexistent in the shell picks a folder that does not exist")
        assertContains(output, "FAIL    iPhone SDK: none, as xcrun --sdk iphoneos --show-sdk-version says \"xcrun: error: missing")
        assertContains(output, "UNKNOWN iPhone: devicectl could not list the devices: xcrun: error: missing DEVELOPER_DIR path")
        // The build's own stop is the missing SDK, which the Xcode lines already cover.
        assertFalse(output.contains("FAIL    Build:"), output)
        // The other iOS tasks stop as before.
        val stop = runner("generateIosProject", *xcframeworkArguments())
            .withEnvironment(System.getenv() + ("DEVELOPER_DIR" to "/nonexistent"))
            .buildAndFail().output
        assertContains(stop, "This Mac has no iPhone SDK")
    }

    @Test
    fun checkIosSetupFailsALineWithTheBuildsOwnStop() {
        if (!isMac) return
        writeProject(iosBlock("bundleId = \"com.example.hello\""))
        val stops = mapOf(
            arrayOf("-Pklyph.targets=host") to "-Pklyph.targets leaves out iosArm64 or iosSimulatorArm64, which the iOS app tasks link.",
            arrayOf("-Pklyph.ios.bundleId=my game") to "The bundle id \"my game\" from -Pklyph.ios.bundleId",
        )
        for ((arguments, stop) in stops) {
            val output = runner("checkIosSetup", "--quiet", *arguments, *xcframeworkArguments()).buildAndFail().output
            assertEveryLine(output)
            assertContains(output, "FAIL    Build: $stop")
            assertFalse(output.contains("All "), output)
        }
        writeProject(iosBlock("displayName = \"Hello\""))
        val missing = runner("checkIosSetup", *xcframeworkArguments()).buildAndFail().output
        assertContains(missing, "FAIL    Build: Building an iOS app needs a bundle id.")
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
