package com.eventslooped.klyph.gradle

import org.junit.jupiter.api.Assumptions
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Checks the `devicectl` command lines and how a launch's output is read, against recordings from Xcode 27.1. */
class DevicectlTest {
    private fun fixture(name: String): String = File("src/test/resources/ios/devicectl/$name").readText()

    private val phone = "11110001-0000-4000-8000-000000000001"

    @Test
    fun installNamesTheDeviceTheAppAndTheJsonFile() {
        // A File's path, not a literal, so the test holds on a host whose separator is \ too.
        val app = File("/g/build/squish.app")
        val json = File("/g/logs/install.json")
        val command = Devicectl.installCommand(Devicectl.TOOL, phone, app, json)
        assertEquals(
            listOf(
                "xcrun", "devicectl", "device", "install", "app", "--device", phone, app.path,
                "--json-output", json.path,
            ),
            command,
        )
    }

    @Test
    fun launchStreamsTheConsoleEndsAnOldCopyAndPassesTheEnvironmentAsJson() {
        val json = File("/g/logs/launch.json")
        val command = Devicectl.launchCommand(
            Devicectl.TOOL,
            phone,
            "com.example.hello",
            mapOf("KLYPH_FRAMES" to "300", "KLYPH_SCREENSHOT" to "20:shots/a \"b\".png"),
            json,
        )
        assertEquals(
            listOf(
                "xcrun", "devicectl", "device", "process", "launch", "--device", phone, "--console", "--terminate-existing",
                "--environment-variables", "{\"KLYPH_FRAMES\":\"300\",\"KLYPH_SCREENSHOT\":\"20:shots/a \\\"b\\\".png\"}",
                "--json-output", json.path, "com.example.hello",
            ),
            command,
        )
        val bare = Devicectl.launchCommand(listOf("fake"), phone, "com.example.hello", emptyMap(), File("/l.json"))
        assertFalse("--environment-variables" in bare, "$bare")
    }

    @Test
    fun copyFromReadsTheAppsDataFolder() {
        val destination = File("/g/shot.png")
        val command = Devicectl.copyFromCommand(
            Devicectl.TOOL, phone, "com.example.hello", "Library/Application Support/hello/shot.png", destination,
        )
        assertEquals(
            listOf(
                "xcrun", "devicectl", "device", "copy", "from", "--device", phone,
                "--domain-type", "appDataContainer", "--domain-identifier", "com.example.hello",
                "--source", "Library/Application Support/hello/shot.png", "--destination", destination.path,
            ),
            command,
        )
    }

    @Test
    fun theJsonResultGivesTheExitCode() {
        assertEquals(0, assertIs<LaunchResult.Exited>(LaunchResult.read(fixture("launch-exit0.json"), "")).code)
        assertEquals(3, assertIs<LaunchResult.Exited>(LaunchResult.read(fixture("launch-exit3.json"), "")).code)
    }

    @Test
    fun aGameClosedOnScreenExitsWithTwoAfterTheEnginesLine() {
        // launch-closed.* are built from launch-exit3.* and the lines a phone printed when the
        // sandbox was closed from the app switcher; there is no recording of the line itself yet.
        val console = fixture("launch-closed.console")
        assertEquals(2, assertIs<LaunchResult.Exited>(LaunchResult.read(fixture("launch-closed.json"), console)).code)
        assertEquals(2, assertIs<LaunchResult.Exited>(LaunchResult.read(null, console)).code)
        assertEquals(
            listOf("klyph: iOS ended the app before it ended by itself, so no SHUTDOWN system ran."),
            console.lines().filter { TerminatedLines.isTerminatedLine(it) },
        )
        assertFalse(TerminatedLines.isTerminatedLine("klyph: frame capture a.png saved to /var/a.png"))
    }

    @Test
    fun theJsonResultGivesTheSignalOfAnAppClosedByHand() {
        // Ended by iOS while suspended in the background: a signal and no exit code, and devicectl exits with 1.
        assertEquals(9, assertIs<LaunchResult.Signalled>(LaunchResult.read(fixture("launch-signal9.json"), "")).signal)
    }

