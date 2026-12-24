package klyph.flipper

import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.runApp
import klyph.platform.Sdl
import klyph.render.DesignSize

/**
 * The Last Orbit, a pinball table in a neon cantina at the edge of space. Two flippers at the
 * bottom and one on the right side, a plunger, three pop bumpers, two slingshots, a bank of four
 * drop targets, three top lanes, a left orbit and the Last Call saucer, which lights multiball on
 * its third catch. Three balls a game; the high score is kept between runs in `best.txt`.
 *
 * Left Shift or Z works the left flipper, Right Shift or / the right ones, and holding Space or
 * Down pulls the plunger; on a gamepad, the shoulder buttons flip and the south button plunges.
 * Escape, P or Start pauses, F11 switches to fullscreen and back, and Escape on the title quits.
 * On a touch screen a finger on the left half of the screen holds the left flipper and one on the
 * right half the right ones, a finger put down in the lower right while the ball waits pulls the
 * plunger, the button at the top right pauses, and a tap starts a game and resumes a paused one.
 *
 * The table is a `klyph-physics` world: the ball, the flippers and the gate are rigid bodies, the
 * flippers turn on hinges driven by motors, and the lanes, the saucer and the drain are sensors.
 * The screens are the scenes of [GameScenes]; the title and play scenes each own a world with a
 * table in it. Only what runs on every screen is added here.
 *
 * Environment: the `KLYPH_*` variables `AppConfig.fromEnvironment` reads, among them
 * `KLYPH_FRAMES=<n>`, `KLYPH_SECONDS=<s>` and `KLYPH_SCREENSHOT=<frame>:<path>`, and
 * `KLYPH_AUTOPILOT=1`, which lets the game play itself from the title screen on and fails at exit
 * if it scored nothing.
 */
fun main() {
    val isAutopilot = Sdl.environmentVariable("KLYPH_AUTOPILOT") == "1"
    val config = AppConfig.fromEnvironment(
        AppConfig(
            title = "klyph flipper",
            width = Tuning.WINDOW_WIDTH,
            height = Tuning.WINDOW_HEIGHT,
            clearColor = Tuning.CABINET,
            // The table and the panels are laid out on 1280 by 720: the engine scales that to the
            // window, and a window of another shape shows more of the cabinet's colour.
            designSize = DesignSize(Tuning.WINDOW_WIDTH, Tuning.WINDOW_HEIGHT),
        ),
    )
    val scenes = GameScenes()

    runApp(config) {
        addSystem(Phase.STARTUP) { app ->
            startGame(app, isAutopilot)
            app.scenes.replace(scenes.title)
        }

        addSystem(Phase.INPUT) { app -> readControls(app) }
        addSystem(Phase.INPUT) { app -> toggleFullscreen(app) }

        addSystem(Phase.LATE_UPDATE) { app -> lightTable(app) }

        addSystem(Phase.RENDER) { app -> drawCabinet(app) }

        addSystem(Phase.SHUTDOWN) { app ->
            val game = app.game
            val match = app.resources.getOrNull<Match>()
            println(
                "Flipper ran ${app.time.frameCount} frames: score ${match?.score ?: 0}, high score ${game.highScore}, " +
                    "${game.gamesPlayed} games, ${game.ballsDrained} balls drained, ${game.bumperHits} bumper hits, " +
                    "${game.lastCalls} Last Calls, ${game.multiballs} multiballs, autopilot ${if (isAutopilot) "on" else "off"}.",
            )
            if (isAutopilot) {
                // The game being played when the run ended has not reached the high score yet.
                val score = maxOf(game.highScore, match?.score ?: 0)
                check(score > 0) { "Autopilot scored nothing in ${app.time.frameCount} frames." }
            }
        }
    }
}
