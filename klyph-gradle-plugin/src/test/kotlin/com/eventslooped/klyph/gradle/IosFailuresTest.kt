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
        val message = IosFailures.explain("devicectl ended", refused, File("/g/logs/run.console"), "com.example.hello")
        assertTrue(message.startsWith(IosSetup.untrustedDeveloper("com.example.hello")), message)
        assertTrue(message.endsWith("The tool's output is in /g/logs/run.console."), message)
        assertFalse(message.contains("FBSOpenApplicationServiceErrorDomain"), message)
    }

    @Test
    fun unknownOutputIsShownAsItIs() {
        assertNull(IosFailures.explainOrNull("ERROR: Something new.", "com.example.hello"))
        val message = IosFailures.explain("devicectl failed", "ERROR: Something new.\n  Detail.\n", File("/g/x.log"), "com.example.hello")
        assertEquals("devicectl failed. It printed:\nERROR: Something new.\n  Detail.\nThe whole output is in /g/x.log.", message)
        val long = (1..30).joinToString("\n") { "line $it" }
        val cut = IosFailures.explain("devicectl failed", long, File("/g/x.log"), "com.example.hello")
        assertContains(cut, "(the last 20 of 30 lines)\nline 11\n")
        assertFalse(cut.contains("line 10\n"), cut)
        val empty = IosFailures.explain("devicectl failed", "", File("/g/x.log"), "b")
        assertEquals("devicectl failed. It printed nothing.\nThe whole output is in /g/x.log.", empty)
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
    fun everyMatcherKeepsToItsOwnRecording() {
        // A refusal for the signature is not read as a lock, nor a lock as a refusal.
        assertEquals(listOf(IosFailures.UNTRUSTED_DEVELOPER), IosFailures.all.filter { it.matches(fixture("launch-refused.console")) })
        assertEquals(listOf(IosFailures.LOCKED), IosFailures.all.filter { it.matches(fixture("launch-locked.console")) })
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
