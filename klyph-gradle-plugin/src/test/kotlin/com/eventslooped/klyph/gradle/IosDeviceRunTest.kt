package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Runs [IosDeviceRun] end to end against `fake-devicectl.sh`, a script that stands in for
 * `devicectl`: it prints lines with pauses, writes the JSON result and records every call.
 * Windows cannot start the script, and the phone tasks it stands in for run only on a Mac.
 */
@DisabledOnOs(OS.WINDOWS, disabledReason = "fake-devicectl.sh is a shell script, and the phone tasks need macOS.")
class IosDeviceRunTest {
    private val directory = createTempDirectory("klyph-device-run").toFile()
    private val script = File(directory, "devicectl.sh")
    private val root = File(directory, "game")
    private val logs = File(root, "build/klyph/ios/logs")
    private val app = File(root, "build/klyph/ios/derived/Build/Products/Release-iphoneos/hello.app")
    private val device = RunDevice("Test iPhone", "11110001-0000-4000-8000-000000000001")

    private val taskLines = mutableListOf<String>()
    private val appLines = mutableListOf<Pair<Long, String>>()
    private val warnings = mutableListOf<String>()
    private val console = RunConsole(
        task = { taskLines += it },
        app = { appLines += System.nanoTime() to it },
        warn = { warnings += it },
    )

    init {
        File("src/test/resources/ios/devicectl/fake-devicectl.sh").copyTo(script)
        script.setExecutable(true)
        val fixtures = listOf(
            "launch-refused.console", "launch-locked.console", "launch-closed.console",
            "lockstate-locked.json", "lockstate-unlocked.json", "lockstate-unreachable.json",
        )
        for (name in fixtures) {
            File("src/test/resources/ios/devicectl/$name").copyTo(File(directory, name))
        }
    }

    @AfterTest
    fun cleanUp() {
        directory.deleteRecursively()
    }

    /** A wait for the unlock that gives up after 1.5 s, asks every 100 ms and launches again every 500 ms; a second reach after 200 ms. */
    private val shortWait = PhoneWaits(giveUpMillis = 1_500, pollMillis = 100, retryMillis = 500, reachRetryMillis = 200)

    private fun run(
        scenario: String,
        environment: Map<String, String> = emptyMap(),
        screenshot: String? = null,
        waits: PhoneWaits = shortWait,
    ) {
        IosDeviceRun(listOf(script.path, scenario), logs, "runIosDevice", console, waits = waits)
            .run(app, "com.example.hello", device, environment, screenshot, root)
    }

    private fun countOf(name: String): Int = File(directory, name).takeIf { it.isFile }?.readLines()?.size ?: 0

    private fun calls(): List<String> = File(directory, "calls.txt").readLines()

    @Test
    fun theAppsOutputStreamsAsItArrivesAndExitCodeZeroPasses() {
        run("exit0", mapOf("KLYPH_FRAMES" to "300"))
        val ended = System.nanoTime()
        assertEquals(listOf("first line", "second line"), appLines.map { it.second }, "devicectl's own lines are left out")
        val (first, second) = appLines.map { it.first }
        // The script sleeps a second between the lines: the first arrived before the app ended.
        assertTrue(second - first > 700_000_000, "The lines arrived ${(second - first) / 1_000_000} ms apart.")
        assertTrue(ended - first > 700_000_000, "The first line arrived only at the end.")
        assertEquals(
            listOf(
                "Installing $app on Test iPhone.",
                "Launching com.example.hello on Test iPhone; its output follows, and Ctrl-C stops it.",
                "com.example.hello exited with code 0.",
            ),
            taskLines,
        )
        val (install, launch) = calls()
        assertTrue(install.startsWith("device install app --device 11110001-0000-4000-8000-000000000001 $app --json-output"), install)
        val launchStart = "device process launch --device 11110001-0000-4000-8000-000000000001 --console --terminate-existing"
        assertTrue(launch.startsWith(launchStart), launch)
        assertContains(launch, "--environment-variables {\"KLYPH_FRAMES\":\"300\"}")
        assertTrue(launch.endsWith(" com.example.hello"), launch)
        val saved = File(logs, "runIosDevice.console").readText()
        assertContains(saved, "Launched application with com.example.hello bundle identifier.\n")
        assertContains(saved, "first line\nsecond line\n")
    }

