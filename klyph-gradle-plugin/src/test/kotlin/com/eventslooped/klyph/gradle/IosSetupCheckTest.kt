package com.eventslooped.klyph.gradle

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Runs the whole check against tools that answer with recordings, as this Mac and the phone
 * answered, and checks the order, the states and what the phone tasks take from it.
 */
class IosSetupCheckTest {
    private val directory: File = createTempDirectory("klyph-setup").toFile()

    @AfterTest
    fun cleanUp() {
        directory.deleteRecursively()
    }

    private fun fixture(name: String): String = File("src/test/resources/ios/$name").readText()

    private val now: Instant = Instant.parse("2026-12-16T12:00:00Z")
    private val team = IosSetting("ABCDE12345", "the Gradle property klyph.ios.teamId")

    /**
     * The answers of a Mac with Xcode 27.1, no certificate, and the phone locked. A `devicectl`
     * command is keyed with `-` for its JSON file, and the answer's output is written there.
     */
    private val answers: MutableMap<String, ToolResult> = mutableMapOf(
        "xcode-select -p" to ToolResult(0, fixture("setup/xcode-select-xcode.txt")),
        "xcodebuild -version" to ToolResult(0, fixture("setup/xcodebuild-version.txt")),
        "xcrun --sdk iphoneos --show-sdk-version" to ToolResult(0, fixture("setup/xcrun-sdk.txt")),
        "security find-certificate -a -c Apple Development -p" to ToolResult(0, ""),
        "security find-identity -v -p codesigning" to ToolResult(0, "     0 valid identities found\n"),
        "xcrun devicectl list devices --json-output -" to ToolResult(0, fixture("devices-phone-and-watch.json")),
        "xcrun devicectl device info lockState --device 11110001-0000-4000-8000-000000000001 --timeout 10 --json-output -" to
            ToolResult(0, fixture("devicectl/lockstate-locked.json")),
    )
    private val asked = mutableListOf<String>()
    private val timeouts = mutableMapOf<String, Long>()
    private val tools = IosTools { command, timeoutSeconds ->
        val json = command.indexOf("--json-output").takeIf { it >= 0 }?.let { File(command[it + 1]) }
        val key = command.mapIndexed { i, part -> if (json != null && i == command.indexOf("--json-output") + 1) "-" else part }
            .joinToString(" ")
        asked += key
        timeouts[key] = timeoutSeconds
        val answer = answers[key] ?: if (command.take(3) == listOf("security", "cms", "-D")) {
            ToolResult(0, fixture("setup/profile.plist"))
        } else {
            ToolResult(null, "", "${command.first()} is not in the test")
        }
        if (json != null && answer.succeeded()) {
            json.writeText(answer.output)
            ToolResult(0, "")
        } else {
            answer
        }
    }

    private fun check(): IosSetupCheck =
        IosSetupCheck(tools, now, ZoneOffset.UTC, directory, retryDelayMillis = 10) { it == "/Applications/Xcode.app/Contents/Developer" }

    /** Returns the two apps of a project, with a built folder holding a profile for each of [built]. */
    private fun apps(vararg built: String): List<BuiltApp> = listOf("Release" to "runIosDevice", "Debug" to "runIosDeviceDebug").map {
        val app = File(directory, "${it.first}-iphoneos/hello.app")
        if (it.first in built) {
            app.mkdirs()
            File(app, "embedded.mobileprovision").writeText("signed")
        }
        BuiltApp("hello.app (${it.first})", it.second, app)
    }

