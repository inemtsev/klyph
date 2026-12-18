package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Runs a command and hands each line of its output, standard error included, to `onLine` on the
 * calling thread as it arrives. The calling thread waits in an interruptible call, which is how
 * Gradle stops a task on Ctrl-C or a cancelled build. The command then gets SIGINT, as from Ctrl-C
 * in a terminal, which `devicectl` passes to the app as a request to quit; Gradle's own `exec`
 * would kill it at once and give it no such chance.
 *
 * The stop has to end well inside the 10 seconds Gradle 9 gives a cancelled build before it
 * force-stops the daemon, which would take the whole daemon down and skip the rest of the stop.
 * So the command has [interruptGrace] milliseconds after SIGINT (4 s by default, time for a game
 * to end its frame and quit), then [terminateGrace] after SIGTERM (1 s), then it is killed, and
 * the output reader gets [readerGrace] (1 s) to hand over the last lines: about 6 s in all.
 */
internal class ToolProcess(
    private val interruptGrace: Long = 4_000,
    private val terminateGrace: Long = 1_000,
    private val readerGrace: Long = 1_000,
) {
    /**
     * Returns the exit code of [command] after passing each line of its output to [onLine]. When
     * [onLine] throws, the command is stopped as on an interrupt and the exception goes on.
     *
     * @throws InterruptedException if the thread is interrupted while the command runs.
     */
    fun run(command: List<String>, onLine: (String) -> Unit): Int {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        process.outputStream.close()
        val lines = LinkedBlockingQueue<Line>()
        val reader = Thread({
            try {
                process.inputStream.bufferedReader().useLines { all -> all.forEach { lines.put(Line.Text(it)) } }
            } finally {
                lines.put(Line.End)
            }
        }, "klyph ${command.firstOrNull()} output").apply {
            isDaemon = true
            start()
        }
        try {
            while (true) {
                when (val line = lines.poll(POLL_MILLIS, TimeUnit.MILLISECONDS)) {
                    is Line.Text -> onLine(line.text)
                    Line.End -> break
                    null -> Unit
                }
            }
            return process.waitFor()
        } catch (e: InterruptedException) {
            stop(process)
            reader.join(readerGrace)
            // What the command printed while it stopped, such as the game's last lines.
            generateSequence { lines.poll() }.filterIsInstance<Line.Text>().forEach { onLine(it.text) }
            throw e
        } finally {
            if (process.isAlive) stop(process)
        }
    }

    /** Asks [process] to end with SIGINT, then SIGTERM, then kills it, waiting at most the graces between. */
    private fun stop(process: Process) {
        if (endsAfter(interruptGrace, process) { ProcessBuilder("/bin/kill", "-INT", process.pid().toString()).start() }) return
        if (endsAfter(terminateGrace, process) { process.destroy() }) return
        process.destroyForcibly()
        waitQuietly(process, terminateGrace)
    }

    /** Runs [signal] and returns whether [process] ended within [grace] milliseconds of it. */
    private fun endsAfter(grace: Long, process: Process, signal: () -> Unit): Boolean {
        signal()
        return waitQuietly(process, grace)
    }

    /** Returns whether [process] ended within [millis], counting a second interrupt as no. */
    private fun waitQuietly(process: Process, millis: Long): Boolean = try {
        process.waitFor(millis, TimeUnit.MILLISECONDS)
    } catch (_: InterruptedException) {
        // Gradle interrupted again; the stop goes on to the next step without waiting.
        Thread.currentThread().interrupt()
        false
    }

    private sealed interface Line {
        class Text(val text: String) : Line
        object End : Line
    }

    private companion object {
        const val POLL_MILLIS = 100L
    }
}

/** The phone a run goes to: its [name] for the console and its CoreDevice [identifier] for `devicectl`. */
internal class RunDevice(val name: String, val identifier: String) {
    override fun toString(): String = "RunDevice($name, $identifier)"
}

/** Where a phone run prints: [task] for its own lines, [app] for the app's output, [warn] for what went missing. */
internal class RunConsole(val task: (String) -> Unit, val app: (String) -> Unit, val warn: (String) -> Unit) {
    override fun toString(): String = "RunConsole"
}

/**
 * Installs an app on a phone with `devicectl`, runs it with its output streamed to [console],
 * copies the screenshot back and judges how the app ended. [tool] starts `devicectl`
 * ([Devicectl.TOOL]; the tests pass a script that stands in for it), and [logs] gets every
 * command's output, named after [taskName].
 */
