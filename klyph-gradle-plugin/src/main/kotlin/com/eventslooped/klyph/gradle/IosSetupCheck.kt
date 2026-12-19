package com.eventslooped.klyph.gradle

import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * How a requirement of the iOS setup stands: met, not met, or not known because the tool that
 * would tell could not run or had nothing to ask. Only [OK] passes. A [NOTE] is no requirement,
 * only how something stands now, and is not counted.
 */
internal enum class CheckState(val label: String) {
    OK("ok"),
    FAILED("FAIL"),
    UNKNOWN("UNKNOWN"),
    NOTE("note"),
}

/**
 * One line of `checkIosSetup`: the [requirement], its [state] and a [text] that says what was
 * found and, when it is not met, the fix. A text of several lines continues indented under the
 * first.
 */
internal class SetupLine(val requirement: String, val state: CheckState, val text: String) {
    /** Returns the line as the task prints it, such as `ok      Xcode version: 27.1.`. */
    fun render(): String {
        val lines = text.lines()
        val indent = " ".repeat(LABEL_WIDTH + 1)
        return (listOf("${state.label.padEnd(LABEL_WIDTH)} $requirement: ${lines.first()}") + lines.drop(1).map { indent + it })
            .joinToString("\n")
    }

    override fun toString(): String = "SetupLine($requirement, $state, $text)"

    private companion object {
        const val LABEL_WIDTH = 7
    }
}

/**
 * An app the project may have built for a phone: its [label], such as `squish.app (Release)`,
 * the [task] that builds it again and its [directory].
 */
internal class BuiltApp(val label: String, val task: String, val directory: File) {
    override fun toString(): String = "BuiltApp($label, $directory)"
}

/**
 * What the phone tasks' own checks found before they build: [stops], the sentences they stop
 * with, and [warnings], which they print and go on after.
 */
internal class PhoneBuildCheck(val stops: List<String>, val warnings: List<String>) {
    override fun toString(): String = "PhoneBuildCheck(stops=$stops, warnings=$warnings)"
}

/**
 * Asks the Apple tools, through [tools], about every requirement of running a game on a phone
 * and turns their answers into [SetupLine]s through the pure checks of [IosChecks] and
 * [IosSigningChecks]. [now] and [zone] date the certificate and the profiles, and `devicectl`
 * writes its answers into files in [scratch].
 */
