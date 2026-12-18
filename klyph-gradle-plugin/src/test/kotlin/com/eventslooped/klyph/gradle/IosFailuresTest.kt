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
    fun theFourStopsOfTheSetupNameTheirFix() {
        assertContains(IosSetup.missingTeamId("runIosDevice"), "klyph.ios.teamId=ABCDE12345")
        assertContains(IosSetup.noPhone(), "Plug the phone into this Mac with a cable")
        assertContains(IosSetup.untrustedDeveloper("com.example.hello"), "VPN & Device Management")
        assertContains(IosSetup.noXcode("xcrun --sdk iphoneos --show-sdk-version"), "Install Xcode from the App Store")
        assertContains(IosSetup.notAMac("linuxX64"), "this machine builds linuxX64")
    }
}
