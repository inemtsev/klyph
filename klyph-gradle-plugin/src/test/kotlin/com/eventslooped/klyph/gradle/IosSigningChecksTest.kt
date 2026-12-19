package com.eventslooped.klyph.gradle

import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks the certificate, team id and profile lines on certificates made up in memory and the scrubbed profile. */
class IosSigningChecksTest {
    private val now: Instant = Instant.parse("2026-12-16T12:00:00Z")
    private val read = ToolResult(0, "")

    private fun certificate(team: String?, teamName: String? = "Test Person", endsInDays: Long = 300, canSign: Boolean = true) =
        SigningCertificate(team, teamName, now.plus(Duration.ofDays(endsInDays)), "00".repeat(20), canSign)

    @Test
    fun aValidCertificateOfTheTeamMeetsIt() {
        val line = IosSigningChecks.certificate(listOf(certificate("ABCDE12345")), read, fromFile("ABCDE12345"), now)
        assertEquals(CheckState.OK, line.state)
        assertEquals("team ABCDE12345 (Test Person), valid until 2027-10-12.", line.text)
    }

    @Test
    fun severalCertificatesOfOneTeamGiveOneLineWithTheLatestEnd() {
        val certificates = listOf(certificate("ABCDE12345", endsInDays = 30), certificate("ABCDE12345"), certificate("ZYXWV98765", "Work"))
        val line = IosSigningChecks.certificate(certificates, read, null, now)
        assertEquals("team ABCDE12345 (Test Person), valid until 2027-10-12; team ZYXWV98765 (Work), valid until 2027-10-12.", line.text)
        val hint = IosSetup.teamIdHint(certificates.take(2), now)
        assertContains(hint, "Add this line to ~/.gradle/gradle.properties for the team of your certificate, team ABCDE12345")
    }

    @Test
    fun withoutATeamIdNoCertificateFailsAndSaysWhy() {
        val line = IosSigningChecks.certificate(emptyList(), read, null, now)
        assertEquals(CheckState.FAILED, line.state)
        assertTrue(line.text.startsWith("The keychain holds no Apple Development certificate."), line.text)
        assertContains(line.text, "Xcode, Settings, Accounts")
        assertContains(line.text, "Manage Certificates")
        val ended = IosSigningChecks.certificate(listOf(certificate("ABCDE12345", endsInDays = -3)), read, null, now)
        assertContains(ended.text, "Every Apple Development certificate in the keychain has ended, the last on 2026-12-13.")
        val keyless = IosSigningChecks.certificate(listOf(certificate("ABCDE12345", canSign = false)), read, null, now)
        assertEquals(CheckState.FAILED, keyless.state)
        assertContains(keyless.text, "its private key is not in this keychain, or it was revoked.")
        val teamless = IosSigningChecks.certificate(listOf(certificate(null, null)), read, null, now)
        assertContains(teamless.text, "name no team, so they give no team id.")
    }

    @Test
    fun withATeamIdAndNoCertificateAtAllItIsANoteTheBuildActsOn() {
        // The newcomer who typed the id from the developer site and has not built yet.
        val line = IosSigningChecks.certificate(emptyList(), read, fromFile("ABCDE12345"), now)
        assertEquals(CheckState.OK, line.state)
        assertEquals(IosSetup.noCertificateOfTeam("ABCDE12345"), line.text)
        assertContains(line.text, "assembleIosDevice makes one when Xcode is signed in to that team's Apple ID")
        val keyless = IosSigningChecks.certificate(listOf(certificate("ZYXWV98765", canSign = false)), read, fromFile("ABCDE12345"), now)
        assertEquals(CheckState.OK, keyless.state)
        // A malformed team id is the team id line's failure; the certificate line looks at every certificate.
        val malformed = IosSigningChecks.certificate(listOf(certificate("ZYXWV98765")), read, fromFile("Test Person"), now)
        assertEquals(CheckState.OK, malformed.state)
    }

    @Test
    fun aTeamIdNoCertificateHasFailsAsALikelyTypo() {
        val line = IosSigningChecks.certificate(listOf(certificate("ZYXWV98765")), read, fromFile("ABCDE12345"), now)
        assertEquals(CheckState.FAILED, line.state)
        assertEquals(
            "The team id is ABCDE12345, from klyph { ios { teamId } }, and the keychain holds no certificate of that team, " +
                "only of team ZYXWV98765 (Test Person), " +
                "valid until 2027-10-12. If the id is mistyped, use that team:\n" +
                "    klyph.ios.teamId=ZYXWV98765\n" +
                "If ABCDE12345 is right, it is a second team: in Xcode, Settings, Accounts, select that team, " +
                "press Manage Certificates and add an Apple Development certificate.",
            line.text,
        )
    }

