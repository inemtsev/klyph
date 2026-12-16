package com.eventslooped.klyph.gradle

import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Reads certificates made here with the JDK's `keytool`, self-signed, throwaway and with the
 * subject an Apple Development certificate has, and the scrubbed profile in `ios/setup/`. No
 * real certificate is in the repository.
 */
class IosSigningTest {
    private val directory: File = createTempDirectory("klyph-signing").toFile()

    @AfterTest
    fun cleanUp() {
        directory.deleteRecursively()
    }

    private val now: Instant = Instant.now()

    /** Returns a PEM certificate for [subject] that started [startedDaysAgo] days ago and lasts [days] days. */
    private fun certificate(subject: String, startedDaysAgo: Int, days: Int): String {
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val store = File.createTempFile("store", ".p12", directory).also { it.delete() }.path
        val common = listOf("-alias", "a", "-keystore", store, "-storepass", "changeit", "-storetype", "PKCS12")
        run(listOf(keytool, "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", subject) + common +
            listOf("-startdate", "-${startedDaysAgo}d", "-validity", "$days"))
        return run(listOf(keytool, "-exportcert", "-rfc") + common)
    }

    private fun run(command: List<String>): String {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(0, process.waitFor(), output)
        return output
    }

    /** Returns the SHA-1 of the one certificate in [pem], in capital hex, as `security find-identity` prints it. */
    private fun sha1Of(pem: String): String {
        val certificate = CertificateFactory.getInstance("X.509").generateCertificate(pem.byteInputStream())
        return MessageDigest.getInstance("SHA-1").digest(certificate.encoded).joinToString("") { "%02X".format(it) }
    }

    /** Returns the scrubbed `security find-identity -v -p codesigning` output of this Mac, listing [pem]'s certificate. */
    private fun identities(pem: String): String =
        File("src/test/resources/ios/setup/find-identity.txt").readText().replace("{SHA1}", sha1Of(pem))

    @Test
    fun certificatesGiveTheirTeamAndEndButNotTheirName() {
        val pem = certificate("CN=Apple Development: Test Person (TESTPERS01), OU=ABCDE12345, O=Test Person, C=US", 1, 365) +
            certificate("CN=Apple Development: other@example.com (OTHERPER02), OU=ZYXWV98765, O=Other\\, Inc., C=US", 400, 30)
        val certificates = IosSigning.certificates(pem)
        assertEquals(2, certificates.size)
        val (valid, ended) = certificates
        assertEquals("ABCDE12345", valid.teamId)
        assertFalse("TESTPERS01" in valid.toString())
        assertEquals("Test Person", valid.teamName)
        assertTrue(valid.isValidAt(now))
        assertTrue(Duration.between(now, valid.notAfter).toDays() in 362L..364L, "${valid.notAfter}")
        assertEquals("ZYXWV98765", ended.teamId)
        // A comma in a name is escaped in the subject and comes back whole.
        assertEquals("Other, Inc.", ended.teamName)
        assertFalse(ended.isValidAt(now))
    }

    @Test
    fun onlyACertificateTheIdentityListNamesCanSign() {
        val own = certificate("CN=Apple Development: Test Person (TESTPERS01), OU=ABCDE12345, O=Test Person, C=US", 1, 365)
        val keyless = certificate("CN=Apple Development: Test Person (TESTPERS01), OU=ZYXWV98765, O=Other Team, C=US", 1, 365)
        val certificates = IosSigning.withIdentities(IosSigning.certificates(own + keyless), identities(own))
        assertEquals(listOf(true, false), certificates.map { it.isValidAt(now) })
        assertEquals(sha1Of(own), certificates[0].sha1)
        // No identity at all: security prints only the count.
        val none = IosSigning.withIdentities(IosSigning.certificates(own), "     0 valid identities found\n")
        assertFalse(none.single().isValidAt(now))
        assertEquals(listOf("security", "find-identity", "-v", "-p", "codesigning"), IosSigning.IDENTITIES_COMMAND)
    }

    @Test
    fun anEmptyKeychainAndBrokenBlocksGiveNoCertificates() {
        // security prints nothing and exits with 0 when no certificate matches.
        assertEquals(emptyList(), IosSigning.certificates(""))
        assertEquals(emptyList(), IosSigning.certificates("-----BEGIN CERTIFICATE-----\nnot base64 at all!\n-----END CERTIFICATE-----\n"))
    }

    @Test
    fun theProfileGivesItsEndAndTeam() {
        val profile = IosSigning.profileOrNull(File("src/test/resources/ios/setup/profile.plist").readText())
        assertEquals("iOS Team Provisioning Profile: com.eventslooped.klyph.squish", profile?.name)
        assertEquals("ABCDE12345", profile?.teamId)
        assertEquals(Instant.parse("2026-12-16T14:28:19Z"), profile?.expiration)
        assertNull(IosSigning.profileOrNull("<plist><dict></dict></plist>"))
        val file = File("/a/embedded.mobileprovision")
        assertEquals(listOf("security", "cms", "-D", "-i", "/a/embedded.mobileprovision"), IosSigning.profileCommand(file))
    }

    @Test
    fun theHintNamesTheTeamAndNotTheCertificate() {
        val pem = certificate("CN=Apple Development: Test Person (TESTPERS01), OU=ABCDE12345, O=Test Person, C=US", 1, 365)
        val certificates = IosSigning.withIdentities(IosSigning.certificates(pem), identities(pem))
        val hint = IosSetup.teamIdHint(certificates, now)
        assertContains(hint, "Add this line to ~/.gradle/gradle.properties for the team of your certificate, ")
        assertContains(hint, "team ABCDE12345 (Test Person), valid until ")
        assertFalse("TESTPERS01" in hint, hint)
        assertTrue(hint.endsWith("\n    klyph.ios.teamId=ABCDE12345"), hint)
        assertEquals("2026-12-16", IosSetup.dayOf(Instant.parse("2026-12-16T14:28:19Z"), ZoneOffset.UTC))
    }
}
