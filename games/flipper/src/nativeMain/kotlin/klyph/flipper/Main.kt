package klyph.flipper

import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.runApp
import klyph.math.Vec2
import klyph.physics.PhysicsConfig
import klyph.physics.PhysicsWorld
import klyph.physics.addPhysics
import klyph.platform.Sdl
import kotlin.time.Duration

/**
 * The Last Orbit, a pinball table in a neon cantina at the edge of space. Two flippers at the
 * bottom and one on the right side, a plunger, three pop bumpers, two slingshots, a bank of four
 * drop targets, three top lanes, a left orbit and the Last Call saucer, which lights multiball on
 * its third catch. Three balls a game; the high score is kept for the session.
 *
 * Left Shift or Z works the left flipper, Right Shift or / the right ones, and holding Space or
 * Down pulls the plunger; on a gamepad, the shoulder buttons flip and the south button plunges.
 * Escape, P or Start pauses, F11 switches to fullscreen and back, and Escape on the title quits.
 *
 * The table is a `klyph-physics` world: the ball, the flippers and the gate are rigid bodies, the
 * flippers turn on hinges driven by motors, and the lanes, the saucer and the drain are sensors.
 * The screens are the scenes of [GameScenes]; only what runs on every screen is added here.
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

        // Systems run in the order they are added. These two set up the step: the autopilot
        // presses its buttons, then the flippers and the plunger move. addPhysics then adds the
        // system that steps the world, and the play scene's rules run after it.
        addSystem(Phase.FIXED_UPDATE) { app -> steerAutopilot(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> driveTable(app) }
        addPhysics(
            PhysicsWorld(
                PhysicsConfig(
                    gravity = Vec2(0f, Tuning.GRAVITY),
                    substeps = Tuning.SUBSTEPS,
                    damping = Tuning.DAMPING,
                    // A handful of bodies: none needs to sleep, and a sleeping ball would wait
                    // for something to wake it.
                    timeToSleep = Duration.INFINITE,
                ),
            ),
        )

        addSystem(Phase.LATE_UPDATE) { app -> fitCabinet(app) }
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
