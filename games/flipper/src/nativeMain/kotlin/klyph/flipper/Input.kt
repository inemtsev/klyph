package klyph.flipper

import klyph.app.App
import klyph.app.visibleArea
import klyph.event.WindowFocusLost
import klyph.input.Finger
import klyph.input.Input
import klyph.input.InputDevice
import klyph.input.isDown
import klyph.input.isJustPressed
import klyph.platform.GamepadButton
import klyph.platform.Scancode
import klyph.platform.WindowMode

/**
 * What the machine is told to do, from the keyboard, gamepads and fingers or from the autopilot:
 * whether each flipper button and the plunger are held. The table reads it every fixed step.
 */
class Controls {
    var isLeftHeld = false
    var isRightHeld = false
    var isPlungerHeld = false

    override fun toString(): String = "Controls(left=$isLeftHeld, right=$isRightHeld, plunger=$isPlungerHeld)"
}

/** Returns `true` while Left Shift, Z or a gamepad's left shoulder is held. */
fun isLeftFlipperHeld(input: Input): Boolean =
    input.keyboard.isDown(Scancode.LEFT_SHIFT) || input.keyboard.isDown(Scancode.Z) ||
        input.gamepads.isDown(GamepadButton.LEFT_SHOULDER)

/** Returns `true` while Right Shift, / or a gamepad's right shoulder is held. */
fun isRightFlipperHeld(input: Input): Boolean =
    input.keyboard.isDown(Scancode.RIGHT_SHIFT) || input.keyboard.isDown(Scancode.SLASH) ||
        input.gamepads.isDown(GamepadButton.RIGHT_SHOULDER)

/** Returns `true` while Space, Down or a gamepad's south button is held. */
fun isPlungerHeld(input: Input): Boolean =
    input.keyboard.isDown(Scancode.SPACE) || input.keyboard.isDown(Scancode.DOWN) ||
        input.gamepads.isDown(GamepadButton.SOUTH)

/**
 * App-level INPUT system: copies the held buttons into [Game.controls]; the play scene then adds
 * what the fingers hold, through [TouchControls]. The autopilot fills the controls itself in the
 * fixed step, so it is skipped here.
 */
fun readControls(app: App) {
    val game = app.game
    if (game.isAutopilot) return
    val controls = game.controls
    controls.isLeftHeld = isLeftFlipperHeld(app.input)
    controls.isRightHeld = isRightFlipperHeld(app.input)
    controls.isPlungerHeld = isPlungerHeld(app.input)
}

/**
 * The fingers on a touch screen during a game. A finger on the left half of the screen holds the
 * left flipper, one on the right half the right flippers. While the ball waits to be launched, a
 * finger put down in the lower right quarter pulls the plunger instead, until it lifts. A finger
 * on the touch gamepad's pause button does neither, also when it slides off the button.
 */
class TouchControls {
    private var plungerFinger: Finger? = null

    /** Adds what the fingers hold to [controls], which already holds what the keys and buttons do. */
    fun read(app: App, controls: Controls) {
        // The screen in design units, as the finger positions are.
        val screen = app.window.visibleArea
        val middleX = screen.x + screen.width / 2f
        val middleY = screen.y + screen.height / 2f
        grabPlunger(app, middleX, middleY)
        for (finger in app.input.fingers) {
            if (finger === plungerFinger || !finger.isDown || finger.isOnTouchGamepad) continue
            if (finger.position.x < middleX) controls.isLeftHeld = true else controls.isRightHeld = true
        }
        pullPlunger(app, controls)
    }

    /** While the ball waits, takes a finger just put down right of ([x], [y]) and below it for the plunger. */
    private fun grabPlunger(app: App, x: Float, y: Float) {
        if (plungerFinger != null || !app.match.isAwaitingLaunch) return
        plungerFinger = app.input.fingers.firstOrNull {
            it.isJustPressed && !it.isOnTouchGamepad && it.position.x >= x && it.position.y >= y
        }
    }

    /** Holds the plunger in [controls] while its finger is down, and forgets the finger once it is up. */
    private fun pullPlunger(app: App, controls: Controls) {
        val finger = plungerFinger ?: return
        if (finger.isDown) {
            controls.isPlungerHeld = true
            return
        }
        // The system took this touch away, so the player did not let go to shoot.
        if (finger.isCancelled && !controls.isPlungerHeld) app.match.table.plunger.letDown()
        plungerFinger = null
    }

    /** Lets the plunger down without a launch if a finger is pulling it, and forgets the finger. */
    fun dropPlunger(app: App) {
        if (plungerFinger == null) return
        app.match.table.plunger.letDown()
        plungerFinger = null
    }

    override fun toString(): String = "TouchControls(pulling=${plungerFinger != null})"
}

/** `true` while the player plays by touch, so the screens name taps instead of keys. */
val App.isTouch: Boolean get() = input.lastUsedDevice == InputDevice.TOUCH

// Menu keys and taps. Every check is for a press this frame, so holding a key does not run through screens.

/**
 * Returns `true` if a finger touched the screen this frame, not counting one on the touch gamepad,
 * whose button says what it asks for itself. The loop is by index, so asking in every frame
 * allocates nothing.
 */
fun isTapped(input: Input): Boolean {
    val fingers = input.fingers
    for (index in fingers.indices) {
        val finger = fingers[index]
        if (finger.isJustPressed && !finger.isOnTouchGamepad) return true
    }
    return false
}

/** Returns `true` if Escape, P or a gamepad's Start went down: pause during play, resume while paused. */
fun isPausePressed(input: Input): Boolean =
    input.keyboard.isJustPressed(Scancode.ESCAPE) || input.keyboard.isJustPressed(Scancode.P) ||
        input.gamepads.isJustPressed(GamepadButton.START)

/** Returns `true` if Escape went down: quit from the title screen, back to it from game over. */
fun isEscapePressed(input: Input): Boolean = input.keyboard.isJustPressed(Scancode.ESCAPE)

/** Returns `true` if Space, Enter, a flipper button, Start or a finger went down, which starts a game. */
fun isStartPressed(input: Input): Boolean {
    val keyboard = input.keyboard
    val gamepads = input.gamepads
    return keyboard.isJustPressed(Scancode.SPACE) || keyboard.isJustPressed(Scancode.ENTER) ||
        keyboard.isJustPressed(Scancode.LEFT_SHIFT) || keyboard.isJustPressed(Scancode.RIGHT_SHIFT) ||
        gamepads.isJustPressed(GamepadButton.START) || gamepads.isJustPressed(GamepadButton.SOUTH) ||
        isTapped(input)
}

/**
 * Returns `true` if the game should pause: Escape, P, Start, the window going to the background,
 * or, on a phone, the app not being the active one, which `app.isActive` reads in every frame, so
 * a game that starts under Control Center pauses too. The autopilot never pauses, so smoke runs
 * play on in the background.
 */
fun isPauseRequested(app: App): Boolean =
    !app.game.isAutopilot && (isPausePressed(app.input) || app.events.any<WindowFocusLost>() || !app.isActive)

/** App-level INPUT system: F11 switches between a window and fullscreen, on any screen. */
fun toggleFullscreen(app: App) {
    if (!app.input.keyboard.isJustPressed(Scancode.F11)) return
    val window = app.window
    window.mode = if (window.mode == WindowMode.FULLSCREEN) WindowMode.WINDOWED else WindowMode.FULLSCREEN
}
