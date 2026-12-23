package klyph.roller

import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.addTouchGamepad
import klyph.app.runApp
import klyph.platform.GamepadButton
import klyph.platform.Sdl
import klyph.render.DesignSize

/**
 * Rooftop Roller, a side-scrolling platformer of one level, Rooftop Run. A ninja on rollerblades
 * rolls across the roofs of a red brick city: he builds up speed and glides when the key is let
 * go, jumps higher the longer the button is held, and jumps the gaps between the buildings. Gold
 * rings are worth 10 points, stomping a blob or a helicopter 150; running into one costs one of
 * three hearts and so does falling into a gap, which puts him back on the last roof. The arrow
 * sign at the end completes the level with a bonus for the hearts kept and the time.
 *
 * A/D, the arrows, a left stick or the d-pad roll; Space, W, Up or the south button jump; Escape,
 * P or Start pauses, and so does the window going to the background or, on a phone, the app
 * stopping being the active one; one of those keys or a tap resumes. F11 switches to fullscreen
 * and back, F3 shows the engine's debug overlay, and Escape on the title screen quits.
 *
 * On a touch screen, and with `KLYPH_TOUCH=1` on a desktop, a touch gamepad shows: a left stick,
 * a JUMP button and Start in play, Start alone on the pause screen, and JUMP and Start on the
 * other screens.
 *
 * The best score of a finished run is saved as soon as a run beats it, and read at startup. The
 * autopilot neither reads nor writes it.
 *
 * The screens are the scenes of [GameScenes]. Only what runs on every screen is added to the app
 * here: loading, the touch gamepad of the screens, the scenery and the backdrop behind it, the
 * controls, the sky and the line printed at exit. The design size of 960 by 540, the window's own
 * size, shows the level's whole height in a window or on a phone of any shape.
 *
 * Environment: the `KLYPH_*` variables `AppConfig.fromEnvironment` reads, among them
 * `KLYPH_FRAMES=<n>`, `KLYPH_SECONDS=<s>`, `KLYPH_VALIDATION=1` and
 * `KLYPH_SCREENSHOT=<frame>:<path>`, and `KLYPH_AUTOPILOT=1`, which lets the game play itself
 * from the title screen on (for demos and smoke runs) and fails at exit if it took no ring and
 * stomped no enemy.
 */
fun main() {
    val isAutopilot = Sdl.environmentVariable("KLYPH_AUTOPILOT") == "1"
    val config = AppConfig.fromEnvironment(
        AppConfig(
            title = "klyph roller",
            width = Tuning.WINDOW_WIDTH,
            height = Tuning.WINDOW_HEIGHT,
            clearColor = Tuning.SKY_BOTTOM,
            // Screen text is laid out in these units, and the engine scales them to the window and
            // keeps them inside a phone's safe area. A screen of another shape shows more of the level.
            designSize = DesignSize(Tuning.WINDOW_WIDTH, Tuning.WINDOW_HEIGHT),
        ),
    )
    val scenes = GameScenes()

    runApp(config) {
        // On a touch screen the title and end screens get JUMP and Start, which both start and go
        // on. Play and pause have pads of their own: play adds a left stick, pause has Start alone.
        addTouchGamepad {
            button(GamepadButton.SOUTH, label = "JUMP")
            button(GamepadButton.START)
        }

        addSystem(Phase.STARTUP) { app ->
            startGame(app, isAutopilot)
            app.scenes.replace(scenes.title)
        }

        addSystem(Phase.INPUT) { app -> readControls(app) }
        addSystem(Phase.INPUT) { app -> toggleFullscreen(app) }

        addSystem(Phase.RENDER) { app -> drawSky(app) }

        addSystem(Phase.SHUTDOWN) { app ->
            val game = app.game
            // The last run's Run stays a resource after the play scene leaves the stack.
            val run = app.resources.getOrNull<Run>()
            println(
                "Roller ran ${app.time.frameCount} frames: score ${run?.score ?: 0}, best ${game.bestScore}, " +
                    "${game.totalRings} rings, ${game.totalStomps} stomps, ${game.levelsCompleted} levels completed, " +
                    "${game.gameOvers} game overs, autopilot ${if (isAutopilot) "on" else "off"}, " +
                    "last frame ${app.stats.spriteCount} quads in ${app.stats.drawCallCount} draw calls.",
            )
            if (isAutopilot) {
                check(game.totalRings > 0 || game.totalStomps > 0) {
                    "Autopilot took no ring and stomped no enemy in ${app.time.frameCount} frames."
                }
            }
        }
    }
}
