package com.eventslooped.klyph.gradle

import groovy.json.JsonException
import groovy.json.JsonSlurper
import org.gradle.api.GradleException

/**
 * The checks of the Mac and the phone, each a pure function over the output of the tool that
 * answers it, so the unit tests feed them recordings; the signing checks are in
 * [IosSigningChecks]. The sentences come from [IosSetup].
 */
internal object IosChecks {
    /** The command that prints the developer folder `xcode-select` picks, or `DEVELOPER_DIR` when it is set. */
    val XCODE_SELECT_COMMAND: List<String> = listOf("xcode-select", "-p")

    /** The command that prints the selected Xcode's version and build. */
    val XCODE_VERSION_COMMAND: List<String> = listOf("xcodebuild", "-version")

    /**
     * Returns the Xcode selection from [result], the output of [XCODE_SELECT_COMMAND]: met when it
     * names a folder that exists, as [isDirectory] says, and is not the Command Line Tools.
     * [developerDirectory] is the shell's `DEVELOPER_DIR`, which wins over `xcode-select`.
     */
    fun xcodeSelected(result: ToolResult, developerDirectory: String?, isDirectory: (String) -> Boolean): SetupLine {
        val requirement = "Xcode selected"
        val path = result.output.trim()
        if (!result.succeeded() || path.isEmpty()) {
            return SetupLine(requirement, CheckState.UNKNOWN, "xcode-select -p did not answer: ${result.firstErrorLine()}")
        }
        // xcode-select ignores an empty DEVELOPER_DIR, and so does this.
        val fromVariable = !developerDirectory.isNullOrEmpty()
        val isCommandLineTools = path.trimEnd('/').endsWith("/CommandLineTools")
        return when {
            isCommandLineTools || !isDirectory(path) ->
                SetupLine(requirement, CheckState.FAILED, IosSetup.xcodeNotSelected(path, isCommandLineTools, fromVariable))
            fromVariable -> SetupLine(requirement, CheckState.OK, "$path, from DEVELOPER_DIR.")
            else -> SetupLine(requirement, CheckState.OK, "$path.")
        }
    }

    /** Returns the version in the output of [XCODE_VERSION_COMMAND], such as `27.1`, or `null`. */
    fun xcodeVersionOrNull(output: String): String? =
        Regex("^Xcode (\\d+(?:\\.\\d+)*)", RegexOption.MULTILINE).find(output)?.groupValues?.get(1)

    /** Returns whether the dotted [version] is at least [minimum], as `27.1` is at least `26.0`. */
    fun isAtLeast(version: String, minimum: String): Boolean {
        val have = version.split('.').map { it.toIntOrNull() ?: 0 }
        val need = minimum.split('.').map { it.toIntOrNull() ?: 0 }
        val first = (0 until maxOf(have.size, need.size)).firstOrNull { have.getOrElse(it) { 0 } != need.getOrElse(it) { 0 } }
        return first == null || have.getOrElse(first) { 0 } > need.getOrElse(first) { 0 }
    }

    /** Returns the Xcode version check from [result], the output of [XCODE_VERSION_COMMAND]. */
    fun xcodeVersion(result: ToolResult): SetupLine {
        val requirement = "Xcode version"
        val version = xcodeVersionOrNull(result.output)
        return when {
            !result.succeeded() || version == null ->
                SetupLine(requirement, CheckState.UNKNOWN, "xcodebuild -version did not answer: ${result.firstErrorLine()}")
            !isAtLeast(version, IosSetup.MINIMUM_XCODE) -> SetupLine(requirement, CheckState.FAILED, IosSetup.xcodeTooOld(version))
            else -> SetupLine(requirement, CheckState.OK, "$version; klyph's iOS build is tested with ${IosSetup.MINIMUM_XCODE} and newer.")
        }
    }

    /** Returns the iPhone SDK check from [result], the output of [IosSupport.SDK_VERSION_COMMAND]. */
    fun iphoneSdk(result: ToolResult): SetupLine {
        val version = if (result.succeeded()) IosSupport.parseSdkVersion(result.output) else null
        return if (version != null) {
            SetupLine("iPhone SDK", CheckState.OK, "$version.")
        } else {
            SetupLine("iPhone SDK", CheckState.FAILED, IosSetup.noIphoneSdk(result.firstErrorLine()))
        }
    }

