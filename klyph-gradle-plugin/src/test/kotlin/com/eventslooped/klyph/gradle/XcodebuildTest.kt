package com.eventslooped.klyph.gradle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class XcodebuildTest {
    private val project = File("/work/game/build/klyph/ios/game.xcodeproj")
    private val derived = File("/work/game/build/klyph/ios/derived")

    @Test
    fun phoneBuildRegistersThePhoneAndSignsWithTheTeam() {
        val phone = IosDestination.Device(udid = "00008150-000A1B2C3D4E5F60", teamId = "ABCDE12345")
        val command = Xcodebuild.command(project, "game", "Release", phone, derived)
        assertEquals(
            listOf(
                "xcrun", "xcodebuild", "-project", project.path, "-scheme", "game", "-configuration", "Release",
                "-destination", "id=00008150-000A1B2C3D4E5F60", "-derivedDataPath", derived.path,
                "-allowProvisioningUpdates", "DEVELOPMENT_TEAM=ABCDE12345", "build",
            ),
            command,
        )
    }

    @Test
    fun simulatorBuildNamesNoTeam() {
        val command = Xcodebuild.command(project, "game", "Debug", IosDestination.Simulator, derived)
        assertEquals(
            listOf(
                "xcrun", "xcodebuild", "-project", project.path, "-scheme", "game", "-configuration", "Debug",
                "-sdk", "iphonesimulator", "-destination", "generic/platform=iOS Simulator", "-derivedDataPath", derived.path, "build",
            ),
            command,
        )
    }

    @Test
    fun appPathFollowsConfigurationAndSdk() {
        val simulator = Xcodebuild.appPath(derived, "game", "Debug", IosDestination.Simulator)
        assertEquals(File(derived, "Build/Products/Debug-iphonesimulator/game.app"), simulator)
        val phone = Xcodebuild.appPath(derived, "game", "Release", IosDestination.Device("u", "t"))
        assertEquals(File(derived, "Build/Products/Release-iphoneos/game.app"), phone)
    }

    @Test
    fun failureCarriesTheErrorLinesAndTheLog() {
        val log =
            """
            Command line invocation:
                xcodebuild -project game.xcodeproj build
            /work/game.xcodeproj: error: No Account for Team "ABCDE12345". Add a new account in Accounts settings or verify that your accounts have valid credentials. (in target 'game' from project 'game')
            /work/game.xcodeproj: error: No Account for Team "ABCDE12345". Add a new account in Accounts settings or verify that your accounts have valid credentials. (in target 'game' from project 'game')
            warning: something harmless
            ** BUILD FAILED **
            """.trimIndent()
        val file = File("/work/game/build/klyph/ios/logs/assembleIosDevice.log")
        assertEquals(
            "xcodebuild failed with exit code 65:\n" +
                "/work/game.xcodeproj: error: No Account for Team \"ABCDE12345\". " +
                "Add a new account in Accounts settings or verify that your " +
                "accounts have valid credentials. (in target 'game' from project 'game')\n" +
                "The whole log is in $file.",
            Xcodebuild.failure(65, log, file, "com.example.game"),
        )
        assertEquals(
            "xcodebuild failed with exit code 70 and printed no error line. The whole log is in $file.",
            Xcodebuild.failure(70, "** BUILD FAILED **", file, "com.example.game"),
        )
    }

    @Test
    fun failureTurnsAKnownStopIntoItsSentence() {
        // Any text IosFailures knows gets its sentence, so a matcher added there applies to xcodebuild too.
        val known = IosFailures.all.first()
        val log = "Signing...\nerror: ${known.texts.first()}\n** BUILD FAILED **"
        val file = File("/work/game/build/klyph/ios/logs/assembleIosDevice.log")
        assertEquals(
            "${known.stop("com.example.game")} The whole log is in $file.",
            Xcodebuild.failure(65, log, file, "com.example.game"),
        )
    }

    @Test
    fun errorLinesStopAtTheLimit() {
        val log = (1..30).joinToString("\n") { "error: number $it" }
        assertEquals((1..12).map { "error: number $it" }, Xcodebuild.errorLines(log))
    }

    @Test
    fun supportOffAMacAsksNothing() {
        val linux = assertIs<IosSupport.Unavailable>(IosSupport.of(KlyphTargets.LINUX_X64, null))
        assertEquals(
            "iOS apps build only on a Mac with Xcode, and this machine builds linuxX64. " +
                "Run the iOS tasks on a Mac; the desktop tasks work here as before.",
            linux.reason,
        )
        // A version on another host cannot come from a probe; it still makes no Mac of it.
        assertIs<IosSupport.Unavailable>(IosSupport.of(KlyphTargets.MINGW_X64, "27.1"))
    }

    @Test
    fun supportOnAMacFollowsTheSdk() {
        val missing = assertIs<IosSupport.Unavailable>(IosSupport.of(KlyphTargets.MACOS_ARM64, null))
        assertEquals(
            "This Mac has no iPhone SDK: xcrun --sdk iphoneos --show-sdk-version failed, as it does with only the Command Line Tools. " +
                "Install Xcode from the App Store, then run sudo xcode-select -s /Applications/Xcode.app/Contents/Developer; " +
                "./gradlew checkIosSetup shows the whole setup.",
            missing.reason,
        )
        assertEquals("27.1", assertIs<IosSupport.Available>(IosSupport.of(KlyphTargets.MACOS_ARM64, "27.1")).sdkVersion)
        assertEquals("27.1", IosSupport.parseSdkVersion("27.1\n"))
        assertEquals("26", IosSupport.parseSdkVersion(" 26 "))
        assertNull(IosSupport.parseSdkVersion("xcrun: error: SDK \"iphoneos\" cannot be located"))
        assertNull(IosSupport.parseSdkVersion(""))
    }
}
