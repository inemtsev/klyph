package klyph.topple

import klyph.app.App
import klyph.event.WindowFocusLost
import klyph.input.Input
import klyph.input.InputDevice
import klyph.input.isJustPressed
import klyph.platform.GamepadButton
import klyph.platform.MouseButton
import klyph.platform.Scancode
import klyph.platform.WindowMode
import kotlin.math.sqrt

/**
 * What the keyboard and gamepads ask of the sling this frame. The mouse is read where the sling is
 * aimed, in `Sling.kt`, because it places the pouch itself rather than turning the aim.
 */
class Controls {
    /** How the aim turns: 1 to raise it at full speed, -1 to lower it, 0 to leave it. */
    var aimTurn = 0f

    /**
     * The angle a gamepad's left stick points at, above the horizon, or `null` when no stick is
     * pushed far enough to aim with.
     */
    var stickAngle: Float? = null

    /** Whether Space or a gamepad's south button is held, which pulls the sling back. */
    var isPullHeld = false

    override fun toString(): String = "Controls(turn=$aimTurn, stick=$stickAngle, pull=$isPullHeld)"
}

/**
 * App-level INPUT system: reads the arrows or W and S, a gamepad's d-pad and left stick for aiming,
 * and Space or the south button for pulling. The autopilot moves the sling itself, so it leaves
 * these alone.
 */
fun readControls(app: App) {
    val game = app.game
    val controls = game.controls
    if (game.isAutopilot) return
    val keyboard = app.input.keyboard
    var turn = 0f
    if (keyboard.isDown(Scancode.UP) || keyboard.isDown(Scancode.W) || keyboard.isDown(Scancode.RIGHT)) turn += 1f
    if (keyboard.isDown(Scancode.DOWN) || keyboard.isDown(Scancode.S) || keyboard.isDown(Scancode.LEFT)) turn -= 1f
    var held = keyboard.isDown(Scancode.SPACE)
    var stickAngle: Float? = null
    val gamepads = app.input.gamepads
    for (index in gamepads.indices) {
        val gamepad = gamepads[index]
        if (gamepad.isDown(GamepadButton.DPAD_UP)) turn += 1f
        if (gamepad.isDown(GamepadButton.DPAD_DOWN)) turn -= 1f
        held = held || gamepad.isDown(GamepadButton.SOUTH)
        val stick = gamepad.leftStick
        // The stick points where the stone should go; y grows down, so up is negative.
        if (sqrt(stick.x * stick.x + stick.y * stick.y) > STICK_DEAD_ZONE) stickAngle = kotlin.math.atan2(-stick.y, stick.x)
    }
    controls.aimTurn = turn.coerceIn(-1f, 1f)
    controls.stickAngle = stickAngle
    controls.isPullHeld = held
}

/** A stick pushed less than this far aims nowhere. */
private const val STICK_DEAD_ZONE = 0.5f

/** Returns `true` while the player last used a finger, so the screens name no keys. */
fun isTouch(app: App): Boolean = app.input.lastUsedDevice == InputDevice.TOUCH

// Menu keys. Every check is for a press this frame, so holding a key does not run through screens.

/** Returns `true` if Escape, P or a gamepad's Start went down: pause during play, resume while paused. */
fun isPausePressed(input: Input): Boolean =
    input.keyboard.isJustPressed(Scancode.ESCAPE) || input.keyboard.isJustPressed(Scancode.P) ||
        input.gamepads.isJustPressed(GamepadButton.START)

/** Returns `true` if Escape went down: quit from the title screen, back to it from the end screens. */
fun isEscapePressed(input: Input): Boolean = input.keyboard.isJustPressed(Scancode.ESCAPE)

/** Returns `true` if N went down, which starts over from the title screen while a campaign is under way. */
fun isNewGamePressed(input: Input): Boolean = input.keyboard.isJustPressed(Scancode.N)

/** Returns `true` if Space, Enter, a click, or a gamepad's south button or Start went down, which goes on from a screen. */
fun isStartPressed(input: Input): Boolean =
    input.keyboard.isJustPressed(Scancode.SPACE) || input.keyboard.isJustPressed(Scancode.ENTER) ||
        input.mouse.isJustPressed(MouseButton.LEFT) || input.gamepads.isJustPressed(GamepadButton.SOUTH) ||
        input.gamepads.isJustPressed(GamepadButton.START)

/**
 * Returns `true` if the play scene should pause: Escape, P, Start, the window going to the
 * background, or the app not being the active one on a phone, which `app.isActive` reads in every
 * frame, so a level that starts under Control Center pauses too. The autopilot never pauses, so
 * smoke runs play on in the background.
 */
fun isPauseRequested(app: App): Boolean =
    !app.game.isAutopilot && (isPausePressed(app.input) || app.events.any<WindowFocusLost>() || !app.isActive)

/**
 * Returns `true` if the pause screen should give way to play: Escape, P, Start or a finger's tap,
 * once the app is active. A click does not resume.
 */
fun isResumeRequested(app: App): Boolean =
    app.isActive && (isPausePressed(app.input) || isTapped(app.input))

/** Returns `true` if a finger went down this frame. */
private fun isTapped(input: Input): Boolean {
    val fingers = input.fingers
    for (index in fingers.indices) if (fingers[index].isJustPressed) return true
    return false
}

/** App-level INPUT system: F11 switches between a window and fullscreen, on any screen. */
fun toggleFullscreen(app: App) {
    if (!app.input.keyboard.isJustPressed(Scancode.F11)) return
    val window = app.window
    window.mode = if (window.mode == WindowMode.FULLSCREEN) WindowMode.WINDOWED else WindowMode.FULLSCREEN
}
