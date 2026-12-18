package com.eventslooped.klyph.gradle

import groovy.json.JsonException
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.io.File

/**
 * The `devicectl` command lines of the phone run tasks, and how their output is read. [tool] is
 * the command that starts `devicectl`, `xcrun devicectl` outside the tests.
 */
internal object Devicectl {
    /** The command that starts `devicectl`. */
    val TOOL: List<String> = listOf("xcrun", "devicectl")

    /** Returns the command that writes the devices this Mac knows into [jsonOutput]. */
    fun listCommand(jsonOutput: File, tool: List<String> = TOOL): List<String> =
        tool + listOf("list", "devices", "--json-output", jsonOutput.path)

    /** Returns the command that asks the phone [identifier] whether it is locked and writes the answer into [jsonOutput]. */
    fun lockStateCommand(identifier: String, jsonOutput: File, tool: List<String> = TOOL): List<String> =
        tool + listOf("device", "info", "lockState", "--device", identifier, "--timeout", "10", "--json-output", jsonOutput.path)

    /** Returns the command that installs [app] on the device whose CoreDevice id is [identifier]. */
    fun installCommand(tool: List<String>, identifier: String, app: File, jsonOutput: File): List<String> =
        tool + listOf("device", "install", "app", "--device", identifier, app.path, "--json-output", jsonOutput.path)

    /**
     * Returns the command that starts [bundleId] on the device [identifier] with [environment],
     * ending any copy that still runs, and streams its output until it ends. The result goes to
     * [jsonOutput]: `devicectl` refuses `--json-output -` together with `--console`.
     */
    fun launchCommand(
        tool: List<String>,
        identifier: String,
        bundleId: String,
        environment: Map<String, String>,
        jsonOutput: File,
    ): List<String> {
        val variables = if (environment.isEmpty()) emptyList() else listOf("--environment-variables", JsonOutput.toJson(environment))
        return tool + listOf("device", "process", "launch", "--device", identifier, "--console", "--terminate-existing") +
            variables + listOf("--json-output", jsonOutput.path, bundleId)
    }

    /**
     * Returns the command that copies the file at [source], a path inside the data folder of
     * [bundleId] on the device [identifier], to [destination] on this Mac.
     */
    fun copyFromCommand(tool: List<String>, identifier: String, bundleId: String, source: String, destination: File): List<String> =
        tool + listOf(
            "device", "copy", "from", "--device", identifier,
            "--domain-type", "appDataContainer", "--domain-identifier", bundleId,
            "--source", source, "--destination", destination.path,
        )

    private val ownLines = listOf(
        Regex("Launched application with .+ bundle identifier\\."),
        Regex("Waiting for the application to terminate.*"),
        TERMINATED_WITH_CODE,
        TERMINATED_BY_SIGNAL,
    )

    /**
     * Returns whether [line] of a launch's console is `devicectl`'s own report of starting,
     * waiting for and ending the app, which the run task replaces with its own lines.
     */
    fun isOwnLine(line: String): Boolean = ownLines.any { it.matches(line.trim()) }

    /** Returns whether [line] is `devicectl`'s report that the app started, which comes before the app's own output. */
    fun isLaunchLine(line: String): Boolean = ownLines.first().matches(line.trim())
}

private val TERMINATED_WITH_CODE = Regex("The app terminated with the exit code (-?\\d+)\\.")
private val TERMINATED_BY_SIGNAL = Regex("App terminated due to signal (\\d+)\\.")

/** How an app started with `devicectl device process launch --console` ended. */
internal sealed interface LaunchResult {
    /** The app exited by itself with [code]. */
    class Exited(val code: Int) : LaunchResult {
        override fun toString(): String = "Exited($code)"
    }

    /**
     * The app was ended by [signal]: 9 when iOS ended it while it was suspended in the background,
     * as after the player went to the home screen and then closed it from the app switcher, when a
     * new install replaced it or when iOS stopped it for using too much memory. A game closed from
     * the app switcher while on screen exits with code 2 instead, after [TerminatedLines]' line.
     */
    class Signalled(val signal: Int) : LaunchResult {
        override fun toString(): String = "Signalled($signal)"
    }

