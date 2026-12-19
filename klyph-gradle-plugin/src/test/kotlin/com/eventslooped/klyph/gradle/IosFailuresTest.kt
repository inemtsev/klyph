package com.eventslooped.klyph.gradle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosFailuresTest {
    private fun fixture(name: String): String = File("src/test/resources/ios/devicectl/$name").readText()

    @Test
    fun theFirstLaunchRefusalNamesWhereToTrustTheDeveloper() {
        val stop = IosFailures.explainOrNull(fixture("launch-refused.console"), "com.example.hello")
        assertEquals(IosSetup.untrustedDeveloper("com.example.hello"), stop)
        assertContains(stop.orEmpty(), "Settings, General, VPN & Device Management")
        assertContains(stop.orEmpty(), "Apple Development")
        assertContains(stop.orEmpty(), "Trust")
        assertContains(stop.orEmpty(), "the app is already installed")
    }

    @Test
    fun aRecognisedStopIsFollowedByWhereTheOutputIs() {
        val refused = fixture("launch-refused.console")
        val console = File("/g/logs/run.console")
        val message = IosFailures.explain("devicectl ended", refused, console, "com.example.hello")
        assertTrue(message.startsWith(IosSetup.untrustedDeveloper("com.example.hello")), message)
        assertTrue(message.endsWith("The tool's output is in $console."), message)
        assertFalse(message.contains("FBSOpenApplicationServiceErrorDomain"), message)
    }

    @Test
    fun unknownOutputIsShownAsItIs() {
        assertNull(IosFailures.explainOrNull("ERROR: Something new.", "com.example.hello"))
        // A File in the text, not a literal path, so the test holds on a host whose separator is \ too.
        val log = File("/g/x.log")
        val message = IosFailures.explain("devicectl failed", "ERROR: Something new.\n  Detail.\n", log, "com.example.hello")
        assertEquals("devicectl failed. It printed:\nERROR: Something new.\n  Detail.\nThe whole output is in $log.", message)
        val long = (1..30).joinToString("\n") { "line $it" }
        val cut = IosFailures.explain("devicectl failed", long, log, "com.example.hello")
        assertContains(cut, "(the last 20 of 30 lines)\nline 11\n")
        assertFalse(cut.contains("line 10\n"), cut)
        val empty = IosFailures.explain("devicectl failed", "", log, "b")
        assertEquals("devicectl failed. It printed nothing.\nThe whole output is in $log.", empty)
    }

    @Test
    fun aLaunchOnALockedPhoneSaysToUnlockIt() {
        // Recorded on Xcode 27.1 with iOS 27.2.1: the launch while the phone was locked.
        for (name in listOf("launch-locked.console", "launch-locked.json")) {
            assertEquals(IosSetup.launchLocked("com.example.hello"), IosFailures.explainOrNull(fixture(name), "com.example.hello"), name)
        }
        assertContains(IosSetup.launchLocked("com.example.hello"), "The app is installed, so the next run is quick")
    }

    @Test
    fun anEndedProfileReadsExactlyLikeAnUntrustedDeveloper() {
        // Recorded on Xcode 27.1: the launch of an app whose profile had ended two days before.
        // The phone gives the same reason as for the first launch of a free team's app, so both
        // get the same stop, which must hold for both.
        for (name in listOf("launch-expired.console", "launch-expired.json", "launch-refused.console")) {
            val stop = IosFailures.explainOrNull(fixture(name), "com.example.hello")
            assertEquals(IosSetup.untrustedDeveloper("com.example.hello"), stop, name)
        }
        // runIosDevice signs the app moments before the launch, so trust is the likely cause.
        assertContains(IosSetup.untrustedDeveloper("com.example.hello"), "The app was signed moments ago")
    }

    @Test
    fun aPhoneThatCouldNotBeReachedSaysToWakeIt() {
        // Recorded on Xcode 27.1: lockState to a phone idle for two days, CoreDeviceError 4000.
        val stop = IosFailures.explainOrNull(fixture("lockstate-unreachable.json"), "com.example.hello")
        assertEquals(IosSetup.phoneUnreachable("the phone"), stop)
        val result = ToolResult(1, fixture("lockstate-unreachable.json"), "ERROR: A connection to this device could not be established.")
        val line = IosChecks.lock("Test iPhone", result)
        assertEquals(CheckState.UNKNOWN, line.state)
        assertEquals(IosSetup.phoneUnreachable("Test iPhone"), line.text)
    }

    @Test
    fun everyMatcherKeepsToItsOwnRecording() {
        // A refusal for the signature is not read as a lock, nor a lock as a refusal.
        assertEquals(listOf(IosFailures.UNTRUSTED_DEVELOPER), IosFailures.all.filter { it.matches(fixture("launch-refused.console")) })
        assertEquals(listOf(IosFailures.LOCKED), IosFailures.all.filter { it.matches(fixture("launch-locked.console")) })
        assertEquals(listOf(IosFailures.UNREACHABLE), IosFailures.all.filter { it.matches(fixture("lockstate-unreachable.json")) })
        for (clean in listOf("launch-exit0.console", "launch-exit3.console", "launch-signal9.console")) {
            assertEquals(emptyList(), IosFailures.all.filter { it.matches(fixture(clean)) }, clean)
        }
    }

    @Test
    fun theFourStopsOfTheSetupNameTheirFix() {
        assertContains(IosSetup.missingTeamId("runIosDevice", "hint"), "runIosDevice signs the app with your Apple team")
        assertContains(IosSetup.noPhone(), "Plug the phone into this Mac with a cable")
        assertContains(IosSetup.untrustedDeveloper("com.example.hello"), "VPN & Device Management")
        assertContains(IosSetup.noXcode("xcrun --sdk iphoneos --show-sdk-version"), "Install Xcode from the App Store")
        assertContains(IosSetup.notAMac("linuxX64"), "this machine builds linuxX64")
    }
}