internal class IosSetupCheck(
    private val tools: IosTools,
    private val now: Instant,
    private val zone: ZoneId,
    private val scratch: File,
    private val retryDelayMillis: Long = RETRY_DELAY_MILLIS,
    private val isDirectory: (String) -> Boolean = { File(it).isDirectory },
) {
    /**
     * Returns one line per requirement, in the order a newcomer meets them: the Mac, Xcode, the
     * iPhone SDK, a certificate, the team id, the phone [wanted] names or the paired one, its
     * Developer Mode and lock, and the profile of each of [apps] built so far. [team] is the
     * id set and where it came from, if any, [developerDirectory] the shell's `DEVELOPER_DIR` and [macOS] the
     * system's version.
     */
    fun lines(team: IosSetting?, wanted: String?, developerDirectory: String?, apps: List<BuiltApp>, macOS: String): List<SetupLine> {
        val lines = mutableListOf(SetupLine("Mac", CheckState.OK, "macOS $macOS on Apple silicon."))
        lines += IosChecks.xcodeSelected(tools.run(IosChecks.XCODE_SELECT_COMMAND), developerDirectory, isDirectory)
        lines += IosChecks.xcodeVersion(tools.run(IosChecks.XCODE_VERSION_COMMAND))
        lines += IosChecks.iphoneSdk(tools.run(IosSupport.SDK_VERSION_COMMAND))
        val (certificates, result) = certificates()
        lines += IosSigningChecks.certificate(certificates, result, team, now)
        lines += IosSigningChecks.teamId(team, certificates, now)
        val devices = runJson("devices.json", IosTools.DEVICES_TIMEOUT_SECONDS) { Devicectl.listCommand(it) }
        val (phoneLine, phone) = IosChecks.phone(devices, wanted)
        lines += phoneLine
        lines += IosChecks.developerMode(phone)
        val lock = phone?.let { found ->
            val ask = { runJson("lockstate.json", IosTools.TIMEOUT_SECONDS) { Devicectl.lockStateCommand(found.identifier, it) } }
            val first = ask()
            // A phone idle for a while often answers a few seconds after it could not be reached.
            if (IosChecks.isUnreachable(first)) {
                Thread.sleep(retryDelayMillis)
                ask()
            } else {
                first
            }
        }
        lines += IosChecks.lock(phone?.describe(), lock)
        val profiles = apps.map { File(it.directory, "embedded.mobileprovision") }
        if (profiles.none { it.isFile }) lines += IosSigningChecks.profileNotBuilt()
        for ((app, profile) in apps.zip(profiles)) {
            if (profile.isFile) {
                lines += IosSigningChecks.profile(app.label, app.task, tools.run(IosSigning.profileCommand(profile)), now, zone)
            }
        }
        return lines
    }

    companion object {
        /** How long to wait before asking a phone that could not be reached once more. */
        const val RETRY_DELAY_MILLIS: Long = 3_000
    }

    /**
     * Runs the `devicectl` command [command] makes for a JSON file named [name] in [scratch] and
     * returns its result with that file's text as the output; the tool's own output, which then
     * says why there is no file, becomes the errors when it printed none.
     */
    private fun runJson(name: String, timeoutSeconds: Long, command: (File) -> List<String>): ToolResult {
        val json = File(scratch, name).apply { delete() }
        val result = tools.run(command(json), timeoutSeconds)
        val text = json.takeIf { it.isFile }?.readText().orEmpty()
        json.delete()
        return ToolResult(result.exitCode, text, result.errors.ifBlank { result.output }, result.timedOut)
    }

    /**
     * Returns the checks a phone build for [team] makes before anything links: an Xcode too
     * old stops it, and no certificate of the team is a warning, as `xcodebuild` makes one when
     * Xcode is signed in to that team; with certificates of other teams it says so, as
     * `checkIosSetup` does. The phone itself is judged by [IosDevices.choose].
     */
    fun phoneBuild(team: IosSetting): PhoneBuildCheck {
        val teamId = team.value
        val version = IosChecks.xcodeVersion(tools.run(IosChecks.XCODE_VERSION_COMMAND))
        val teams = certificates().first?.let { IosSetup.teamsOf(it, now) }
        val warning = when {
            teams == null || teams.any { it.teamId == teamId } -> null
            teams.isEmpty() -> IosSetup.noCertificateOfTeam(teamId)
            else -> IosSetup.certificateOfOtherTeam(team, teams, now)
        }
        return PhoneBuildCheck(
            stops = listOfNotNull(version.text.takeIf { version.state == CheckState.FAILED }),
            warnings = listOfNotNull(warning),
        )
    }

    /** Returns the hint for a phone task with no team id, from the keychain's certificates. */
    fun teamIdHint(): String = IosSetup.teamIdHint(certificates().first, now)

    /**
     * Returns the keychain's Apple Development certificates, each marked by whether `security
     * find-identity` lists it as a valid signing identity, or `null` when the keychain could not
     * be read, with the result that says why.
     */
    private fun certificates(): Pair<List<SigningCertificate>?, ToolResult> {
        val result = tools.run(IosSigning.CERTIFICATES_COMMAND)
        val identities = if (result.succeeded()) tools.run(IosSigning.IDENTITIES_COMMAND) else result
        return when {
            !identities.succeeded() -> null to identities
            else -> IosSigning.withIdentities(IosSigning.certificates(result.output), identities.output) to result
        }
    }
}