    @Test
    fun everyRequirementGetsOneLineInTheOrderToSetItUp() {
        val lines = check().lines(team = null, wanted = null, developerDirectory = null, apps = apps(), macOS = "27.2")
        assertEquals(
            listOf(
                "Mac", "Xcode selected", "Xcode version", "iPhone SDK", "Signing certificate", "Team id", "iPhone", "Developer Mode",
                "Phone lock", "Provisioning profile",
            ),
            lines.map { it.requirement },
        )
        assertEquals(
            listOf("ok", "ok", "ok", "ok", "FAIL", "FAIL", "ok", "ok", "note", "ok"),
            lines.map { it.state.label },
        )
        assertEquals("macOS 27.2 on Apple silicon.", lines[0].text)
        assertContains(lines[5].text, "klyph.ios.teamId=<your team id>")
        assertEquals(IosSetup.REPORTS_LOCKED, lines[8].text)
        // The device list may take long after an Xcode update; the other tools get the usual limit.
        assertEquals(IosTools.DEVICES_TIMEOUT_SECONDS, timeouts.getValue("xcrun devicectl list devices --json-output -"))
        assertEquals(IosTools.TIMEOUT_SECONDS, timeouts.getValue("xcodebuild -version"))
        // The JSON files are gone after the check.
        assertEquals(emptyList(), directory.listFiles().orEmpty().filter { it.isFile }.map { it.name })
    }

    private val lockKey = "xcrun devicectl device info lockState --device 11110001-0000-4000-8000-000000000001 --timeout 10 --json-output -"
    private val unreachable =
        ToolResult(1, fixture("devicectl/lockstate-unreachable.json"), "ERROR: A connection to this device could not be established.")

    @Test
    fun aPhoneThatCouldNotBeReachedIsAskedOnceMore() {
        var calls = 0
        val flaky = IosTools { command, timeout ->
            if (command.joinToString(" ").startsWith(lockKey.removeSuffix(" -"))) {
                calls++
                if (calls == 1) return@IosTools unreachable
            }
            tools.run(command, timeout)
        }
        val check = IosSetupCheck(flaky, now, ZoneOffset.UTC, directory, retryDelayMillis = 10) { true }
        val lines = check.lines(null, null, null, apps(), "27.2")
        assertEquals(2, calls)
        assertEquals(IosSetup.REPORTS_LOCKED, lines.first { it.requirement == "Phone lock" }.text)
    }

    @Test
    fun aPhoneThatCouldNotBeReachedTwiceIsUnknown() {
        answers[lockKey] = unreachable
        val line = check().lines(null, null, null, apps(), "27.2").first { it.requirement == "Phone lock" }
        assertEquals(CheckState.UNKNOWN, line.state)
        assertEquals(IosSetup.phoneUnreachable("Test iPhone (iPhone 17 Pro, iOS 27.2.1, localNetwork)"), line.text)
        assertEquals(2, asked.count { it == lockKey })
    }

    @Test
    fun anAppFolderWithoutAProfileCountsAsNotBuilt() {
        val apps = apps()
        apps.first().directory.mkdirs()
        val lines = check().lines(null, null, null, apps, "27.2")
        val profiles = lines.filter { it.requirement.startsWith("Provisioning") }
        assertEquals(listOf(IosSigningChecks.profileNotBuilt().text), profiles.map { it.text })
        assertTrue(asked.none { it.startsWith("security cms") }, "$asked")
    }

    @Test
    fun eachBuiltAppGetsItsProfileLine() {
        val lines = check().lines(team, null, null, apps("Release", "Debug"), "27.2")
        val profiles = lines.filter { it.requirement.startsWith("Provisioning profile") }
        assertEquals(
            listOf("Provisioning profile of hello.app (Release)", "Provisioning profile of hello.app (Debug)"),
            profiles.map { it.requirement },
        )
        assertTrue(asked.contains("security cms -D -i ${File(directory, "Release-iphoneos/hello.app/embedded.mobileprovision")}"), "$asked")
    }

    @Test
    fun withoutXcodeTheLinesStillComeAndSayWhy() {
        answers["xcode-select -p"] = ToolResult(0, fixture("setup/xcode-select-command-line-tools.txt"))
        answers["xcodebuild -version"] = ToolResult(1, "", fixture("setup/xcodebuild-version-command-line-tools.err"))
        answers["xcrun --sdk iphoneos --show-sdk-version"] = ToolResult(1, "", "xcrun: error: unable to lookup item 'SDKVersion'")
        answers.remove("xcrun devicectl list devices --json-output -")
        val lines = check().lines(null, null, null, apps(), "27.2").associateBy { it.requirement }
        assertEquals(CheckState.FAILED, lines.getValue("Xcode selected").state)
        assertEquals(CheckState.UNKNOWN, lines.getValue("Xcode version").state)
        assertEquals(CheckState.FAILED, lines.getValue("iPhone SDK").state)
        assertEquals(CheckState.UNKNOWN, lines.getValue("iPhone").state)
        assertEquals(CheckState.UNKNOWN, lines.getValue("Developer Mode").state)
        assertEquals(CheckState.NOTE, lines.getValue("Phone lock").state)
    }

