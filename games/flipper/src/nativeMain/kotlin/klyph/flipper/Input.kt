package klyph.flipper

import klyph.app.App
import klyph.event.WindowFocusLost
import klyph.input.Input
import klyph.input.isDown
import klyph.input.isJustPressed
import klyph.platform.GamepadButton
import klyph.platform.Scancode
import klyph.platform.WindowMode

/**
 * What the machine is told to do, from the keyboard and gamepads or from the autopilot: whether
 * each flipper button and the plunger are held. The table reads it every fixed step.
 */
class Controls {
    var isLeftHeld = false
    var isRightHeld = false
    var isPlungerHeld = false

    override fun toString(): String = "Controls(left=$isLeftHeld, right=$isRightHeld, plunger=$isPlungerHeld)"
}

/**
 * The slash key. klyph's `Scancode` names letters, arrows and modifiers but not the punctuation
 * keys, so this one is made from SDL's number for it, 56.
 */
private val SLASH = Scancode(56u)

/** Returns `true` while Left Shift, Z or a gamepad's left shoulder is held. */
fun isLeftFlipperHeld(input: Input): Boolean =
    input.keyboard.isDown(Scancode.LEFT_SHIFT) || input.keyboard.isDown(Scancode.Z) ||
        input.gamepads.isDown(GamepadButton.LEFT_SHOULDER)

/** Returns `true` while Right Shift, / or a gamepad's right shoulder is held. */
fun isRightFlipperHeld(input: Input): Boolean =
    input.keyboard.isDown(Scancode.RIGHT_SHIFT) || input.keyboard.isDown(SLASH) ||
        input.gamepads.isDown(GamepadButton.RIGHT_SHOULDER)

/** Returns `true` while Space, Down or a gamepad's south button is held. */
fun isPlungerHeld(input: Input): Boolean =
    input.keyboard.isDown(Scancode.SPACE) || input.keyboard.isDown(Scancode.DOWN) ||
        input.gamepads.isDown(GamepadButton.SOUTH)

/**
 * App-level INPUT system: copies the held buttons into [Game.controls]. The autopilot fills the
 * controls itself in the fixed step, so it is skipped here.
 */
fun readControls(app: App) {
    val game = app.game
    if (game.isAutopilot) return
    val controls = game.controls
    controls.isLeftHeld = isLeftFlipperHeld(app.input)
    controls.isRightHeld = isRightFlipperHeld(app.input)
    controls.isPlungerHeld = isPlungerHeld(app.input)
}

// Menu keys. Every check is for a press this frame, so holding a key does not run through screens.

/** Returns `true` if Escape, P or a gamepad's Start went down: pause during play, resume while paused. */
fun isPausePressed(input: Input): Boolean =
    input.keyboard.isJustPressed(Scancode.ESCAPE) || input.keyboard.isJustPressed(Scancode.P) ||
        input.gamepads.isJustPressed(GamepadButton.START)

/** Returns `true` if Escape went down: quit from the title screen, back to it from game over. */
fun isEscapePressed(input: Input): Boolean = input.keyboard.isJustPressed(Scancode.ESCAPE)

/** Returns `true` if Space, Enter, a flipper button or Start went down, which starts a game. */
fun isStartPressed(input: Input): Boolean {
    val keyboard = input.keyboard
    val gamepads = input.gamepads
    return keyboard.isJustPressed(Scancode.SPACE) || keyboard.isJustPressed(Scancode.ENTER) ||
        keyboard.isJustPressed(Scancode.LEFT_SHIFT) || keyboard.isJustPressed(Scancode.RIGHT_SHIFT) ||
        gamepads.isJustPressed(GamepadButton.START) || gamepads.isJustPressed(GamepadButton.SOUTH)
}

/**
 * Returns `true` if the game should pause: Escape, P, Start, or the window going to the
 * background. The autopilot never pauses, so smoke runs play on in the background.
 */
fun isPauseRequested(app: App): Boolean =
    !app.game.isAutopilot && (isPausePressed(app.input) || app.events.any<WindowFocusLost>())

/** App-level INPUT system: F11 switches between a window and fullscreen, on any screen. */
fun toggleFullscreen(app: App) {
    if (!app.input.keyboard.isJustPressed(Scancode.F11)) return
    val window = app.window
    window.mode = if (window.mode == WindowMode.FULLSCREEN) WindowMode.WINDOWED else WindowMode.FULLSCREEN
}
