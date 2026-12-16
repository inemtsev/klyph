package com.eventslooped.klyph.gradle

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * What one run of an Apple tool gave: its [exitCode], `null` when it could not be started or
 * was stopped for taking too long, as [timedOut] says, what it printed on standard output,
 * [output], and on standard error, [errors], which holds the reason when [exitCode] is `null`.
 */
internal class ToolResult(val exitCode: Int?, val output: String, val errors: String = "", val timedOut: Boolean = false) {
    /** Returns whether the tool ran and exited with code 0. */
    fun succeeded(): Boolean = exitCode == 0

    /** Returns the first line of [errors], or of [output] when [errors] is empty, for a message. */
    fun firstErrorLine(): String =
        (errors.lineSequence() + output.lineSequence()).map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "no output"

    override fun toString(): String = "ToolResult(exitCode=$exitCode, ${output.length} characters, errors=${errors.take(80)})"
}

/** Runs the Apple tools the setup checks ask; the tests give answers recorded from real runs. */
internal fun interface IosTools {
    /** Returns what [command] printed and how it ended, stopping it after [timeoutSeconds]. */
    fun run(command: List<String>, timeoutSeconds: Long): ToolResult

    companion object {
        /** How long a tool may take, except `devicectl`'s device list. */
        const val TIMEOUT_SECONDS: Long = 20

        /**
         * How long `devicectl list devices` may take: after an Xcode update it first runs
         * `xcodebuild -runFirstLaunch`, which can take a minute.
         */
        const val DEVICES_TIMEOUT_SECONDS: Long = 120
    }
}

/** Returns what [command] printed and how it ended, stopping it after [IosTools.TIMEOUT_SECONDS]. */
internal fun IosTools.run(command: List<String>): ToolResult = run(command, IosTools.TIMEOUT_SECONDS)

/**
 * Runs each command as a child process with its standard input closed, so a tool that would ask
 * a question gets an end of input instead and nothing waits for a person. [developerDirectory]
 * is the shell's `DEVELOPER_DIR`, passed on as it is, or removed when `null` or empty, which
 * `xcode-select` ignores too, so the tools see the Xcode the build was started with. A command
 * still running after its time is stopped and counts as not run.
 */
internal class ProcessTools(private val developerDirectory: String?) : IosTools {
    override fun run(command: List<String>, timeoutSeconds: Long): ToolResult {
        val errors = File.createTempFile("klyph-tool", ".err")
        try {
            val builder = ProcessBuilder(command)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
                .redirectError(errors)
            val environment = builder.environment()
            val directory = developerDirectory?.takeIf { it.isNotEmpty() }
            if (directory == null) environment.remove(DEVELOPER_DIR) else environment[DEVELOPER_DIR] = directory
            val started = try {
                builder.start()
            } catch (e: IOException) {
                ToolResult(null, "", "${command.first()} could not be started: ${e.message}")
            }
            return if (started is Process) finish(started, command, errors, timeoutSeconds) else started as ToolResult
        } finally {
            errors.delete()
        }
    }

    private fun finish(process: Process, command: List<String>, errors: File, timeoutSeconds: Long): ToolResult {
        var output = ByteArray(0)
        val reader = thread(name = "klyph-tool-output", isDaemon = true) { output = process.inputStream.readBytes() }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return ToolResult(null, "", "${command.joinToString(" ")} gave no answer in $timeoutSeconds seconds.", timedOut = true)
        }
        // A child the tool left running may hold the output open; what came so far is enough.
        reader.join(READER_GRACE_MILLIS)
        return ToolResult(process.exitValue(), if (reader.isAlive) "" else output.toString(Charsets.UTF_8), errors.readText())
    }

    companion object {
        /** The variable that picks the Xcode the tools use, over `xcode-select`'s choice. */
        const val DEVELOPER_DIR: String = "DEVELOPER_DIR"

        private const val READER_GRACE_MILLIS = 2_000L
    }
}
