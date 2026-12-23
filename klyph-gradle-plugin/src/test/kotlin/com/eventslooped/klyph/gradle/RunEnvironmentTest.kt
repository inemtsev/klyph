package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RunEnvironmentTest {
    private val root = File("/work/game")

    @Test
    fun gradlePropertyWinsOverShell() {
        val environment = RunEnvironment.of(
            property = mapOf("klyph.frames" to "120")::get,
            environment = mapOf("KLYPH_FRAMES" to "60", "KLYPH_SECONDS" to "5")::get,
            rootDirectory = root,
        )
        assertEquals(mapOf("KLYPH_FRAMES" to "120", "KLYPH_SECONDS" to "5"), environment)
    }

    @Test
    fun everyEngineVariablePassesThrough() {
        val names = listOf(
            "SPRITES", "CHILDREN", "TEXTURES", "INTERPOLATE", "FRAMES", "SECONDS", "OFFSCREEN",
            "VSYNC", "VALIDATION", "AUTOPILOT", "MUSIC", "CELL", "OVERLAY", "SCREENSHOT", "FULLSCREEN", "FRAME_DELTA",
            "ATLAS", "MOVING", "TOUCH", "HAPTICS", "DESIGN", "WINDOW", "PAD",
        )
        assertEquals(names, RunEnvironment.variables)
        val environment = RunEnvironment.of(property = { "1" }, environment = { null }, rootDirectory = root)
        assertEquals(names.map { "KLYPH_$it" }.toSet(), environment.keys)
    }

    @Test
    fun aMultiWordVariableTakesTheCamelCaseProperty() {
        val fromProperty = RunEnvironment.of(mapOf("klyph.frameDelta" to "0.016")::get, { null }, root)
        assertEquals(mapOf("KLYPH_FRAME_DELTA" to "0.016"), fromProperty)
        val fromShell = RunEnvironment.of({ null }, mapOf("KLYPH_FRAME_DELTA" to "0.02")::get, root)
        assertEquals(mapOf("KLYPH_FRAME_DELTA" to "0.02"), fromShell)
        val wins = RunEnvironment.of(mapOf("klyph.frameDelta" to "0.016")::get, mapOf("KLYPH_FRAME_DELTA" to "0.02")::get, root)
        assertEquals(mapOf("KLYPH_FRAME_DELTA" to "0.016"), wins)
        val lowercase = RunEnvironment.of(mapOf("klyph.framedelta" to "0.016", "klyph.frame_delta" to "0.016")::get, { null }, root)
        assertEquals(emptyMap(), lowercase)
    }

    @Test
    fun unrelatedVariablesStayOut() {
        val environment = RunEnvironment.of(
            property = mapOf("klyph.unknown" to "1", "sdl3.prefix" to "/opt")::get,
            environment = mapOf("KLYPH_UNKNOWN" to "1", "PATH" to "/bin")::get,
            rootDirectory = root,
        )
        assertEquals(emptyMap(), environment)
    }

    @Test
    fun musicResolvesAgainstRootDirectory() {
        val relative = RunEnvironment.of(mapOf("klyph.music" to "games/shooter/assets/music.ogg")::get, { null }, root)
        assertEquals(File("/work/game/games/shooter/assets/music.ogg").path, relative["KLYPH_MUSIC"])
        val absolute = RunEnvironment.of({ null }, mapOf("KLYPH_MUSIC" to "/tmp/song.ogg")::get, root)
        assertEquals(File("/tmp/song.ogg").path, absolute["KLYPH_MUSIC"])
    }

    @Test
    fun screenshotPathResolvesAgainstRootDirectory() {
        val relative = RunEnvironment.of(mapOf("klyph.screenshot" to "20:build/shot.png")::get, { null }, root)
        assertEquals("20:" + File("/work/game/build/shot.png").path, relative["KLYPH_SCREENSHOT"])
        val absolute = RunEnvironment.of({ null }, mapOf("KLYPH_SCREENSHOT" to "5:/tmp/shot.png")::get, root)
        assertEquals("5:" + File("/tmp/shot.png").path, absolute["KLYPH_SCREENSHOT"])
        val malformed = RunEnvironment.of({ null }, mapOf("KLYPH_SCREENSHOT" to "shot.png")::get, root)
        assertEquals("shot.png", malformed["KLYPH_SCREENSHOT"])
    }

    @Test
    fun defaultsYieldToSetValues() {
        val environment = RunEnvironment.of(
            property = mapOf("klyph.frames" to "10")::get,
            environment = { null },
            rootDirectory = root,
            defaults = mapOf("KLYPH_FRAMES" to "2000", "KLYPH_OFFSCREEN" to "1"),
        )
        assertEquals(mapOf("KLYPH_FRAMES" to "10", "KLYPH_OFFSCREEN" to "1"), environment)
    }

    @Test
    fun touchSimulationReachesTheDesktopAndThePhone() {
        assertEquals(mapOf("KLYPH_TOUCH" to "1"), RunEnvironment.of(mapOf("klyph.touch" to "1")::get, { null }, root))
        assertEquals(mapOf("KLYPH_TOUCH" to "1"), RunEnvironment.forDevice(mapOf("klyph.touch" to "1"), emptyMap()))
    }

    @Test
    fun theSandboxScaleModeSceneReachesTheDesktopAndThePhone() {
        val properties = mapOf("klyph.design" to "fit", "klyph.window" to "820x615")
        val expected = mapOf("KLYPH_DESIGN" to "fit", "KLYPH_WINDOW" to "820x615")
        assertEquals(expected, RunEnvironment.of(properties::get, { null }, root))
        assertEquals(expected, RunEnvironment.forDevice(properties, emptyMap()))
    }

    @Test
    fun theHapticsSwitchReachesTheDesktopAndThePhone() {
        assertEquals(mapOf("KLYPH_HAPTICS" to "0"), RunEnvironment.of(mapOf("klyph.haptics" to "0")::get, { null }, root))
        assertEquals(mapOf("KLYPH_HAPTICS" to "0"), RunEnvironment.forDevice(mapOf("klyph.haptics" to "0"), emptyMap()))
    }

    @Test
    fun aPhoneGetsEveryShellVariableAndTheListedPropertiesAsTheyAre() {
        val values = RunEnvironment.forDevice(
            properties = mapOf(
                "klyph.frames" to "300", "klyph.autopilot" to "1", "klyph.screenshot" to "20:shots/a.png",
                "klyph.ios.teamId" to "ABCDE12345", "klyph.unknown" to "1",
            ),
            environment = mapOf("KLYPH_SECONDS" to "5", "KLYPH_FRAMES" to "60", "KLYPH_MY_GAME_LEVEL" to "3", "PATH" to "/bin"),
        )
        assertEquals(
            mapOf(
                "KLYPH_SECONDS" to "5", "KLYPH_FRAMES" to "300", "KLYPH_MY_GAME_LEVEL" to "3",
                "KLYPH_AUTOPILOT" to "1", "KLYPH_SCREENSHOT" to "20:shots/a.png",
            ),
            values,
        )
        val music = RunEnvironment.forDevice(mapOf("klyph.music" to "assets/music.ogg"), emptyMap())
        assertEquals(mapOf("KLYPH_MUSIC" to "assets/music.ogg"), music)
    }

    @Test
    fun aPathOnTheMacStopsAPhoneRunAndNamesWhereItCameFrom() {
        assertEquals(
            "-Pklyph.screenshot=20:/Users/dev/shot.png saves to a path on this Mac, which an app on a phone cannot write to. " +
                "Pass a relative path, as in -Pklyph.screenshot=20:shot.png; " +
                "the run task copies the file back to that path under the root project folder.",
            RunEnvironment.deviceProblem(mapOf("klyph.screenshot" to "20:/Users/dev/shot.png"), emptyMap()),
        )
        val fromShell = RunEnvironment.deviceProblem(emptyMap(), mapOf("KLYPH_SCREENSHOT" to "20:/Users/dev/shot.png"))
        assertTrue(fromShell.orEmpty().startsWith("The environment variable KLYPH_SCREENSHOT=20:/Users/dev/shot.png saves to"), fromShell)
        val music = RunEnvironment.deviceProblem(mapOf("klyph.music" to "/Users/dev/song.ogg"), emptyMap())
        assertContains(music.orEmpty(), "-Pklyph.music=/Users/dev/song.ogg names a file on this Mac")
        assertContains(music.orEmpty(), "-Pklyph.music=assets/music.ogg")
        assertFailsWith<GradleException> { RunEnvironment.forDevice(mapOf("klyph.screenshot" to "1:~/shot.png"), emptyMap()) }
        assertNull(RunEnvironment.deviceProblem(mapOf("klyph.screenshot" to "20:shot.png"), emptyMap()))
    }

    @Test
    fun aScreenshotTheEngineWouldIgnoreStopsAPhoneRun() {
        for (value in listOf("abc:shot.png", "0:shot.png", "shot.png", "20:", "-3:shot.png")) {
            assertEquals(
                "-Pklyph.screenshot=$value is not of the form <frame>:<path>, with the frame counted from 1, " +
                    "so the game would ignore it. Pass one such as -Pklyph.screenshot=20:shot.png.",
                RunEnvironment.deviceProblem(mapOf("klyph.screenshot" to value), emptyMap()),
                value,
            )
        }
        val fromShell = RunEnvironment.deviceProblem(emptyMap(), mapOf("KLYPH_SCREENSHOT" to "shot.png"))
        assertTrue(fromShell.orEmpty().startsWith("The environment variable KLYPH_SCREENSHOT=shot.png is not of the form"), fromShell)
        // The engine trims the frame, as here.
        assertNull(RunEnvironment.deviceProblem(mapOf("klyph.screenshot" to " 7 :shot.png"), emptyMap()))
    }

    @Test
    fun aScreenshotTheEngineWouldIgnoreIsNamedWithItsSource() {
        for (value in listOf("shot.png", "20:", "abc:shot.png", "0:shot.png", "-3:shot.png", ":shot.png", "1.5:shot.png")) {
            assertEquals(
                "-Pklyph.screenshot=$value is not of the form <frame>:<path>, with the frame counted from 1, " +
                    "so the game would ignore it. Pass one such as -Pklyph.screenshot=20:shot.png.",
                RunEnvironment.screenshotProblem(mapOf("klyph.screenshot" to value), emptyMap()),
                value,
            )
        }
        assertEquals(
            "The environment variable KLYPH_SCREENSHOT=shot.png is not of the form <frame>:<path>, with the frame counted from 1, " +
                "so the game would ignore it. Pass one such as -Pklyph.screenshot=20:shot.png.",
            RunEnvironment.screenshotProblem(emptyMap(), mapOf("KLYPH_SCREENSHOT" to "shot.png")),
        )
        // The phone run stops with the same sentence.
        assertEquals(
            RunEnvironment.screenshotProblem(mapOf("klyph.screenshot" to "shot.png"), emptyMap()),
            RunEnvironment.deviceProblem(mapOf("klyph.screenshot" to "shot.png"), emptyMap()),
        )
    }

    @Test
    fun aScreenshotOfTheFormFrameColonPathPasses() {
        for (value in listOf("20:shot.png", "1:build/shot.png", "5:/tmp/shot.png", " 7 :shot.png", "3:a:b.png")) {
            assertNull(RunEnvironment.screenshotProblem(mapOf("klyph.screenshot" to value), emptyMap()), value)
            assertNull(RunEnvironment.screenshotProblem(emptyMap(), mapOf("KLYPH_SCREENSHOT" to value)), value)
        }
        assertNull(RunEnvironment.screenshotProblem(mapOf("klyph.frames" to "20"), mapOf("KLYPH_MUSIC" to "song")))
    }

    @Test
    fun theScreenshotPropertyWinsOverTheShellVariable() {
        assertNull(RunEnvironment.screenshotProblem(mapOf("klyph.screenshot" to "20:shot.png"), mapOf("KLYPH_SCREENSHOT" to "bad")))
        val problem = RunEnvironment.screenshotProblem(mapOf("klyph.screenshot" to "bad"), mapOf("KLYPH_SCREENSHOT" to "20:shot.png"))
        assertTrue(problem.orEmpty().startsWith("-Pklyph.screenshot=bad is not of the form"), problem)
    }

    @Test
    fun theScreenshotPathIsEverythingAfterTheFirstColon() {
        assertEquals("shots/a.png", RunEnvironment.screenshotPathOf("20:shots/a.png"))
        assertEquals("a:b.png", RunEnvironment.screenshotPathOf("3:a:b.png"))
        assertEquals(null, RunEnvironment.screenshotPathOf("shot.png"))
        assertEquals(null, RunEnvironment.screenshotPathOf("20:"))
    }
}
