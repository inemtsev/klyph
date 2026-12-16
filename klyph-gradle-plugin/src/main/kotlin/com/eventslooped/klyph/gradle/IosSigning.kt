package com.eventslooped.klyph.gradle

import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Base64
import javax.naming.InvalidNameException
import javax.naming.ldap.LdapName
import javax.security.auth.x500.X500Principal

/**
 * An Apple Development certificate in the keychain: the id of the team it signs for, [teamId],
 * from the subject's `OU`, the team's [teamName] from its `O`, the end of its validity,
 * [notAfter], its SHA-1 fingerprint, [sha1], in capital hex as `security find-identity` prints
 * it, and whether that list holds it, [canSign]: a certificate without its private key in this
 * keychain, or revoked, cannot sign. Its common name is not kept: it holds the developer's Apple
 * ID or name, which no message prints.
 */
internal class SigningCertificate(
    val teamId: String?,
    val teamName: String?,
    val notAfter: Instant,
    val sha1: String,
    val canSign: Boolean = true,
) {
    /** Returns whether the certificate can still sign at [now]. */
    fun isValidAt(now: Instant): Boolean = canSign && now.isBefore(notAfter)

    override fun toString(): String = "SigningCertificate(team $teamId, until $notAfter, canSign=$canSign)"
}

/**
 * The provisioning profile Xcode put into a signed app as `embedded.mobileprovision`: its
 * [name], the [teamId] it belongs to and when the phone stops opening the app, [expiration].
 */
internal class ProvisioningProfile(val name: String, val teamId: String?, val expiration: Instant) {
    override fun toString(): String = "ProvisioningProfile($name, team $teamId, until $expiration)"
}

/**
 * Reads the signing state of this Mac from the output of `security`, which prints public data
 * without asking for a password: the keychain's Apple Development certificates, read with the
 * JDK's X.509 classes, and an app's provisioning profile, decoded from its CMS envelope.
 */
internal object IosSigning {
    /** The command that prints every Apple Development certificate in the keychain as PEM; nothing when there is none. */
    val CERTIFICATES_COMMAND: List<String> = listOf("security", "find-certificate", "-a", "-c", "Apple Development", "-p")

    /** The command that lists the code-signing identities, a certificate with its private key, that are valid now. */
    val IDENTITIES_COMMAND: List<String> = listOf("security", "find-identity", "-v", "-p", "codesigning")

    /**
     * Returns [certificates] with [SigningCertificate.canSign] set from [identities], the output
     * of [IDENTITIES_COMMAND]: a certificate can sign when the list names its SHA-1.
     */
    fun withIdentities(certificates: List<SigningCertificate>, identities: String): List<SigningCertificate> {
        val listed = Regex("^\\s*\\d+\\) ([0-9A-Fa-f]{40}) ", RegexOption.MULTILINE).findAll(identities)
            .map { it.groupValues[1].uppercase() }.toSet()
        return certificates.map { SigningCertificate(it.teamId, it.teamName, it.notAfter, it.sha1, canSign = it.sha1 in listed) }
    }

    /** Returns the command that prints the profile [file], an `embedded.mobileprovision`, as a property list. */
    fun profileCommand(file: File): List<String> = listOf("security", "cms", "-D", "-i", file.path)

    private val pemBlock = Regex("-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", RegexOption.DOT_MATCHES_ALL)

    /**
     * Returns the certificates in [pem], the output of [CERTIFICATES_COMMAND], in its order, each
     * counted as able to sign until [withIdentities] says otherwise. A block that is not an X.509
     * certificate is left out.
     */
    fun certificates(pem: String): List<SigningCertificate> {
        val factory = CertificateFactory.getInstance("X.509")
        return pemBlock.findAll(pem).mapNotNull { block ->
            try {
                val der = Base64.getMimeDecoder().decode(block.groupValues[1])
                certificateOf(factory.generateCertificate(der.inputStream()) as X509Certificate)
            } catch (_: CertificateException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }.toList()
    }

    private fun certificateOf(certificate: X509Certificate): SigningCertificate {
        val subject = certificate.subjectX500Principal.getName(X500Principal.RFC2253)
        val parts = try {
            LdapName(subject).rdns.associate { it.type.uppercase() to it.value.toString() }
        } catch (_: InvalidNameException) {
            emptyMap()
        }
        val sha1 = MessageDigest.getInstance("SHA-1").digest(certificate.encoded).joinToString("") { "%02X".format(it) }
        return SigningCertificate(teamId = parts["OU"], teamName = parts["O"], notAfter = certificate.notAfter.toInstant(), sha1 = sha1)
    }

    /**
     * Returns the profile in [plist], the output of [profileCommand], or `null` when it holds
     * no `ExpirationDate`.
     */
    fun profileOrNull(plist: String): ProvisioningProfile? {
        val expiration = Regex("<key>ExpirationDate</key>\\s*<date>([^<]+)</date>").find(plist)?.groupValues?.get(1)
            ?.let { parseInstantOrNull(it) }
            ?: return null
        val name = Regex("<key>Name</key>\\s*<string>([^<]*)</string>").find(plist)?.groupValues?.get(1) ?: "unnamed"
        val team = Regex("<key>TeamIdentifier</key>\\s*<array>\\s*<string>([^<]*)</string>").find(plist)?.groupValues?.get(1)
        return ProvisioningProfile(name, team, expiration)
    }

    private fun parseInstantOrNull(text: String): Instant? = try {
        Instant.parse(text.trim())
    } catch (_: DateTimeParseException) {
        null
    }
}
