package klyph.shooter

import klyph.app.AppConfig
import klyph.app.HapticsStart
import klyph.app.Phase
import klyph.app.addTouchGamepad
import klyph.app.runApp
import klyph.platform.GamepadButton
import klyph.platform.Sdl
import klyph.render.DesignSize

/**
 * The reference top-down shooter. It opens on a title screen; Space, a click or the gamepad's
 * Start or south button starts a game. Fly with WASD, the arrow keys or the left stick; aim with
 * the mouse or the right stick; fire with Space, the left mouse button, the gamepad's south button
 * or the right trigger. Escape or Start pauses, and so does the window going to the background or,
 * on a phone, the app stopping being the active one; Escape, Start or a tap resumes.
 * Enemies come in waves into an arena larger than the window, and the camera follows the ship:
 * drifters sway down from the top, divers drop in from the top of the view and swoop through
 * where the ship was, and every fifth wave is a boss with 12 hit points that sweeps the top of
 * the arena and fires back. Score, lives and the wave show in the top-left corner; losing the
 * last of three lives leads to the game over screen. Shots, explosions, hits and game over have sounds, and a music track loops,
 * turned down while paused. A hit on the ship taps the phone or the gamepad. The best score is
 * kept between runs. The screens are laid out for 1280 by 720 design units, which the engine
 * scales to the window: a window of another shape, such as a phone's screen, shows more of the
 * arena around them.
 * F3 shows the engine's debug overlay; Escape on the title screen quits.
 *
 * On a touch screen, and with `KLYPH_TOUCH=1` on a desktop, a touch gamepad shows: two sticks and
 * Start in play, where aiming with the touch gamepad's right stick fires, and Start alone on the
 * other screens. On the title and game over screens a tap anywhere else starts a game too.
 *
 * The screens are the scenes of [GameScenes]. Only what runs on every screen is added to the app
 * here: loading, the Start button of the touch gamepad and the line printed at exit.
 *
 * Environment: the `KLYPH_*` variables `AppConfig.fromEnvironment` reads, among them
 * `KLYPH_FRAMES=<n>`, `KLYPH_SECONDS=<s>`, `KLYPH_VALIDATION=1` and
 * `KLYPH_SCREENSHOT=<frame>:<path>`, and `KLYPH_AUTOPILOT=1`, which lets the game play itself
 * from the title screen on (for demos and smoke runs) and fails at exit if it destroyed no enemy.
 */
fun main() {
    val isAutopilot = Sdl.environmentVariable("KLYPH_AUTOPILOT") == "1"
    val config = AppConfig.fromEnvironment(
        AppConfig(
            title = "klyph shooter",
            width = Tuning.WINDOW_WIDTH,
            height = Tuning.WINDOW_HEIGHT,
            clearColor = Tuning.SPACE_COLOR,
            // The engine scales 1280 by 720 units to the window, and a window of another shape
            // shows more of the arena around them.
            designSize = DesignSize(Tuning.DESIGN_WIDTH, Tuning.DESIGN_HEIGHT),
            // The autopilot is a test run, so it taps no phone or gamepad.
            haptics = if (isAutopilot) HapticsStart.DISABLED else HapticsStart.ENABLED,
        ),
    )
    val scenes = GameScenes()

    runApp(config) {
        // On a touch screen every screen but play, which has its own, gets a Start button.
        addTouchGamepad { button(GamepadButton.START) }

        addSystem(Phase.STARTUP) { app ->
            startGame(app, isAutopilot)
            app.scenes.replace(scenes.title)
        }

        addSystem(Phase.SHUTDOWN) { app ->
            val game = app.game
            // The last game's Round stays a resource after the play scene leaves the stack.
            val score = app.resources.getOrNull<Round>()?.score ?: 0
            val wave = app.resources.getOrNull<Wave>()?.number ?: 0
            println(
                "Shooter ran ${app.time.frameCount} frames: score $score, wave $wave, best ${game.bestScore}, ${game.kills} enemies destroyed, " +
                    "${game.deaths} ships lost, autopilot ${if (isAutopilot) "on" else "off"}, " +
                    "last frame ${app.stats.spriteCount} quads in ${app.stats.drawCallCount} draw calls.",
            )
            if (isAutopilot) check(game.kills > 0) { "Autopilot destroyed no enemy in ${app.time.frameCount} frames." }
        }
    }
}
