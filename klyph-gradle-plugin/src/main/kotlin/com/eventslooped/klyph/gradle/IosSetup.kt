package com.eventslooped.klyph.gradle

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The sentences the iOS tasks stop with when the Mac or the phone is not ready: Xcode, the
 * signing certificate and team id, a paired phone with Developer Mode on and unlocked at launch,
 * a trusted developer and a current provisioning profile. Each names what to do, where, and an example
 * value. They live in one place so that `checkIosSetup`, the checks the phone tasks make first,
 * and the explanations [IosFailures] gives for a tool's output say the same thing in the same
 * words; that is why this object holds more functions than detekt allows.
 */
@Suppress("TooManyFunctions")
internal object IosSetup {
    /** The oldest Xcode the checks accept: klyph's iOS build is built and tested with it and newer. */
    const val MINIMUM_XCODE: String = "26.0"

    /** Where Xcode puts its developer folder, which the fixes name. */
    const val XCODE_DEVELOPER_DIRECTORY: String = "/Applications/Xcode.app/Contents/Developer"

    /** Returns the stop off a Mac, whose own target is [host]. */
    fun notAMac(host: String): String =
        "iOS apps build only on a Mac with Xcode, and this machine builds $host. " +
            "Run the iOS tasks on a Mac; the desktop tasks work here as before."

    /** Returns the stop on a Mac without the iPhone SDK, which [command] failed to find. */
    fun noXcode(command: String): String =
        "This Mac has no iPhone SDK: $command failed, as it does with only the Command Line Tools. " +
            "Install Xcode from the App Store, then run sudo xcode-select -s $XCODE_DEVELOPER_DIRECTORY; " +
            "./gradlew checkIosSetup shows the whole setup."

    /**
     * Returns the `checkIosSetup` line when the iPhone SDK is missing, which the tool said in
     * [error]: it comes with Xcode, so the Xcode lines above it say what to fix.
     */
    fun noIphoneSdk(error: String): String =
        "none, as ${IosSupport.SDK_VERSION_COMMAND.joinToString(" ")} says \"$error\". " +
            "The iPhone SDK comes with Xcode, so fix the Xcode lines above; if they are ok, reinstall Xcode from the App Store."

    /**
     * Returns the fix when the developer folder at [path] is not an Xcode: it does not exist, or
     * it holds only the Command Line Tools, as [isCommandLineTools] says. [fromVariable] says
     * whether `DEVELOPER_DIR` picked it, which wins over `xcode-select`.
     */
    fun xcodeNotSelected(path: String, isCommandLineTools: Boolean, fromVariable: Boolean): String {
        val what = if (isCommandLineTools) "the Command Line Tools, which hold no iPhone SDK" else "a folder that does not exist"
        return if (fromVariable) {
            "DEVELOPER_DIR=$path in the shell picks $what, and it wins over xcode-select. " +
                "Unset DEVELOPER_DIR, or set it to an Xcode, as in DEVELOPER_DIR=$XCODE_DEVELOPER_DIRECTORY."
        } else {
            "xcode-select picks $path, $what. " +
                "Install Xcode from the App Store if it is not there, then run sudo xcode-select -s $XCODE_DEVELOPER_DIRECTORY."
        }
    }

    /** Returns the fix when the selected Xcode is [version], older than [MINIMUM_XCODE]. */
    fun xcodeTooOld(version: String): String =
        "Xcode $version is older than $MINIMUM_XCODE, and klyph's iOS build is built and tested with Xcode $MINIMUM_XCODE and newer. " +
            "Update Xcode from the App Store."

    /**
     * Returns why no certificate of [certificates] can sign at [now], and how one comes to exist:
     * there is none, every one has ended, none has its private key here or all were revoked, or
     * none names a team. Xcode makes one once it is signed in to an Apple account.
     */
    fun noCertificate(certificates: List<SigningCertificate>, now: Instant): String {
        val valid = certificates.filter { now.isBefore(it.notAfter) }
        val state = when {
            certificates.isEmpty() -> "The keychain holds no Apple Development certificate."
            valid.isEmpty() -> "Every Apple Development certificate in the keychain has ended, the last on " +
                "${dayOf(certificates.maxOf { it.notAfter })}."
            valid.none { it.canSign } -> "No Apple Development certificate in the keychain can sign: " +
                "its private key is not in this keychain, or it was revoked."
            else -> "The Apple Development certificates in the keychain name no team, so they give no team id."
        }
        return "$state Sign in to Xcode with your Apple ID under Xcode, Settings, Accounts, then press Manage Certificates there " +
            "and add an Apple Development certificate, or build any app for a phone in Xcode once."
    }

