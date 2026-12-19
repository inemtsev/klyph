package com.eventslooped.klyph.gradle

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Compares the generated project files with the golden files in `src/test/resources/ios/`. After
 * a deliberate change, rewrite them with `-Pklyph.updateGolden=true` on the test run and review
 * the diff.
 */
class XcodeProjectTest {
    private val executables = IosExecutables(
        debugDevice = "/work/game/build/bin/iosArm64/debugExecutable/game.kexe",
        debugSimulator = "/work/game/build/bin/iosSimulatorArm64/debugExecutable/game.kexe",
        releaseDevice = "/work/game/build/bin/iosArm64/releaseExecutable/game.kexe",
        releaseSimulator = "/work/game/build/bin/iosSimulatorArm64/releaseExecutable/game.kexe",
    )

    private val linkTasks = IosExecutables(
        debugDevice = ":games:game:linkDebugExecutableIosArm64",
        debugSimulator = ":games:game:linkDebugExecutableIosSimulatorArm64",
        releaseDevice = ":games:game:linkReleaseExecutableIosArm64",
        releaseSimulator = ":games:game:linkReleaseExecutableIosSimulatorArm64",
    )

    private fun spec(
        hasIcon: Boolean,
        teamId: String?,
        displayName: String = "My \"Game\"",
        executables: IosExecutables = this.executables,
        xcframework: String = "/Users/someone/.gradle/caches/klyph/sdl3/3.4.22/ios/SDL3.xcframework",
        gradleRoot: String = "/work",
        orientation: IosOrientation = IosOrientation.LANDSCAPE,
    ) = XcodeProjectSpec(
        name = "game",
        bundleId = "com.example.game",
        displayName = displayName,
        marketingVersion = "1.6.0",
        orientation = orientation,
        teamId = teamId,
        hasIcon = hasIcon,
        xcframework = xcframework,
        executables = executables,
        linkTasks = linkTasks,
        gradleRoot = gradleRoot,
    )

    /** A spec whose paths and display name hold spaces and letters outside ASCII. */
    private fun unusualSpec(): XcodeProjectSpec {
        val root = "/Users/Zoë Müller/Mes jeux/Jeu été"
        val kexe = IosExecutables(
            debugDevice = "$root/build/bin/iosArm64/debugExecutable/game.kexe",
            debugSimulator = "$root/build/bin/iosSimulatorArm64/debugExecutable/game.kexe",
            releaseDevice = "$root/build/bin/iosArm64/releaseExecutable/game.kexe",
            releaseSimulator = "$root/build/bin/iosSimulatorArm64/releaseExecutable/game.kexe",
        )
        return spec(
            hasIcon = true,
            teamId = "ABCDE12345",
            displayName = "Café Ölé 🐞",
            executables = kexe,
            xcframework = "/Users/Zoë Müller/.gradle/caches/klyph/sdl3/3.4.22/ios/SDL3.xcframework",
            gradleRoot = root,
        )
    }

    private fun assertGolden(name: String, actual: String) {
        val file = File("src/test/resources/ios/$name")
        if (System.getProperty("klyph.updateGolden") == "true") file.writeText(actual)
        assertEquals(file.readText(), actual, "$name differs from its golden file; see the class comment.")
    }

    @Test
    fun projectWithIconAndTeam() {
        assertGolden("game-icon-team.pbxproj", XcodeProject.pbxproj(spec(hasIcon = true, teamId = "ABCDE12345")))
    }