    @Test
    fun anotherExitCodeFailsWithIt() {
        val failure = assertFailsWith<GradleException> { run("exit3") }
        val consoleFile = File(logs, "runIosDevice.console")
        assertEquals("com.example.hello exited with code 3. Its output is above and in $consoleFile.", failure.message)
        assertEquals(listOf("Ran 180 frames."), appLines.map { it.second })
    }

    @Test
    fun withoutAJsonResultTheConsoleLineDecides() {
        val failure = assertFailsWith<GradleException> { run("console-only") }
        assertContains(failure.message.orEmpty(), "com.example.hello exited with code 1.")
    }

    @Test
    fun aSignalFailsAndAllowsForTheAppBeingEndedInTheBackground() {
        val failure = assertFailsWith<GradleException> { run("signal9") }
        assertContains(
            failure.message.orEmpty(),
            "com.example.hello was ended by signal 9 (SIGKILL), as when iOS ends it while it is suspended in the background",
        )
        assertContains(failure.message.orEmpty(), "when a new install replaces it")
    }

    @Test
    fun aGameClosedOnScreenFailsWithItsOwnSentence() {
        // The console is built, not recorded: see DevicectlTest.aGameClosedOnScreenExitsWithTwoAfterTheEnginesLine.
        val failure = assertFailsWith<GradleException> { run("closed") }
        val consoleFile = File(logs, "runIosDevice.console")
        assertEquals(
            "com.example.hello was closed on the phone or ended by iOS before it ended by itself, so its SHUTDOWN systems " +
                "did not run; let it end by itself with -Pklyph.frames or -Pklyph.seconds. " +
                "Its output is above and in $consoleFile.",
            failure.message,
        )
        assertTrue(appLines.any { it.second.startsWith(TerminatedLines.START) }, "$appLines")
    }

    @Test
    fun aRefusedLaunchIsExplained() {
        val failure = assertFailsWith<GradleException> { run("refused") }
        assertTrue(failure.message.orEmpty().startsWith(IosSetup.untrustedDeveloper("com.example.hello")), failure.message)
        // The refusal itself streamed to the console as it came.
        assertTrue(appLines.any { it.second.startsWith("ERROR: The application failed to launch.") })
    }

    @Test
    fun aPhoneUnlockedDuringTheWaitStartsTheGame() {
        run("unlock-later")
        assertEquals(2, countOf("launches.txt"), "The run launched again as soon as the phone read unlocked.")
        assertEquals(2, countOf("asks.txt"))
        assertContains(taskLines, IosSetup.waitingForUnlock("Test iPhone"))
        assertEquals("com.example.hello exited with code 0.", taskLines.last())
        // The refused launch's error block went to the console file only.
        assertEquals(listOf("first line", "second line"), appLines.map { it.second })
        val saved = File(logs, "runIosDevice.console").readText()
        assertContains(saved, "because the device was not, or could not be, unlocked")
        assertContains(saved, "first line\n")
    }

    @Test
    fun aPhoneThatStaysLockedStopsTheRunAfterTheWait() {
        val started = System.nanoTime()
        val failure = assertFailsWith<GradleException> { run("locked") }
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue(failure.message.orEmpty().startsWith(IosSetup.launchLocked("com.example.hello")), failure.message)
        assertContains(failure.message.orEmpty(), "The tool's output is in ${File(logs, "runIosDevice.console")}.")
        assertTrue(took in 1_400..4_000, "The wait took $took ms.")
        // The first launch, then one every 500 ms.
        assertTrue(countOf("launches.txt") in 3..5, "${countOf("launches.txt")} launches")
        assertTrue(countOf("asks.txt") >= 5, "${countOf("asks.txt")} questions")
        // Only the last refused launch reaches the terminal.
        assertEquals(1, appLines.count { it.second.startsWith("ERROR: The application failed to launch.") }, "$appLines")
    }