    /**
     * Returns the phone check from [result], the output of [Devicectl.listCommand], with the phone it
     * found: the one [IosDevices.findPhone] picks for [wanted], the `-Pklyph.ios.device` value.
     */
    fun phone(result: ToolResult, wanted: String?): Pair<SetupLine, IosDevice?> {
        val requirement = "iPhone"
        val devices = (if (result.succeeded()) devicesOrNull(result.output) else null)
        if (devices == null) {
            val why = if (result.timedOut) {
                "devicectl took too long to list the devices, as it can once after an Xcode update; run the task again."
            } else {
                "devicectl could not list the devices: ${result.firstErrorLine()}"
            }
            return SetupLine(requirement, CheckState.UNKNOWN, why) to null
        }
        return when (val choice = IosDevices.findPhone(devices, wanted)) {
            is DeviceChoice.Failed -> SetupLine(requirement, CheckState.FAILED, choice.message) to null
            is DeviceChoice.Chosen -> {
                val notes = choice.notes.joinToString("") { " $it" }
                SetupLine(requirement, CheckState.OK, "${choice.device.describe()}, paired with this Mac.$notes") to choice.device
            }
        }
    }

    /** Returns the Developer Mode check of [phone], or a line that says there is no phone to ask. */
    fun developerMode(phone: IosDevice?): SetupLine {
        val requirement = "Developer Mode"
        return when (phone?.developerMode) {
            null -> SetupLine(requirement, CheckState.UNKNOWN, if (phone == null) NO_PHONE else "devicectl does not say.")
            "disabled" -> SetupLine(requirement, CheckState.FAILED, IosSetup.developerModeOff(phone.describe()))
            else -> SetupLine(requirement, CheckState.OK, "on.")
        }
    }

    /**
     * Returns whether the output of [Devicectl.lockStateCommand], [json], says the phone is locked, from
     * `result.passcodeRequired`, or `null` when it does not say. Recordings of one phone read
     * `false` while it was unlocked and `true` half a minute later, locked, so the flag follows
     * the lock; the launch is still the authority, and a run relaunches whatever it says.
     */
    fun isLockedOrNull(json: String): Boolean? = try {
        ((JsonSlurper().parseText(json) as? Map<*, *>)?.get("result") as? Map<*, *>)?.get("passcodeRequired") as? Boolean
    } catch (_: JsonException) {
        null
    }

    private fun devicesOrNull(json: String): List<IosDevice>? = try {
        IosDevices.parse(json)
    } catch (_: GradleException) {
        null
    }

    /**
     * Returns the note on the lock of [phone], as [IosDevice.describe] gives it, from [result],
     * the output of [Devicectl.lockStateCommand]; both are `null` when no phone was found. It counts as no
     * requirement: a run waits for the phone to be unlocked when it refuses the launch. A phone
     * this Mac could not reach, which [result] then says, is an `UNKNOWN` line, since a run could
     * not install the game either.
     */
    fun lock(phone: String?, result: ToolResult?): SetupLine {
        val requirement = "Phone lock"
        if (phone != null && result != null && isUnreachable(result)) {
            return SetupLine(requirement, CheckState.UNKNOWN, IosSetup.phoneUnreachable(phone))
        }
        val locked = result?.takeIf { it.succeeded() }?.let { isLockedOrNull(it.output) }
        val text = when {
            phone == null || result == null -> NO_PHONE
            locked == null -> "devicectl could not ask the phone: ${result.firstErrorLine()}"
            locked -> IosSetup.REPORTS_LOCKED
            else -> "the phone reports itself unlocked."
        }
        return SetupLine(requirement, CheckState.NOTE, text)
    }

    /** Returns whether [result] of a `devicectl` call says this Mac could not reach the phone. */
    fun isUnreachable(result: ToolResult): Boolean = !result.succeeded() && IosFailures.UNREACHABLE.matches(result.output + result.errors)

    private const val NO_PHONE = "there is no phone to ask; see the iPhone line."
}