    @Test
    fun withoutJsonTheConsoleLineGivesTheResult() {
        assertEquals(1, assertIs<LaunchResult.Exited>(LaunchResult.read(null, fixture("launch-exit1.console"))).code)
        assertEquals(3, assertIs<LaunchResult.Exited>(LaunchResult.read("not json", fixture("launch-exit3.console"))).code)
        assertEquals(9, assertIs<LaunchResult.Signalled>(LaunchResult.read(null, fixture("launch-signal9.console"))).signal)
        assertEquals(0, assertIs<LaunchResult.Exited>(LaunchResult.read(null, fixture("launch-exit0.console"))).code)
    }

    @Test
    fun aRefusedLaunchHasNoResult() {
        assertEquals(LaunchResult.NoResult, LaunchResult.read(null, fixture("launch-refused.console")))
        assertEquals(LaunchResult.NoResult, LaunchResult.read("{\"info\":{\"outcome\":\"failed\"}}", fixture("launch-refused.console")))
    }

    @Test
    fun devicectlsOwnLinesAreKnownAndTheAppsAreNot() {
        val lines = fixture("launch-exit0.console").lines().filter { it.isNotEmpty() }
        assertEquals(
            listOf(
                "Launched application with com.eventslooped.klyph.squish bundle identifier.",
                "Waiting for the application to terminate…",
                "The app terminated with the exit code 0.",
            ),
            lines.filter { Devicectl.isOwnLine(it) },
        )
        assertTrue(lines.any { it.startsWith("Squish ran 1147 frames") && !Devicectl.isOwnLine(it) })
        assertTrue(Devicectl.isOwnLine("App terminated due to signal 9."))
    }

    @Test
    fun theCaptureLineGivesThePathInsideTheAppsDataFolder() {
        val saved = "/var/mobile/Containers/Data/Application/AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE/" +
            "Library/Application Support/klyph sandbox/shots/a.png"
        val line = "klyph: frame capture shots/a.png saved to $saved"
        assertTrue(CaptureLines.isCaptureLine(line))
        assertEquals(saved, CaptureLines.savedPathOrNull(line, "shots/a.png"))
        assertNull(CaptureLines.savedPathOrNull(line, "a.png"))
        assertFalse(CaptureLines.isCaptureLine("klyph: frame capture failed: no space."))
        assertEquals("Library/Application Support/klyph sandbox/shots/a.png", CaptureLines.containerPathOrNull(saved))
        assertEquals("Documents/a.png", CaptureLines.containerPathOrNull("/private" + saved.substringBefore("Library") + "Documents/a.png"))
        assertNull(CaptureLines.containerPathOrNull("/private/var/containers/Bundle/Application/AAAA/hello.app/a.png"))
    }

    @Test
    fun theScreenshotIsTheCaptureOfExactlyTheRequestedPath() {
        val folder = "/var/mobile/Containers/Data/Application/AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE/Library/Application Support/hello/"
        val lines = listOf(
            "klyph: frame capture other.png saved to ${folder}other.png",
            "klyph: frame capture shots/a.png saved to ${folder}shots/a.png",
        )
        assertEquals("${folder}shots/a.png", CaptureLines.screenshotOrNull(lines, "shots/a.png"))
        // The game's own capture of shots/a.png is not the screenshot a.png.
        assertNull(CaptureLines.screenshotOrNull(lines, "a.png"))
        assertNull(CaptureLines.screenshotOrNull(listOf("Ran 10 frames."), "shots/a.png"))
    }

    @Test
    fun theEnginePrintsTheTerminatedLineThePluginReads() {
        val source = File("../klyph-platform/src/nativeMain/kotlin/klyph/platform/MainRunner.kt")
        // The plugin is also built outside the klyph repository, where the engine's source is absent.
        Assumptions.assumeTrue(source.isFile, "No engine source next to the plugin.")
        assertContains(source.readText(), "TERMINATED_LINE: String = \"${TerminatedLines.START} ")
    }

    @Test
    fun theEnginePrintsTheLineThePluginReads() {
        val source = File("../klyph-platform/src/nativeMain/kotlin/klyph/platform/FrameCapture.kt")
        // The plugin is also built outside the klyph repository, where the engine's source is absent.
        Assumptions.assumeTrue(source.isFile, "No engine source next to the plugin.")
        val text = source.readText()
        assertContains(text, "\"${CaptureLines.START}\" + requested + \"${CaptureLines.MIDDLE}\" + path")
    }
}