    @Test
    fun aTeamIdNoCertificateHasNamesEveryTeamTheKeychainHas() {
        val certificates = listOf(certificate("ZYXWV98765"), certificate("QRSTU54321", "Work"), certificate("QRSTU54321", "Work", 30))
        val line = IosSigningChecks.certificate(certificates, read, fromFile("ABCDE12345"), now)
        assertEquals(CheckState.FAILED, line.state)
        assertContains(line.text, "only of these teams. If the id is mistyped, use one of them:\n")
        assertContains(line.text, "\n    klyph.ios.teamId=ZYXWV98765   for team ZYXWV98765 (Test Person), valid until 2027-10-12\n")
        assertContains(line.text, "\n    klyph.ios.teamId=QRSTU54321   for team QRSTU54321 (Work), valid until 2027-10-12\n")
        assertEquals(1, Regex("QRSTU54321   for").findAll(line.text).count(), "One line per team.")
        assertTrue(line.text.endsWith("add an Apple Development certificate."), line.text)
    }

    @Test
    fun anUnreadableKeychainIsNotAPass() {
        val line = IosSigningChecks.certificate(null, ToolResult(null, "", "security could not be started: gone"), null, now)
        assertEquals(CheckState.UNKNOWN, line.state)
        assertContains(line.text, "security could not be started: gone")
    }

    @Test
    fun noTeamIdNamesTheLineToAddForEachCertificate() {
        val one = IosSigningChecks.teamId(null, listOf(certificate("ABCDE12345")), now)
        assertEquals(CheckState.FAILED, one.state)
        assertTrue(one.text.startsWith("not set. Add this line to ~/.gradle/gradle.properties for the team of your certificate"), one.text)
        assertTrue(one.text.endsWith("\n    klyph.ios.teamId=ABCDE12345"), one.text)

        val two = IosSigningChecks.teamId(null, listOf(certificate("ABCDE12345"), certificate("ZYXWV98765", "Work")), now).text
        assertContains(two, "Add one of these lines to ~/.gradle/gradle.properties, for the team that should sign the app:")
        assertContains(two, "\n    klyph.ios.teamId=ABCDE12345   for team ABCDE12345 (Test Person), valid until 2027-10-12")
        assertContains(two, "\n    klyph.ios.teamId=ZYXWV98765   for team ZYXWV98765 (Work), valid until 2027-10-12")

        val none = IosSigningChecks.teamId(null, emptyList(), now).text
        assertContains(none, IosSetup.noCertificate(emptyList(), now))
        assertContains(none, "klyph.ios.teamId=<your team id>")
        assertContains(IosSigningChecks.teamId(null, null, now).text, "the OU of your Apple Development certificate in Keychain Access")
    }

    @Test
    fun aSetTeamIdIsCheckedForItsShapeAndNamesWhereItCameFrom() {
        val set = IosSigningChecks.teamId(IosSetting("ABCDE12345", "the Gradle property klyph.ios.teamId"), emptyList(), now)
        assertEquals(CheckState.OK, set.state)
        // A line in ~/.gradle/gradle.properties wins over every build file, so the line says which one signs.
        assertEquals("ABCDE12345, from the Gradle property klyph.ios.teamId.", set.text)
        val name = IosSigningChecks.teamId(fromFile("Test Person"), emptyList(), now)
        assertEquals(CheckState.FAILED, name.state)
        assertContains(name.text, "The team id \"Test Person\" from klyph { ios { teamId } } is not ten")
        assertContains(name.text, "a team's name is not its id")
    }

    private fun fromFile(teamId: String) = IosSetting(teamId, "klyph { ios { teamId } }")

    @Test
    fun theProfileEndIsNamedWithTheTaskThatMakesANewOne() {
        val plist = ToolResult(0, File("src/test/resources/ios/setup/profile.plist").readText())
        // The scrubbed profile ends 2026-12-16 14:28:19 UTC.
        val app = "squish.app (Release)"
        val valid = IosSigningChecks.profile(app, "runIosDevice", plist, Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC)
        assertEquals(CheckState.OK, valid.state)
        assertEquals("Provisioning profile of squish.app (Release)", valid.requirement)
        assertEquals("valid until 2026-12-16 14:28 Z, 6 days from now.", valid.text)

        val soon = IosSigningChecks.profile(app, "runIosDevice", plist, now, ZoneOffset.UTC)
        assertEquals(CheckState.OK, soon.state)
        assertEquals(IosSetup.profileEndsSoon("2026-12-16 14:28 Z", 2, "runIosDevice"), soon.text)
        assertContains(soon.text, "in 2 hours")
        assertContains(soon.text, "Run runIosDevice again")
        val hour = IosSigningChecks.profile(app, "runIosDevice", plist, Instant.parse("2026-12-16T13:00:00Z"), ZoneOffset.UTC)
        assertContains(hour.text, "in 1 hour,")

        val later = Instant.parse("2026-12-16T15:00:00Z")
        val ended = IosSigningChecks.profile("squish.app (Debug)", "runIosDeviceDebug", plist, later, ZoneOffset.UTC)
        assertEquals(CheckState.FAILED, ended.state)
        assertEquals(
            "The provisioning profile of squish.app (Debug) ended 2026-12-16 14:28 Z, so the phone no longer opens the game. " +
                "Run runIosDeviceDebug again; it signs the app with a new profile.",
            ended.text,
        )
        val failed = ToolResult(1, "", "security: unable to open file")
        val unreadable = IosSigningChecks.profile("a.app", "runIosDevice", failed, now, ZoneOffset.UTC)
        assertEquals(CheckState.UNKNOWN, unreadable.state)
        assertEquals(CheckState.OK, IosSigningChecks.profileNotBuilt().state)
    }
}
