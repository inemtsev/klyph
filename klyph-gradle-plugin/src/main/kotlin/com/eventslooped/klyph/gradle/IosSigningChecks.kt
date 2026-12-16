package com.eventslooped.klyph.gradle

import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * The signing checks of `checkIosSetup`: an Apple Development certificate, the team id and the
 * provisioning profile of an app already built. Pure functions over what `security` printed, as
 * [IosSigning] reads it, so the unit tests feed them recordings.
 */
internal object IosSigningChecks {
    /** How close to its end a profile is named as ending soon. */
    val PROFILE_WARNING: Duration = Duration.ofHours(24)

    /**
     * Returns the certificate check over [certificates] that can sign at [now], one per team.
     * Without a well-formed [teamId] it fails when there is none, since a newcomer learns the
     * team id from one. With one, it fails when other teams have certificates and that team has
     * none, which most likely means a typo, and it is only a note when there is no certificate at
     * all, as the phone build makes it when Xcode is signed in to that team. [certificates] is `null` when
     * `security` could not read the keychain, which [result] then says.
     */
    fun certificate(certificates: List<SigningCertificate>?, result: ToolResult, teamId: String?, now: Instant): SetupLine {
        val requirement = "Signing certificate"
        if (certificates == null) {
            return SetupLine(requirement, CheckState.UNKNOWN, "security could not read the keychain: ${result.firstErrorLine()}")
        }
        val teams = IosSetup.teamsOf(certificates, now)
        val team = teamId?.takeIf { IosApp.teamIdProblem(it, "klyph.ios.teamId or klyph { ios { teamId } }") == null }
        val own = teams.firstOrNull { it.teamId == team }
        return when {
            team == null && teams.isEmpty() -> SetupLine(requirement, CheckState.FAILED, IosSetup.noCertificate(certificates, now))
            team == null -> SetupLine(requirement, CheckState.OK, teams.joinToString("; ") { IosSetup.describe(it, now) } + ".")
            own != null -> SetupLine(requirement, CheckState.OK, IosSetup.describe(own, now) + ".")
            teams.isEmpty() -> SetupLine(requirement, CheckState.OK, IosSetup.noCertificateOfTeam(team))
            else -> SetupLine(requirement, CheckState.FAILED, IosSetup.certificateOfOtherTeam(team, teams, now))
        }
    }

    /**
     * Returns the team id check: met when [teamId] is set and has a team id's shape. Without one
     * it names the ids of [certificates] as lines to add, through [IosSetup.teamIdHint].
     */
    fun teamId(teamId: String?, certificates: List<SigningCertificate>?, now: Instant): SetupLine {
        val requirement = "Team id"
        val problem = teamId?.let { IosApp.teamIdProblem(it, "klyph.ios.teamId or klyph { ios { teamId } }") }
        return when {
            teamId == null -> SetupLine(requirement, CheckState.FAILED, "not set. " + IosSetup.teamIdHint(certificates, now))
            problem != null -> SetupLine(requirement, CheckState.FAILED, problem)
            else -> SetupLine(requirement, CheckState.OK, "$teamId.")
        }
    }

    /** Returns the line for a project whose phone app is not built yet, so it has no profile to read. */
    fun profileNotBuilt(): SetupLine =
        SetupLine(PROFILE, CheckState.OK, "no phone app built yet; runIosDevice signs one with a new profile.")

    /**
     * Returns the check of the profile in [app], the `.app` [task] builds, from [result], the
     * output of [IosSigning.profileCommand]: failed once it has ended, named when it ends within
     * [PROFILE_WARNING] of [now], with times in [zone].
     */
    fun profile(app: String, task: String, result: ToolResult, now: Instant, zone: ZoneId): SetupLine {
        val profile = if (result.succeeded()) IosSigning.profileOrNull(result.output) else null
        val requirement = "$PROFILE of $app"
        if (profile == null) {
            val reason = result.firstErrorLine()
            return SetupLine(requirement, CheckState.UNKNOWN, "security cms could not read its embedded.mobileprovision: $reason")
        }
        val ends = IosSetup.timeOf(profile.expiration, zone)
        val left = Duration.between(now, profile.expiration)
        return when {
            !left.isPositive -> SetupLine(requirement, CheckState.FAILED, IosSetup.profileEnded(app, ends, task))
            left < PROFILE_WARNING -> SetupLine(requirement, CheckState.OK, IosSetup.profileEndsSoon(ends, maxOf(left.toHours(), 1), task))
            else -> SetupLine(requirement, CheckState.OK, "valid until $ends, ${left.toDays()} days from now.")
        }
    }

    private const val PROFILE = "Provisioning profile"
}