    @Test
    fun thePhoneBuildStopsOnlyForWhatItCannotFixItself() {
        val fine = check().phoneBuild(team)
        assertEquals(emptyList(), fine.stops)
        // xcodebuild -allowProvisioningUpdates makes a missing certificate, so it is a warning.
        assertEquals(listOf(IosSetup.noCertificateOfTeam("ABCDE12345")), fine.warnings)
        answers["xcodebuild -version"] = ToolResult(0, "Xcode 16.4\nBuild version 16F6\n")
        assertEquals(listOf(IosSetup.xcodeTooOld("16.4")), check().phoneBuild(team).stops)
        // It reads no phone: selectIosDevice does that, and the launch finds a locked phone.
        assertTrue(asked.none { it.contains("devicectl") }, "$asked")
    }

    /** Returns a throwaway self-signed PEM certificate with an Apple Development subject for team [team], made by `keytool`. */
    private fun certificateOf(team: String): String {
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val store = File(directory, "store-$team.p12").path
        val common = listOf("-alias", "a", "-keystore", store, "-storepass", "changeit", "-storetype", "PKCS12")
        val subject = "CN=Apple Development: Test Person (TESTPERS01), OU=$team, O=Test Person, C=US"
        fun run(command: List<String>): String {
            val process = ProcessBuilder(command).redirectErrorStream(true).start()
            val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals(0, process.waitFor(), output)
            return output
        }
        run(listOf(keytool, "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1", "-dname", subject, "-validity", "365") + common)
        return run(listOf(keytool, "-exportcert", "-rfc") + common)
    }

    @Test
    fun thePhoneBuildWarnsOfAMistypedTeamIdWithTheSameSentence() {
        val pem = certificateOf("ZYXWV98765")
        val certificates = IosSigning.certificates(pem)
        val sha1 = certificates.single().sha1
        answers["security find-certificate -a -c Apple Development -p"] = ToolResult(0, pem)
        val identities = "  1) $sha1 \"Apple Development\"\n     1 valid identities found\n"
        answers["security find-identity -v -p codesigning"] = ToolResult(0, identities)
        val build = check().phoneBuild(team)
        val line = check().lines(team, null, null, apps(), "27.2").first { it.requirement == "Signing certificate" }
        assertEquals(CheckState.FAILED, line.state)
        assertEquals(listOf(line.text), build.warnings)
        assertContains(line.text, "    klyph.ios.teamId=ZYXWV98765")
        assertEquals(emptyList(), build.stops)
    }

    @Test
    fun theTeamIdHintReadsOnlyTheKeychain() {
        assertContains(check().teamIdHint(), IosSetup.noCertificate(emptyList(), now))
        assertEquals(listOf("security find-certificate -a -c Apple Development -p", "security find-identity -v -p codesigning"), asked)
    }

    @Test
    fun theSummarySaysHowManyAreNotMet() {
        assertEquals("All 10 requirements are met; ./gradlew runIosDevice runs the game on the phone.", IosSetup.setupSummary(0, 0, 10))
        assertEquals("1 of 10 requirements is not met. The lines marked FAIL above say what to do.", IosSetup.setupSummary(1, 0, 10))
        assertEquals(
            "3 of 10 requirements are not met and 2 could not be checked. The lines marked FAIL and UNKNOWN above say what to do.",
            IosSetup.setupSummary(3, 2, 10),
        )
        assertEquals("2 of 10 requirements could not be checked. The lines marked UNKNOWN above say why.", IosSetup.setupSummary(0, 2, 10))
    }
}