    @Test
    fun aLockFlagThatStaysLockedCostsOnlyTheRetryInterval() {
        run("flag-stuck")
        assertEquals(2, countOf("launches.txt"))
        assertTrue(countOf("asks.txt") >= 3, "The run kept asking until the retry: ${countOf("asks.txt")} questions")
        assertEquals("com.example.hello exited with code 0.", taskLines.last())
    }

    @Test
    fun aPhoneThatCannotBeAskedGetsOnlyTheRetries() {
        run("no-lockstate")
        assertEquals(2, countOf("launches.txt"))
        assertEquals(2, countOf("asks.txt"), "The run asks once more, then only launches again.")
        assertEquals("com.example.hello exited with code 0.", taskLines.last())
    }

    @Test
    fun aLockQuestionThatCannotReachThePhoneIsAskedOnceMore() {
        run("lock-unreachable-once")
        assertEquals(2, countOf("asks.txt"))
        assertEquals(2, countOf("launches.txt"), "The run launched as soon as the second question read unlocked.")
        assertEquals("com.example.hello exited with code 0.", taskLines.last())
    }

    @Test
    fun anInstallThatCannotReachThePhoneIsTriedOnceMore() {
        run("install-unreachable-once")
        assertEquals(2, countOf("installs.txt"))
        assertContains(taskLines, IosSetup.tryingAgain("Test iPhone"))
        assertEquals("com.example.hello exited with code 0.", taskLines.last())
    }

    @Test
    fun aLaunchThatCannotReachThePhoneIsTriedOnceMore() {
        run("launch-unreachable-once")
        assertEquals(2, countOf("launches.txt"))
        assertContains(taskLines, IosSetup.tryingAgain("Test iPhone"))
        // The first launch's error block went to the console file only.
        assertEquals(listOf("first line", "second line"), appLines.map { it.second })
        assertContains(File(logs, "runIosDevice.console").readText(), "A connection to this device could not be established.")
    }

    @Test
    fun aPhoneThatCannotBeReachedTwiceStopsTheRun() {
        val failure = assertFailsWith<GradleException> { run("unreachable") }
        assertEquals(2, countOf("installs.txt"))
        assertEquals(0, countOf("launches.txt"))
        assertTrue(failure.message.orEmpty().startsWith(IosSetup.phoneUnreachable("the phone")), failure.message)
        assertContains(failure.message.orEmpty(), "Wake and unlock it, keep it on the same Wi-Fi as this Mac or connect it with a cable")
    }