internal class IosDeviceRun(
    private val tool: List<String>,
    private val logs: File,
    private val taskName: String,
    private val console: RunConsole,
    private val process: ToolProcess = ToolProcess(),
) {
    /**
     * Installs [app], whose bundle id is [bundleId], on [device], runs it with [environment] and
     * returns once it exited with code 0. A relative [screenshot] path, the one given to
     * `klyph.screenshot`, is copied back to that path under [rootDirectory].
     *
     * @throws GradleException if the install fails, the app exits with another code or on a
     *   signal, or `devicectl` gives no result, as when the phone refuses to start the app.
     */
    fun run(
        app: File,
        bundleId: String,
        device: RunDevice,
        environment: Map<String, String>,
        screenshot: String?,
        rootDirectory: File,
    ) {
        logs.mkdirs()
        install(app, bundleId, device)

        val json = File(logs, "$taskName-launch.json").apply { delete() }
        val consoleFile = File(logs, "$taskName.console")
        console.task("Launching $bundleId on ${device.name}; its output follows, and Ctrl-C stops it.")
        // The file keeps the whole console; memory keeps the capture lines and the last lines,
        // which hold how the app ended or why it did not start.
        val captures = ArrayList<String>()
        val last = ArrayDeque<String>()
        var wasEndedByIos = false
        val code = consoleFile.bufferedWriter().use { out ->
            process.run(Devicectl.launchCommand(tool, device.identifier, bundleId, environment, json)) { line ->
                out.write(line)
                out.newLine()
                out.flush()
                if (CaptureLines.isCaptureLine(line)) captures += line
                if (TerminatedLines.isTerminatedLine(line)) wasEndedByIos = true
                last.addLast(line)
                if (last.size > IosFailures.RAW_LINES) last.removeFirst()
                if (!Devicectl.isOwnLine(line)) console.app(line)
            }
        }
        val output = last.joinToString("\n")
        val result = LaunchResult.read(json.takeIf { it.isFile }?.readText(), output)
        if (screenshot != null && result != LaunchResult.NoResult) {
            copyScreenshot(captures, screenshot, bundleId, device, rootDirectory)
        }
        if (wasEndedByIos && result is LaunchResult.Exited && result.code != 0) {
            throw GradleException("${endedByIos(bundleId)} Its output is above and in $consoleFile.")
        }
        failureOf(result, code, output, bundleId, consoleFile)?.let { throw GradleException(it) }
        console.task("$bundleId exited with code 0.")
    }

    /** Returns why the run of [bundleId] that ended with [result] failed, or `null` when it exited with code 0. */
    private fun failureOf(result: LaunchResult, code: Int, output: String, bundleId: String, consoleFile: File): String? = when (result) {
        is LaunchResult.Exited ->
            if (result.code == 0) null else "$bundleId exited with code ${result.code}. Its output is above and in $consoleFile."
        is LaunchResult.Signalled -> "${signalled(bundleId, result.signal)} Its output is above and in $consoleFile."
        LaunchResult.NoResult ->
            IosFailures.explain("devicectl ended with exit code $code and no result for $bundleId", output, consoleFile, bundleId)
    }

    private fun install(app: File, bundleId: String, device: RunDevice) {
        val json = File(logs, "$taskName-install.json").apply { delete() }
        val log = File(logs, "$taskName-install.log")
        console.task("Installing $app on ${device.name}.")
        val (code, output) = capture(Devicectl.installCommand(tool, device.identifier, app, json), log)
        if (code != 0) {
            val what = "devicectl could not install $app on ${device.name} (exit code $code)"
            throw GradleException(IosFailures.explain(what, output, log, bundleId))
        }
    }

    private fun copyScreenshot(captures: List<String>, requested: String, bundleId: String, device: RunDevice, rootDirectory: File) {
        val saved = CaptureLines.screenshotOrNull(captures, requested)
        if (saved == null) {
            console.warn(
                "The screenshot $requested was not written: the app printed no " +
                    "\"${CaptureLines.START}$requested${CaptureLines.MIDDLE}…\" line, so it ended before that frame, " +
                    "could not save the file, or was built with a klyph older than 1.6, which prints no such line.",
            )
            return
        }
        val source = CaptureLines.containerPathOrNull(saved)
        if (source == null) {
            console.warn("The screenshot was saved at $saved, outside the app's data folder, so it cannot be copied back.")
            return
        }
        val destination = rootDirectory.resolve(requested).normalize()
        // The copy lands beside the logs first, so an older file at the destination can never
        // pass for the new one.
        val copy = File(logs, "$taskName-screenshot.tmp").apply { delete() }
        val log = File(logs, "$taskName-copy.log")
        val (code, output) = capture(Devicectl.copyFromCommand(tool, device.identifier, bundleId, source, copy), log)
        if (code == 0 && copy.isFile && copy.length() > 0) {
            destination.parentFile?.mkdirs()
            Files.move(copy.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            console.task("Screenshot: $destination")
        } else {
            val what = "devicectl could not copy the screenshot $source back (exit code $code)"
            console.warn(IosFailures.explain(what, output, log, bundleId))
        }
    }

    /** Runs [command], writing its output to [log], and returns its exit code and output. */
    private fun capture(command: List<String>, log: File): Pair<Int, String> {
        val lines = ArrayList<String>()
        val code = process.run(command) { lines += it }
        val output = lines.joinToString("\n")
        log.writeText(output + "\n")
        return code to output
    }

    /** Returns the sentence for a game the player closed on the phone, or iOS ended, before it ended by itself. */
    private fun endedByIos(bundleId: String): String =
        "$bundleId was closed on the phone or ended by iOS before it ended by itself, so its SHUTDOWN systems did not run; " +
            "let it end by itself with -Pklyph.frames or -Pklyph.seconds."

    private fun signalled(bundleId: String, signal: Int): String = when (signal) {
        SIGKILL ->
            "$bundleId was ended by signal 9 (SIGKILL), as when iOS ends it while it is suspended in the background, " +
                "when a new install replaces it or when iOS stops it for using too much memory."
        else -> "$bundleId was ended by signal $signal${SIGNAL_NAMES[signal]?.let { " ($it)" } ?: ""}."
    }

    override fun toString(): String = "IosDeviceRun($taskName, logs=$logs)"

    private companion object {
        const val SIGKILL = 9
        val SIGNAL_NAMES: Map<Int, String> = mapOf(2 to "SIGINT", 6 to "SIGABRT", 10 to "SIGBUS", 11 to "SIGSEGV", 15 to "SIGTERM")
    }
}
