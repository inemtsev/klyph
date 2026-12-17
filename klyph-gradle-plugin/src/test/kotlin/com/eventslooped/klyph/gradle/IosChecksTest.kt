package com.eventslooped.klyph.gradle

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Feeds the Mac and phone checks the output of the tools as this Mac printed it on Xcode 27.1
 * (`ios/setup/`, with `DEVELOPER_DIR` at the Command Line Tools or at a missing folder for the
 * failures) and the scrubbed `devicectl` recordings.
 */
class IosChecksTest {
    private fun fixture(name: String): String = File("src/test/resources/ios/$name").readText()

    private fun ok(output: String): ToolResult = ToolResult(0, output)

    private val exists: (String) -> Boolean = { it == "/Applications/Xcode.app/Contents/Developer" }

    @Test
    fun xcodeSelectedIsMetByXcode() {
        val line = IosChecks.xcodeSelected(ok(fixture("setup/xcode-select-xcode.txt")), null, exists)
        assertEquals(CheckState.OK, line.state)
        assertEquals("/Applications/Xcode.app/Contents/Developer.", line.text)
        val xcode = "/Applications/Xcode.app/Contents/Developer"
        val fromVariable = IosChecks.xcodeSelected(ok(fixture("setup/xcode-select-xcode.txt")), xcode, exists)
        assertEquals("/Applications/Xcode.app/Contents/Developer, from DEVELOPER_DIR.", fromVariable.text)
    }

    @Test
    fun theCommandLineToolsAreNotXcode() {
        val output = ok(fixture("setup/xcode-select-command-line-tools.txt"))
        val selected = IosChecks.xcodeSelected(output, null) { true }
        assertEquals(CheckState.FAILED, selected.state)
        assertContains(selected.text, "xcode-select picks /Library/Developer/CommandLineTools, the Command Line Tools")
        assertContains(selected.text, "sudo xcode-select -s /Applications/Xcode.app/Contents/Developer")
        // DEVELOPER_DIR wins over xcode-select, so sudo xcode-select would not help.
        val variable = IosChecks.xcodeSelected(output, "/Library/Developer/CommandLineTools") { true }
        assertContains(variable.text, "DEVELOPER_DIR=/Library/Developer/CommandLineTools in the shell picks the Command Line Tools")
        assertContains(variable.text, "Unset DEVELOPER_DIR")
        assertFalse(variable.text.contains("sudo"), variable.text)
    }

    @Test
    fun aMissingDeveloperFolderIsNamed() {
        // xcode-select -p prints DEVELOPER_DIR as it is and exits with 0, even for a folder that does not exist.
        val line = IosChecks.xcodeSelected(ok("/nonexistent\n"), "/nonexistent", exists)
        assertEquals(CheckState.FAILED, line.state)
        assertContains(line.text, "DEVELOPER_DIR=/nonexistent in the shell picks a folder that does not exist")
        val unknown = IosChecks.xcodeSelected(ToolResult(null, "", "xcode-select could not be started: no such file"), null, exists)
        assertEquals(CheckState.UNKNOWN, unknown.state)
        assertContains(unknown.text, "xcode-select could not be started")
    }

    @Test
    fun anEmptyDeveloperDirCountsAsUnset() {
        // xcode-select ignores DEVELOPER_DIR= with nothing after it.
        val line = IosChecks.xcodeSelected(ok(fixture("setup/xcode-select-xcode.txt")), "") { true }
        assertEquals(CheckState.OK, line.state)
        assertFalse(line.text.contains("DEVELOPER_DIR"), line.text)
    }

    @Test
    fun xcodeVersionReadsTheRecordingAndComparesWithTheMinimum() {
        val line = IosChecks.xcodeVersion(ok(fixture("setup/xcodebuild-version.txt")))
        assertEquals(CheckState.OK, line.state)
        assertEquals("27.1; klyph's iOS build is tested with 26.0 and newer.", line.text)
        val old = IosChecks.xcodeVersion(ok("Xcode 16.4\nBuild version 16F6\n"))
        assertEquals(CheckState.FAILED, old.state)
        assertEquals(IosSetup.xcodeTooOld("16.4"), old.text)
        val tools = IosChecks.xcodeVersion(ToolResult(1, "", fixture("setup/xcodebuild-version-command-line-tools.err")))
        assertEquals(CheckState.UNKNOWN, tools.state)
        assertContains(tools.text, "requires Xcode, but active developer directory '/Library/Developer/CommandLineTools'")
    }

    @Test
    fun versionsCompareByNumberNotByText() {
        assertTrue(IosChecks.isAtLeast("26.0", "26.0"))
        assertTrue(IosChecks.isAtLeast("26", "26.0"))
        assertTrue(IosChecks.isAtLeast("27.1", "26.0"))
        assertTrue(IosChecks.isAtLeast("100.0", "26.0"))
        assertFalse(IosChecks.isAtLeast("25.9.9", "26.0"))
        assertFalse(IosChecks.isAtLeast("9.0", "26.0"))
        assertNull(IosChecks.xcodeVersionOrNull("Build version 27A9275"))
    }