    @Test
    fun projectWithoutIconOrTeam() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null))
        assertGolden("game.pbxproj", text)
        assertFalse(text.contains("DEVELOPMENT_TEAM"))
        assertFalse(text.contains("Assets.xcassets"))
        assertFalse(text.contains("ASSETCATALOG_COMPILER_APPICON_NAME"))
    }

    @Test
    fun projectIsTheSameEveryTime() {
        assertEquals(XcodeProject.pbxproj(spec(hasIcon = true, teamId = null)), XcodeProject.pbxproj(spec(hasIcon = true, teamId = null)))
    }

    @Test
    fun oneTargetServesPhoneAndSimulator() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null))
        assertContains(text, "\"KLYPH_KEXE[sdk=iphoneos*]\" = /work/game/build/bin/iosArm64/releaseExecutable/game.kexe;")
        assertContains(text, "\"KLYPH_KEXE[sdk=iphonesimulator*]\" = /work/game/build/bin/iosSimulatorArm64/debugExecutable/game.kexe;")
        assertEquals(1, Regex("isa = PBXNativeTarget;").findAll(text).count())
        assertContains(text, "INFOPLIST_KEY_UILaunchScreen_Generation = YES;")
        assertContains(text, "INFOPLIST_KEY_CFBundleDisplayName = \"My \\\"Game\\\"\";")
    }

    @Test
    fun copyScriptNamesTheLinkTaskOfTheSdkAndConfiguration() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null))
        assertContains(text, "\"KLYPH_LINK[sdk=iphoneos*]\" = :games:game:linkDebugExecutableIosArm64;")
        assertContains(text, "\"KLYPH_LINK[sdk=iphonesimulator*]\" = :games:game:linkReleaseExecutableIosSimulatorArm64;")
        assertContains(text, "KLYPH_GRADLE_ROOT = /work;")
        assertContains(text, "Link it, then build again: cd '\$KLYPH_GRADLE_ROOT' && ./gradlew \$KLYPH_LINK")
        assertFalse(text.contains("openIosProject"))
    }

    @Test
    fun spacesAndLettersOutsideAsciiAreQuoted() {
        val text = XcodeProject.pbxproj(unusualSpec())
        assertContains(text, "INFOPLIST_KEY_CFBundleDisplayName = \"Café Ölé 🐞\";")
        val kexe = "/Users/Zoë Müller/Mes jeux/Jeu été/build/bin/iosArm64/debugExecutable/game.kexe"
        assertContains(text, "\"KLYPH_KEXE[sdk=iphoneos*]\" = \"$kexe\";")
        assertContains(text, "path = \"/Users/Zoë Müller/.gradle/caches/klyph/sdl3/3.4.22/ios/SDL3.xcframework\";")
        assertContains(text, "KLYPH_GRADLE_ROOT = \"/Users/Zoë Müller/Mes jeux/Jeu été\";")
    }

    /** Returns the value of the build setting [key] in the project's Debug configuration, which the Release one repeats. */
    private fun settingOf(text: String, key: String): String =
        Regex("^\\s*$key = (.*);$", RegexOption.MULTILINE).findAll(text).map { it.groupValues[1] }.distinct().single()

    @Test
    fun landscapeIsTheDefaultOnIphoneAndIpad() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null))
        val landscape = "\"UIInterfaceOrientationLandscapeLeft UIInterfaceOrientationLandscapeRight\""
        assertEquals(landscape, settingOf(text, "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone"))
        assertEquals(landscape, settingOf(text, "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPad"))
    }

    @Test
    fun portraitIsNeverUpsideDownOnAnIphone() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null, orientation = IosOrientation.PORTRAIT))
        assertEquals("UIInterfaceOrientationPortrait", settingOf(text, "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone"))
        assertEquals(
            "\"UIInterfaceOrientationPortrait UIInterfaceOrientationPortraitUpsideDown\"",
            settingOf(text, "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPad"),
        )
    }

    @Test
    fun anyAllowsEveryOrientationTheDeviceHas() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null, orientation = IosOrientation.ANY))
        assertEquals(
            "\"UIInterfaceOrientationPortrait UIInterfaceOrientationLandscapeLeft UIInterfaceOrientationLandscapeRight\"",
            settingOf(text, "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPhone"),
        )
        assertEquals(
            "\"UIInterfaceOrientationPortrait UIInterfaceOrientationPortraitUpsideDown UIInterfaceOrientationLandscapeLeft " +
                "UIInterfaceOrientationLandscapeRight\"",
            settingOf(text, "INFOPLIST_KEY_UISupportedInterfaceOrientations_iPad"),
        )
    }

    @Test
    fun landscapeRunsFullScreenOnAnIpad() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null, orientation = IosOrientation.LANDSCAPE))
        assertEquals("YES", settingOf(text, "INFOPLIST_KEY_UIRequiresFullScreen"))
    }

    @Test
    fun portraitRunsFullScreenOnAnIpad() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null, orientation = IosOrientation.PORTRAIT))
        assertEquals("YES", settingOf(text, "INFOPLIST_KEY_UIRequiresFullScreen"))
    }

    @Test
    fun anyMayShareTheScreenOnAnIpad() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null, orientation = IosOrientation.ANY))
        assertFalse("UIRequiresFullScreen" in text)
    }

    @Test
    fun statusBarIsHiddenFromTheLaunch() {
        val text = XcodeProject.pbxproj(spec(hasIcon = false, teamId = null))
        assertEquals("YES", settingOf(text, "INFOPLIST_KEY_UIStatusBarHidden"))
    }

    @Test
    fun infoPlistHoldsOnlyTheFrameRateKey() {
        assertGolden("Info.plist", XcodeProject.INFO_PLIST)
    }

    @Test
    fun catalogContents() {
        assertGolden("Assets-Contents.json", XcodeProject.CATALOG_CONTENTS)
        assertGolden("AppIcon-Contents.json", XcodeProject.APP_ICON_CONTENTS)
    }

    @Test
    fun quoteLeavesPlainValuesBare() {
        assertEquals("com.example.game", Pbxproj.quote("com.example.game"))
        assertEquals("/a/b-c_d.kexe", Pbxproj.quote("/a/b-c_d.kexe"))
        assertEquals("\"\"", Pbxproj.quote(""))
        assertEquals("\"two words\"", Pbxproj.quote("two words"))
        assertEquals("\"$(KLYPH_KEXE)\"", Pbxproj.quote("$(KLYPH_KEXE)"))
        assertEquals("\"a\\\"b\\\\c\\nd\"", Pbxproj.quote("a\"b\\c\nd"))
        assertEquals("\"a\\rb\\tc\"", Pbxproj.quote("a\rb\tc"))
    }

    @Test
    fun quoteQuotesWhatWouldOpenAComment() {
        // plutil reads a bare value that starts with // as a line comment. A * is never bare, so
        // /* is always quoted; any // is quoted too, so no parser has to guess.
        assertEquals("\"//Game\"", Pbxproj.quote("//Game"))
        assertEquals("\"a/*b\"", Pbxproj.quote("a/*b"))
        assertEquals("\"/a//b\"", Pbxproj.quote("/a//b"))
        assertEquals("/a/b/", Pbxproj.quote("/a/b/"))
    }

    private val isMac = System.getProperty("os.name") == "Mac OS X"

    /** Runs [command] and returns its exit code and output. */
    private fun run(vararg command: String): Pair<Int, String> {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        return process.waitFor() to output
    }

    @Test
    fun plutilAcceptsTheProjectAndThePlist() {
        if (!isMac) return // plutil comes with macOS.
        val folder = createTempDirectory("klyph-xcode-project").toFile()
        try {
            val project = File(folder, "project.pbxproj")
            project.writeText(XcodeProject.pbxproj(spec(hasIcon = true, teamId = "ABCDE12345")))
            val unusual = File(folder, "unusual.pbxproj").apply { writeText(XcodeProject.pbxproj(unusualSpec())) }
            val plist = File(folder, "Info.plist").apply { writeText(XcodeProject.INFO_PLIST) }
            // Values that would open a comment if they were left bare.
            val comments = spec(hasIcon = true, teamId = null, displayName = "//Game", xcframework = "//Volumes/Games/SDL3.xcframework")
            val commented = File(folder, "comments.pbxproj").apply { writeText(XcodeProject.pbxproj(comments)) }
            val (code, output) = run("plutil", "-lint", project.path, unusual.path, commented.path, plist.path)
            assertEquals(0, code, output)
            val (_, json) = run("plutil", "-convert", "json", "-o", "-", commented.path)
            assertContains(json, "\"\\/\\/Game\"")
            assertContains(json, "\"\\/\\/Volumes\\/Games\\/SDL3.xcframework\"")
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun xcodebuildListsTheTargetAndBothConfigurations() {
        // Only with Xcode: the Command Line Tools have an xcodebuild that refuses to run.
        if (!isMac || run("xcrun", "--find", "xcodebuild").first != 0) return
        val folder = createTempDirectory("klyph xcode é").toFile()
        try {
            for ((name, spec) in listOf("game" to spec(hasIcon = true, teamId = "ABCDE12345"), "unusual" to unusualSpec())) {
                val project = File(folder, "$name.xcodeproj").apply { mkdirs() }
                File(project, "project.pbxproj").writeText(XcodeProject.pbxproj(spec))
                val (code, output) = run("xcrun", "xcodebuild", "-list", "-project", project.path)
                assertEquals(0, code, output)
                assertContains(output, "Targets:\n        game")
                assertContains(output, "Build Configurations:\n        Debug\n        Release")
            }
        } finally {
            folder.deleteRecursively()
        }
    }
}