    /**
     * Returns the note when the keychain holds no certificate that can sign, and [teamId] is set.
     * A phone build makes one when Xcode is signed in to the team's Apple ID, so this is not a
     * failure.
     */
    fun noCertificateOfTeam(teamId: String): String =
        "The keychain holds no certificate of team $teamId yet. assembleIosDevice makes one when Xcode is signed in to that " +
            "team's Apple ID under Settings, Accounts; Manage Certificates there makes one at once."

    /**
     * Returns the failure when the team id set, [team], has no certificate in the keychain but
     * [teams], one certificate per team as [teamsOf] gives them, have: most likely a typo. It
     * names where the id came from and the line to paste for each of [teams], which wins over
     * `ios { teamId }`, then how to add a certificate when [team] is a second team after all.
     * [now] dates the certificates.
     */
    fun certificateOfOtherTeam(team: IosSetting, teams: List<SigningCertificate>, now: Instant): String {
        val teamId = team.value
        val which = if (teams.size == 1) {
            "only of ${describe(teams.single(), now)}. If the id is mistyped, use that team:\n    klyph.ios.teamId=${teams.single().teamId}"
        } else {
            "only of these teams. If the id is mistyped, use one of them:\n" +
                teams.joinToString("\n") { "    klyph.ios.teamId=${it.teamId}   for ${describe(it, now)}" }
        }
        return "The team id is $teamId, from ${team.source}, and the keychain holds no certificate of that team, $which\n" +
            "If $teamId is right, it is a second team: in Xcode, Settings, Accounts, select that team, press Manage Certificates " +
            "and add an Apple Development certificate."
    }

    /** Returns the stop for [task], which signs the app, when no team id is set; [hint] is [teamIdHint]'s. */
    fun missingTeamId(task: String, hint: String): String = "$task signs the app with your Apple team, and no team id is set. $hint"

    /**
     * Returns the hint for a build with no team id: the line to add to
     * `~/.gradle/gradle.properties` for each team that has a certificate in [certificates] that
     * can sign at [now], one line per team with its name and the latest end date so that several
     * can be told apart, or, with none, why and how one comes to exist. `null` [certificates]
     * means the keychain could not be read. The plugin uses none of these ids by itself.
     */
    fun teamIdHint(certificates: List<SigningCertificate>?, now: Instant): String {
        val teams = teamsOf(certificates.orEmpty(), now)
        return when {
            certificates == null ->
                "Add klyph.ios.teamId=${IosApp.EXAMPLE_TEAM_ID}, with your own team id, to ~/.gradle/gradle.properties; " +
                    "it is the OU of your Apple Development certificate in Keychain Access."
            teams.isEmpty() ->
                noCertificate(certificates, now) + " Then ./gradlew checkIosSetup names the line to add to " +
                    "~/.gradle/gradle.properties, klyph.ios.teamId=<your team id>."
            teams.size == 1 -> "Add this line to ~/.gradle/gradle.properties for the team of your certificate, " +
                "${describe(teams.single(), now)}:\n    klyph.ios.teamId=${teams.single().teamId}"
            else -> "Add one of these lines to ~/.gradle/gradle.properties, for the team that should sign the app:\n" +
                teams.joinToString("\n") { "    klyph.ios.teamId=${it.teamId}   for ${describe(it, now)}" }
        }
    }

    /**
     * Returns one certificate per team among [certificates] that can sign at [now], the one that
     * lasts longest, in the order the teams first appear.
     */
    fun teamsOf(certificates: List<SigningCertificate>, now: Instant): List<SigningCertificate> =
        certificates.filter { it.isValidAt(now) && it.teamId != null }.groupBy { it.teamId }.values
            .map { team -> team.maxBy { it.notAfter } }

    /**
     * Returns [certificate] as the hints and checks name it: its team id, the team's name and its
     * end date, as `team ABCDE12345 (Jane Doe), valid until 2027-12-09`. The certificate's own
     * name is left out, since it holds the developer's Apple ID or name.
     */
    fun describe(certificate: SigningCertificate, now: Instant): String {
        val name = certificate.teamName?.let { " ($it)" } ?: ""
        val end = if (now.isBefore(certificate.notAfter)) "valid until" else "ended on"
        return "team ${certificate.teamId ?: "without an id"}$name, $end ${dayOf(certificate.notAfter)}"
    }

    /** Returns the stop when `devicectl` lists no iPhone or iPad at all. */
    fun noPhone(): String =
        "No iPhone or iPad is connected. " +
            "Plug the phone into this Mac with a cable, unlock it and tap Trust, then run the task again."

    /** Returns the stop when [phone], as [IosDevice.describe] gives it, is not paired with this Mac. */
    fun notPaired(phone: String): String =
        "$phone is not paired with this Mac. " +
            "Connect it with a cable, unlock it and tap Trust, or pair it in Xcode under Window > Devices and Simulators."