    @Test
    fun theIphoneSdkIsThereOrXcodeIsNot() {
        assertEquals("27.1.", IosChecks.iphoneSdk(ok(fixture("setup/xcrun-sdk.txt"))).text)
        val missing = IosChecks.iphoneSdk(ToolResult(1, "", fixture("setup/xcrun-sdk-missing-developer-dir.err")))
        assertEquals(CheckState.FAILED, missing.state)
        assertEquals(
            "none, as xcrun --sdk iphoneos --show-sdk-version says \"xcrun: error: missing DEVELOPER_DIR path: /nonexistent\". " +
                "The iPhone SDK comes with Xcode, so fix the Xcode lines above; if they are ok, reinstall Xcode from the App Store.",
            missing.text,
        )
    }

    @Test
    fun aPhoneReportedDisconnectedIsStillFoundAndAWatchIsLeftOut() {
        // Recorded while a launch reached the phone seconds later: tunnelState says disconnected
        // for every device, and the paired watch has Developer Mode off.
        val (line, phone) = IosChecks.phone(ok(fixture("devices-phone-and-watch.json")), wanted = null)
        assertEquals(CheckState.OK, line.state)
        assertEquals("Test iPhone (iPhone 17 Pro, iOS 27.2.1, localNetwork), paired with this Mac.", line.text)
        assertEquals("11110001-0000-4000-8000-000000000001", phone?.identifier)
        assertEquals(CheckState.OK, IosChecks.developerMode(phone).state)
        val watch = IosChecks.phone(ok(fixture("devices-phone-and-watch.json")), wanted = "Test Watch").first
        assertEquals(CheckState.FAILED, watch.state)
        assertContains(watch.text, "No iPhone or iPad matches -Pklyph.ios.device=Test Watch.")
    }

    @Test
    fun developerModeOffIsAFailureWithItsFix() {
        val devices = IosDevices.parse(fixture("devices-developer-mode-off.json"))
        val phone = (IosDevices.findPhone(devices, null) as DeviceChoice.Chosen).device
        val line = IosChecks.developerMode(phone)
        assertEquals(CheckState.FAILED, line.state)
        assertEquals(IosSetup.developerModeOff(phone.describe()), line.text)
        assertEquals(CheckState.UNKNOWN, IosChecks.developerMode(null).state)
    }

    @Test
    fun noPhoneAndAFailedListAreNotPasses() {
        val none = IosChecks.phone(ok("""{"info": {"outcome": "success"}, "result": {"devices": []}}"""), null)
        assertEquals(CheckState.FAILED, none.first.state)
        assertEquals(IosSetup.noPhone(), none.first.text)
        val broken = IosChecks.phone(ToolResult(1, "", "ERROR: Something went wrong."), null)
        assertEquals(CheckState.UNKNOWN, broken.first.state)
        assertEquals("devicectl could not list the devices: ERROR: Something went wrong.", broken.first.text)
        assertNull(broken.second)
        val timedOut = ToolResult(null, "", "xcrun devicectl list devices gave no answer in 120 seconds.", timedOut = true)
        val slow = IosChecks.phone(timedOut, null)
        assertEquals(CheckState.UNKNOWN, slow.first.state)
        assertContains(slow.first.text, "devicectl took too long to list the devices")
        assertContains(slow.first.text, "run the task again.")
        val file = File("/tmp/devices.json")
        val command = listOf("xcrun", "devicectl", "list", "devices", "--json-output", "/tmp/devices.json")
        assertEquals(command, Devicectl.listCommand(file))
    }

    @Test
    fun theLockIsANoteFromPasscodeRequired() {
        // Both recorded from one phone half a minute apart, locked and unlocked.
        assertEquals(true, IosChecks.isLockedOrNull(fixture("devicectl/lockstate-locked.json")))
        assertEquals(false, IosChecks.isLockedOrNull(fixture("devicectl/lockstate-unlocked.json")))
        assertNull(IosChecks.isLockedOrNull("not json"))
        val locked = IosChecks.lock("Test iPhone", ok(fixture("devicectl/lockstate-locked.json")))
        assertEquals(CheckState.NOTE, locked.state)
        assertEquals("the phone reports itself locked; runIosDevice asks for the unlock if it still is.", locked.text)
        val unlocked = IosChecks.lock("Test iPhone", ok(fixture("devicectl/lockstate-unlocked.json")))
        assertEquals(SetupLine("Phone lock", CheckState.NOTE, "the phone reports itself unlocked.").render(), unlocked.render())
        val unreachable = IosChecks.lock("Test iPhone", ToolResult(1, "", "ERROR: The specified device was not found."))
        assertEquals(CheckState.NOTE, unreachable.state)
        assertContains(unreachable.text, "devicectl could not ask the phone")
        assertEquals(CheckState.NOTE, IosChecks.lock(null, null).state)
    }

    @Test
    fun aLineOfSeveralTextLinesKeepsItsIndent() {
        val line = SetupLine("Team id", CheckState.FAILED, "not set. Add this line:\n    klyph.ios.teamId=ABCDE12345")
        assertEquals("FAIL    Team id: not set. Add this line:\n            klyph.ios.teamId=ABCDE12345", line.render())
        assertEquals("ok      Mac: yes.", SetupLine("Mac", CheckState.OK, "yes.").render())
    }
}