    @Test
    fun anInterruptDuringTheWaitEndsTheRunAtOnce() {
        var error: Throwable? = null
        val thread = Thread {
            try {
                run("locked", waits = PhoneWaits())
            } catch (e: InterruptedException) {
                error = e
            }
        }
        thread.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (IosSetup.waitingForUnlock("Test iPhone") !in taskLines && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertContains(taskLines, IosSetup.waitingForUnlock("Test iPhone"))
        val start = System.nanoTime()
        thread.interrupt()
        thread.join(10_000)
        val took = (System.nanoTime() - start) / 1_000_000
        assertFalse(thread.isAlive, "The run did not end after the interrupt.")
        assertTrue(error is InterruptedException, "The run ended with $error instead of the interrupt.")
        assertTrue(took < 2_000, "The run took $took ms to end.")
    }

    @Test
    fun aFailedInstallStopsBeforeTheLaunchAndShowsTheOutput() {
        val failure = assertFailsWith<GradleException> { run("install-fails") }
        assertContains(failure.message.orEmpty(), "devicectl could not install $app on Test iPhone (exit code 1). It printed:\n")
        assertContains(failure.message.orEmpty(), "ERROR: The application could not be installed: no space left.")
        assertContains(failure.message.orEmpty(), "The whole output is in ${File(logs, "runIosDevice-install.log")}.")
        assertEquals(1, calls().size, "The app was launched after a failed install.")
    }

    @Test
    fun theScreenshotComesBackToItsPathUnderTheRoot() {
        // The fake also reports a capture of a.png first, which must not pass for shots/a.png.
        val shot = File(root, "shots/a.png").apply {
            parentFile.mkdirs()
            writeText("old picture")
        }
        run("screenshot", mapOf("KLYPH_SCREENSHOT" to "20:shots/a.png"), screenshot = "shots/a.png")
        assertEquals("PNG", shot.readText())
        assertTrue("Screenshot: $shot" in taskLines, "$taskLines")
        assertEquals(
            "device copy from --device 11110001-0000-4000-8000-000000000001 --domain-type appDataContainer " +
                "--domain-identifier com.example.hello --source Library/Application Support/hello/shots/a.png " +
                "--destination ${File(logs, "runIosDevice-screenshot.tmp")}",
            calls().last(),
        )
        assertEquals(emptyList(), warnings)

        run("screenshot", screenshot = "a.png")
        assertContains(calls().last(), "--source Library/Application Support/hello/a.png ")
        assertEquals("PNG", File(root, "a.png").readText())
    }

    @Test
    fun anEmptyCopyLeavesTheOldPictureAndWarns() {
        val shot = File(root, "a.png").apply {
            parentFile.mkdirs()
            writeText("old picture")
        }
        run("screenshot-empty", screenshot = "a.png")
        assertEquals("old picture", shot.readText())
        assertEquals(1, warnings.size, "$warnings")
        val warning = warnings.single()
        assertTrue(warning.startsWith("devicectl could not copy the screenshot Documents/a.png back (exit code 0)."), warning)
    }

    @Test
    fun aMissingScreenshotIsSaidAndTheExitCodeStillDecides() {
        val failure = assertFailsWith<GradleException> { run("no-screenshot", screenshot = "shot.png") }
        assertContains(failure.message.orEmpty(), "com.example.hello exited with code 2.")
        assertEquals(
            listOf(
                "The screenshot shot.png was not written: the app printed no \"klyph: frame capture shot.png saved to …\" line, " +
                    "so it ended before that frame, could not save the file, " +
                    "or was built with a klyph older than 1.6, which prints no such line.",
            ),
            warnings,
        )
        assertFalse(calls().any { it.startsWith("device copy") }, "A copy ran without a capture line.")
    }

    /** Runs [scenario] on another thread, interrupts it once the fake printed `ready` and returns how long the run took to end. */
    private fun interrupted(scenario: String): Long {
        var error: Throwable? = null
        val thread = Thread {
            try {
                run(scenario)
            } catch (e: InterruptedException) {
                error = e
            }
        }
        thread.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (appLines.none { it.second == "ready" } && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(appLines.any { it.second == "ready" }, "The fake never got ready: $appLines")
        val start = System.nanoTime()
        thread.interrupt()
        thread.join(15_000)
        val took = (System.nanoTime() - start) / 1_000_000
        assertFalse(thread.isAlive, "The run did not end after the interrupt.")
        assertTrue(error is InterruptedException, "The run ended with $error instead of the interrupt.")
        return took
    }

    private fun fakeIsAlive(): Boolean {
        val pid = File(directory, "pid.txt").readText().trim().toLong()
        return ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
    }

    @Test
    fun anInterruptAsksTheAppToQuitThroughDevicectl() {
        val took = interrupted("wait")
        // devicectl got SIGINT, as from Ctrl-C in a terminal, which it passes to the app as a quit request.
        assertTrue(appLines.any { it.second == "quit requested" }, "$appLines")
        assertTrue(took < 2_000, "The run took $took ms to end.")
        assertFalse(fakeIsAlive())
    }

    @Test
    fun aToolThatIgnoresTheInterruptIsKilledWellInsideGradlesGrace() {
        val took = interrupted("stubborn")
        // Gradle force-stops a daemon still busy 10 s after a cancel.
        assertTrue(took < 8_000, "The run took $took ms to end.")
        assertTrue(took >= 4_000, "The run ended after $took ms, before the SIGINT grace.")
        assertFalse(fakeIsAlive(), "The tool still runs.")
    }

    @Test
    fun aFailingLineHandlerStopsTheTool() {
        val json = File(directory, "launch.json")
        val failure = assertFailsWith<IllegalStateException> {
            ToolProcess().run(listOf(script.path, "wait", "device", "process", "launch", "--json-output", json.path)) { line ->
                check(line != "ready") { "The console could not take $line." }
            }
        }
        assertEquals("The console could not take ready.", failure.message)
        assertFalse(fakeIsAlive(), "The tool still runs after the handler threw.")
    }
}
