package klyph.squish

import klyph.app.AppConfig
import klyph.app.HapticsStart
import klyph.app.Phase
import klyph.app.runApp
import klyph.input.MouseEmulation
import klyph.platform.CursorMode
import klyph.platform.Sdl
import klyph.render.DesignSize

/**
 * Bug Squish, a game for young children. Bugs crawl over a picnic blanket toward a cake and two
 * slices of watermelon; squish them with the fly swatter before they take a bite. The mouse moves
 * the swatter and a click swats; the arrow keys, WASD, a gamepad's left stick or d-pad move it
 * too, and Space, Enter or the south button swat. On a touch screen every finger swats where it
 * lands, and dragging the last one moves the swatter. A round lasts a minute or until the food is
 * gone, and bugs come faster and more often as it goes on. Escape, P, Start or on touch the pause
 * button pauses, and so does the window going to the background or, on a phone, the app stopping
 * being the active one; a tap, a click or one of those keys resumes. The system's cursor is hidden
 * over the window, since the swatter is the pointer. F11 switches to fullscreen and back, F3 shows
 * the engine's debug overlay, and Escape on the title screen quits. A swat taps the phone or the
 * gamepad.
 *
 * The screens are the scenes of [GameScenes]. Only what runs on every screen is added to the app
 * here: loading, the blanket and the swatter and the line printed at exit. The camera needs no
 * system: the design size keeps the picnic in view at any window size.
 *
 * Environment: the `KLYPH_*` variables `AppConfig.fromEnvironment` reads, among them
 * `KLYPH_FRAMES=<n>`, `KLYPH_SECONDS=<s>`, `KLYPH_VALIDATION=1` and
 * `KLYPH_SCREENSHOT=<frame>:<path>`, and `KLYPH_AUTOPILOT=1`, which lets the game play itself
 * from the title screen on (for demos and smoke runs) and fails at exit if it squished no bug.
 */
fun main() {
    val isAutopilot = Sdl.environmentVariable("KLYPH_AUTOPILOT") == "1"
    val config = AppConfig.fromEnvironment(
        AppConfig(
            title = "klyph squish",
            width = Tuning.WINDOW_WIDTH,
            height = Tuning.WINDOW_HEIGHT,
            clearColor = Tuning.GRASS_COLOR,
            // The world is one screen of 1280 by 720 units: the engine scales it to the window and
            // centers the camera on it, and a window of another shape shows more grass.
            designSize = DesignSize(Tuning.WORLD_WIDTH.toInt(), Tuning.WORLD_HEIGHT.toInt()),
            // The swatter is the pointer, so the system's arrow stays out of the way.
            cursor = CursorMode.HIDDEN,
            // The game reads every finger itself, so no tap also arrives as a click.
            mouseEmulation = MouseEmulation.NONE,
            // The autopilot is a test run, so it taps no phone or gamepad.
            haptics = if (isAutopilot) HapticsStart.DISABLED else HapticsStart.ENABLED,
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

        addSystem(Phase.UPDATE) { app -> settleSwatter(app) }

        addSystem(Phase.RENDER) { app -> drawBlanket(app) }
        addSystem(Phase.RENDER) { app -> drawSwatter(app) }

        addSystem(Phase.SHUTDOWN) { app ->
            val game = app.game
            // The last round's Round stays a resource after the play scene leaves the stack.
            val score = app.resources.getOrNull<Round>()?.score ?: 0
            println(
                "Squish ran ${app.time.frameCount} frames: score $score, best ${game.bestScore}, ${game.totalSquished} bugs squished, " +
                    "${game.roundsPlayed} rounds finished, autopilot ${if (isAutopilot) "on" else "off"}.",
            )
            if (isAutopilot) check(game.totalSquished > 0) { "Autopilot squished no bug in ${app.time.frameCount} frames." }
        }
    }
}
