package com.eventslooped.klyph.gradle

import java.io.File

/**
 * A stop recognised in the output of `xcodebuild` or `devicectl`: [name] for the tests, the
 * [texts] of which any one marks it, as a tool printed them in a recording, and the [stop]
 * sentence for the app's bundle id, from [IosSetup].
 */
internal class IosFailure(val name: String, val texts: List<String>, val stop: (bundleId: String) -> String) {
    /** Returns whether [output] holds one of [texts]. */
    fun matches(output: String): Boolean = texts.any { output.contains(it) }

    override fun toString(): String = "IosFailure($name)"
}

/**
 * Turns the output of a failed Xcode tool into the stop it means, with its fix. Only texts taken
 * from a recording get an entry, since Apple's wording changes between Xcode releases; output
 * that matches none is shown as it is, with where it was saved.
 */
internal object IosFailures {
    /**
     * The phone has not trusted the developer yet: the first launch of a free team's app.
     * Recorded on Xcode 27.1, where an app whose profile ended two days before was refused in
     * the same words.
     */
    val UNTRUSTED_DEVELOPER: IosFailure = IosFailure(
        name = "untrusted developer",
        texts = listOf("its profile has not been explicitly trusted by the user"),
        stop = IosSetup::untrustedDeveloper,
    )

    /**
     * The phone was locked when the app was to start: CoreDeviceError 10002, which SpringBoard
     * denied "for reason: Locked". Recorded on Xcode 27.1 with iOS 27.2.1.
     */
    val LOCKED: IosFailure = IosFailure(
        name = "locked phone",
        texts = listOf("because the device was not, or could not be, unlocked", "(SBMainWorkspace) for reason: Locked"),
        stop = IosSetup::launchLocked,
    )

    /**
     * This Mac could not reach the phone: CoreDeviceError 4000, recorded from `lockState` on
     * Xcode 27.1 with a phone idle for two days, which answered the same question 4 s later. The
     * run tries once more before it stops with this.
     */
    val UNREACHABLE: IosFailure = IosFailure(
        name = "unreachable phone",
        texts = listOf("A connection to this device could not be established."),
        stop = { _ -> IosSetup.phoneUnreachable("the phone") },
    )

    /** Every recognised stop, the first match winning. */
    val all: List<IosFailure> = listOf(UNTRUSTED_DEVELOPER, LOCKED, UNREACHABLE)

    /** Returns the stop [output] shows for [bundleId], or `null` when it matches no recorded text. */
    fun explainOrNull(output: String, bundleId: String): String? = all.firstOrNull { it.matches(output) }?.stop?.invoke(bundleId)

    /**
     * Returns the message of a failed step, [what] (`devicectl could not install the app`):
     * the stop [output] shows and where the output was saved, [savedOutput], or, when it shows
     * none, [what], the output's last lines as they are and [savedOutput].
     */
    fun explain(what: String, output: String, savedOutput: File, bundleId: String): String {
        explainOrNull(output, bundleId)?.let { return "$it The tool's output is in $savedOutput." }
        val lines = output.lines().map { it.trimEnd() }.filter { it.isNotEmpty() }
        val shown = lines.takeLast(RAW_LINES)
        val cut = if (lines.size > shown.size) "(the last ${shown.size} of ${lines.size} lines)\n" else ""
        val raw = if (shown.isEmpty()) "It printed nothing." else "It printed:\n$cut${shown.joinToString("\n")}"
        return "$what. $raw\nThe whole output is in $savedOutput."
    }

    /** How many of the last lines of unknown output a message shows. */
    const val RAW_LINES: Int = 20
}