    /** Returns the stop when [phone], as [IosDevice.describe] gives it, has Developer Mode off. */
    fun developerModeOff(phone: String): String =
        "$phone has Developer Mode off, so it runs no app built here. " +
            "Turn it on in the phone's Settings, Privacy & Security, Developer Mode; the phone restarts, then run the task again."

    /** Returns the line `runIosDevice` prints when [phone], as [IosDevice.describe] gives it, refused the launch as locked. */
    fun waitingForUnlock(phone: String): String = "Unlock $phone to start the game; waiting up to a minute."

    /** Returns the stop when the phone did not start [bundleId] because it stayed locked. */
    fun launchLocked(bundleId: String): String =
        "The phone stayed locked, so it did not start $bundleId. " +
            "The app is installed, so the next run is quick: unlock the phone and run the task again."

    /**
     * The `checkIosSetup` note on a phone that reports itself locked. The report can lag behind
     * the phone, so the note says only what the phone reported; a run asks for the unlock if the
     * launch finds it locked.
     */
    const val REPORTS_LOCKED: String = "the phone reports itself locked; runIosDevice asks for the unlock if it still is."

    /** Returns the line `runIosDevice` prints before it tries [phone], as [IosDevice.describe] gives it, a second time. */
    fun tryingAgain(phone: String): String = "Could not reach $phone; trying once more."

    /**
     * Returns the stop, or the `checkIosSetup` line, when this Mac could not reach [phone] twice
     * in a row, as `devicectl`'s CoreDeviceError 4000 says. A phone idle for a while is often
     * reachable again seconds later.
     */
    fun phoneUnreachable(phone: String): String =
        "This Mac could not reach $phone, twice in a row. Wake and unlock it, keep it on the same Wi-Fi as this Mac " +
            "or connect it with a cable, and run the task again."

    /**
     * Returns the stop for [bundleId] when the player closed it on the phone, or iOS ended it,
     * before it ended by itself, as the engine's `klyph: iOS ended the app` line says.
     */
    fun endedByIos(bundleId: String): String =
        "$bundleId was closed on the phone or ended by iOS before it ended by itself, so its SHUTDOWN systems did not run; " +
            "let it end by itself with -Pklyph.frames or -Pklyph.seconds."

    /**
     * Returns the stop when the phone refused to launch [bundleId] for its signature, its
     * entitlements or a profile the user has not trusted. The phone says the same for an app
     * whose profile ended, but `runIosDevice` signed the app moments before, so trusting the
     * developer, which every first install of a free team's app needs, is the fix to try.
     */
    fun untrustedDeveloper(bundleId: String): String =
        "The phone refused to start $bundleId for its signature, entitlements or profile. The app was signed moments ago, " +
            "so the likely cause is that the phone does not trust the developer yet, as on the first install of an app " +
            "signed by a personal team. On the phone open Settings, General, VPN & Device Management, tap the Apple Development " +
            "entry, then Trust, and run the task again; the app is already installed."

    /**
     * Returns the fix when the provisioning profile of [app] ended at [ended], as [timeOf] gives
     * it: the phone no longer opens the app, and [task] signs it again with a new profile.
     */
    fun profileEnded(app: String, ended: String, task: String): String =
        "The provisioning profile of $app ended $ended, so the phone no longer opens the game. " +
            "Run $task again; it signs the app with a new profile."

    /** Returns the note when a provisioning profile ends at [ends], within [hours] hours; [task] makes a new one. */
    fun profileEndsSoon(ends: String, hours: Long, task: String): String =
        "ends $ends, in $hours ${if (hours == 1L) "hour" else "hours"}, and the phone stops opening the game then. " +
            "Run $task again after that; it makes a new profile."

    /**
     * Returns the last line of `checkIosSetup`: how many of its [total] requirements are not
     * met, [failed], and how many could not be checked, [unknown], or that all are met.
     */
    fun setupSummary(failed: Int, unknown: Int, total: Int): String {
        val notMet = if (failed == 1) "1 of $total requirements is not met" else "$failed of $total requirements are not met"
        return when {
            failed + unknown == 0 -> "All $total requirements are met; ./gradlew runIosDevice runs the game on the phone."
            unknown == 0 -> "$notMet. The lines marked FAIL above say what to do."
            failed == 0 -> "$unknown of $total requirements could not be checked. The lines marked UNKNOWN above say why."
            else -> "$notMet and $unknown could not be checked. The lines marked FAIL and UNKNOWN above say what to do."
        }
    }

    /** Returns the day of [instant] in [zone], as `2026-12-23`. */
    fun dayOf(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ISO_LOCAL_DATE.format(instant.atZone(zone))

    /** Returns the time of [instant] in [zone] to the minute, as `2026-12-23 21:28 ICT`. */
    fun timeOf(instant: Instant, zone: ZoneId): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z").format(instant.atZone(zone))
}