    /** `devicectl` gave no termination result, as when the phone refused to start the app. */
    object NoResult : LaunchResult {
        override fun toString(): String = "NoResult"
    }

    companion object {
        /**
         * Returns the result in the launch's [json] output, `result.terminationResult`, or, when
         * that is missing or unreadable, in the last line of its [console] that reports one.
         * `devicectl` exits with the app's code but also with 1 when it refused to start the
         * app, so its own exit code tells nothing apart.
         */
        fun read(json: String?, console: String): LaunchResult = json?.let { fromJsonOrNull(it) } ?: fromConsole(console)

        private fun fromJsonOrNull(json: String): LaunchResult? {
            val root = try {
                JsonSlurper().parseText(json)
            } catch (_: JsonException) {
                return null
            }
            val termination = ((root as? Map<*, *>)?.get("result") as? Map<*, *>)?.get("terminationResult") as? Map<*, *>
            val code = termination?.get("exitCode") as? Number
            val signal = termination?.get("terminatingSignal") as? Number
            return when {
                code != null -> Exited(code.toInt())
                signal != null -> Signalled(signal.toInt())
                else -> null
            }
        }

        private fun fromConsole(console: String): LaunchResult =
            console.lines().asReversed().firstNotNullOfOrNull { fromLineOrNull(it.trim()) } ?: NoResult

        private fun fromLineOrNull(line: String): LaunchResult? =
            TERMINATED_WITH_CODE.matchEntire(line)?.let { Exited(it.groupValues[1].toInt()) }
                ?: TERMINATED_BY_SIGNAL.matchEntire(line)?.let { Signalled(it.groupValues[1].toInt()) }
    }
}

/**
 * Reads the line the engine prints when iOS ends the game before it ended by itself, as when the
 * player closes it from the app switcher while it is on screen: `klyph: iOS ended the app before
 * it ended by itself, so no SHUTDOWN system ran.`, after which the game exits with code 2. The
 * text is `TERMINATED_LINE` in klyph-platform's `MainRunner.kt`, which a test reads to keep the
 * two equal.
 */
internal object TerminatedLines {
    /** The start of the line, which is all the run matches. */
    const val START: String = "klyph: iOS ended the app"

    /** Returns whether [line] is that line. */
    fun isTerminatedLine(line: String): Boolean = line.startsWith(START)
}

/**
 * Reads the line the engine prints when it saves a frame capture in the game's save folder,
 * which is where captures go on a phone: `klyph: frame capture <path as asked for> saved to
 * <full path>`. The text is `captureSavedLine` in klyph-platform's `FrameCapture.kt`, which a test
 * reads to keep the two equal.
 */
internal object CaptureLines {
    /** The start of every capture line. */
    const val START: String = "klyph: frame capture "

    /** What stands between the path asked for and the full path. */
    const val MIDDLE: String = " saved to "

    private val container = Regex("(?:/private)?/var/mobile/Containers/Data/Application/[0-9A-Fa-f-]+/(.+)")

    /** Returns whether [line] is a capture line, of any path. */
    fun isCaptureLine(line: String): Boolean = line.startsWith(START) && line.contains(MIDDLE)

    /**
     * Returns the full path in [line] when it reports the capture asked for as [requested], the
     * path given to `klyph.screenshot`, or `null` when it reports anything else.
     */
    fun savedPathOrNull(line: String, requested: String): String? =
        line.trimEnd().takeIf { it.startsWith(START + requested + MIDDLE) }?.removePrefix(START + requested + MIDDLE)

    /**
     * Returns [path] inside the app's data folder, as `devicectl device copy from --domain-type
     * appDataContainer` takes it, or `null` when [path] is not in such a folder.
     */
    fun containerPathOrNull(path: String): String? = container.matchEntire(path)?.groupValues?.get(1)

    /** Returns the full path of the last of [lines] that reports the capture [requested], or `null` when none does. */
    fun screenshotOrNull(lines: List<String>, requested: String): String? =
        lines.asReversed().firstNotNullOfOrNull { savedPathOrNull(it, requested) }
}
