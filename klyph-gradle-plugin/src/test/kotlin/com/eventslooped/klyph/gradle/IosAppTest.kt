package com.eventslooped.klyph.gradle

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IosAppTest {
    @Test
    fun bundleIdTakesLettersDigitsHyphensAndPeriodsInTwoParts() {
        for (good in listOf("com.example.mygame", "com.eventslooped.klyph.squish", "a.b", "com.my-studio.Game2")) {
            assertNull(IosApp.bundleIdProblem(good, "klyph { ios { bundleId } }"), good)
        }
        val malformed = listOf(
            "mygame", "com.example.my game", "com.example.my_game", "com..game", ".com.game", "com.game.", "com.exämple.game", "",
        )
        for (bad in malformed) {
            val problem = IosApp.bundleIdProblem(bad, "-Pklyph.ios.bundleId")
            assertEquals(
                "The bundle id \"$bad\" from -Pklyph.ios.bundleId may hold only letters, digits, hyphens and periods, " +
                    "in at least two parts separated by periods, such as com.example.mygame.",
                problem,
            )
        }
    }

    @Test
    fun marketingVersionIsTheLeadingNumbers() {
        assertEquals("1.6.0", IosApp.marketingVersion("1.6.0-alpha01"))
        assertEquals("1.5.0", IosApp.marketingVersion("1.5.0"))
        assertEquals("2", IosApp.marketingVersion("2"))
        assertEquals("1.2.3", IosApp.marketingVersion("1.2.3.4"))
        assertEquals("0.1", IosApp.marketingVersion("0.1-SNAPSHOT"))
        assertEquals("1.0", IosApp.marketingVersion("unspecified"))
        assertEquals("1.0", IosApp.marketingVersion(""))
        assertEquals("1.0", IosApp.marketingVersion("v1.2"))
    }

    @Test
    fun productNameKeepsWhatXcodeTakes() {
        assertEquals("squish", IosApp.productName("squish"))
        assertEquals("my-game", IosApp.productName("my game"))
        assertEquals("rooftop_roller-2", IosApp.productName("rooftop_roller.2"))
        assertEquals("App", IosApp.productName("..."))
    }

    private fun pngHeader(width: Int, height: Int, chunk: String = "IHDR"): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
            writeInt(13)
            writeBytes(chunk)
            writeInt(width)
            writeInt(height)
        }
        return bytes.toByteArray()
    }

    @Test
    fun pngSizeComesFromTheHeader() {
        assertEquals(1024 to 1024, IosApp.pngSize(pngHeader(1024, 1024)))
        assertEquals(512 to 300, IosApp.pngSize(pngHeader(512, 300)))
        assertEquals(70000 to 1, IosApp.pngSize(pngHeader(70000, 1)))
        assertNull(IosApp.pngSize(pngHeader(1024, 1024, chunk = "IDAT")))
        assertNull(IosApp.pngSize("GIF89a not a png at all".toByteArray()))
        assertNull(IosApp.pngSize(pngHeader(1024, 1024).copyOf(20)))
    }

    @Test
    fun iconMustBeA1024PixelPng() {
        assertNull(IosApp.iconProblem("icon.png", pngHeader(1024, 1024)))
        assertEquals(
            "The icon icon.png from klyph { ios { icon } } is 512 by 512 pixels. " +
                "Export it at 1024 by 1024; Xcode makes the smaller sizes from it.",
            IosApp.iconProblem("icon.png", pngHeader(512, 512)),
        )
        assertEquals(
            "The icon icon.jpg from klyph { ios { icon } } is not a PNG file. Export it as a PNG of 1024 by 1024 pixels.",
            IosApp.iconProblem("icon.jpg", byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())),
        )
    }

    @Test
    fun stopsNameTheSettingAndAnExample() {
        assertContains(IosStops.missingBundleId(), "klyph { ios { bundleId = \"com.example.mygame\" } }")
        // The property only replaces an id the block sets, so the stop does not offer it.
        assertFalse(IosStops.missingBundleId().contains("-Pklyph.ios.bundleId"))
        val team = IosSetup.missingTeamId("assembleIosDevice", IosSetup.teamIdHint(emptyList(), java.time.Instant.EPOCH))
        assertContains(team, "assembleIosDevice signs the app with your Apple team, and no team id is set.")
        assertContains(team, "klyph.ios.teamId=")
        assertContains(team, "~/.gradle/gradle.properties")
        assertContains(team, "Settings, Accounts")
        val wrong = IosApp.teamIdProblem("Jane Doe", "klyph { ios { teamId } }").orEmpty()
        assertContains(wrong, "./gradlew checkIosSetup lists the team ids of your certificates.")
        assertContains(IosStops.targetsLeaveIosOut("klyph.targets"), "add ios to it, as in -Pklyph.targets=host,ios.")
    }

    @Test
    fun targetPropertyTakesOneNameSoTheAdviceIsTheListProperty() {
        val message = IosStops.targetsLeaveIosOut("klyph.target")
        assertEquals(
            "-Pklyph.target leaves out iosArm64 or iosSimulatorArm64, which the iOS app tasks link. " +
                "Drop it, or pass -Pklyph.targets=host,ios instead.",
            message,
        )
        assertFalse(message.contains("add ios to it"))
    }

    @Test
    fun signingNamesTheTeamAndWhereItCameFrom() {
        assertEquals(
            "Signing with team ABCDE12345, from the Gradle property klyph.ios.teamId.",
            IosApp.signingWith("ABCDE12345", "the Gradle property klyph.ios.teamId"),
        )
    }

    @Test
    fun teamIdIsTenCapitalLettersAndDigits() {
        assertNull(IosApp.teamIdProblem("ABCDE12345", "klyph { ios { teamId } }"))
        for (bad in listOf("abcde12345", "ABCDE1234", "ABCDE123456", "My Team", "ABCDE 1234")) {
            val message = assertNotNull(IosApp.teamIdProblem(bad, "the Gradle property klyph.ios.teamId"), bad)
            assertContains(message, "from the Gradle property klyph.ios.teamId is not ten")
            assertContains(message, "a team's name is not its id")
        }
    }

    private val executables = IosExecutables("/w/a.kexe", "/w/b.kexe", "/w/c.kexe", "/w/d.kexe")

    private fun spec(displayName: String = "Game", teamId: String? = null, root: String = "/w") = XcodeProjectSpec(
        name = "game",
        bundleId = "com.example.game",
        displayName = displayName,
        marketingVersion = "1.0",
        orientation = IosOrientation.LANDSCAPE,
        teamId = teamId,
        hasIcon = false,
        xcframework = "/x/SDL3.xcframework",
        executables = executables,
        linkTasks = IosExecutables(":a", ":b", ":c", ":d"),
        gradleRoot = root,
    )

    @Test
    fun aDollarInABuildSettingStops() {
        assertNull(IosApp.projectProblem(spec()))
        assertEquals(
            "The display name from klyph { ios { displayName } } \"Pay $5\" holds a $, " +
                "which Xcode reads as the start of a build setting and replaces. Leave the $ out of displayName.",
            IosApp.projectProblem(spec(displayName = "Pay $5")),
        )
        assertContains(assertNotNull(IosApp.projectProblem(spec(root = "/home/\$me"))), "The path \"/home/\$me\" holds a $")
        assertContains(assertNotNull(IosApp.projectProblem(spec(teamId = "Me"))), "a team's name is not its id")
    }

    @Test
    fun missingIconNamesTheSettingAndThePath() {
        assertEquals(
            "The icon /g/icon.png from klyph { ios { icon } } does not exist. " +
                "Put a PNG of 1024 by 1024 pixels there, or point icon at the file.",
            IosStops.missingIcon("/g/icon.png"),
        )
    }
}
