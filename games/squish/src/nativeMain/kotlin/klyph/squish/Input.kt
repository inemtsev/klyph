package klyph.squish

import klyph.app.App
import klyph.app.deltaSeconds
import klyph.app.visibleArea
import klyph.event.WindowFocusLost
import klyph.input.Finger
import klyph.input.Input
import klyph.input.InputDevice
import klyph.input.axis
import klyph.input.isJustPressed
import klyph.platform.WindowMode
import klyph.platform.GamepadButton
import klyph.platform.MouseButton
import klyph.platform.Scancode

/** Where the swatter is and where it came down this frame, from the fingers, mouse, keyboard and gamepad or from the autopilot. */
class Controls {
    /** The swatter's head, in world units. */
    var cursorX = Tuning.WORLD_WIDTH / 2
    var cursorY = Tuning.WORLD_HEIGHT * 0.75f

    /** `true` in the frame the player swats: a finger landing, a click, Space, Enter or the gamepad's south button. */
    var isSwatPressed = false

    /**
     * How many places the player swatted in this frame, read with [swatXAt] and [swatYAt]. The
     * autopilot sets [isSwatPressed] alone and leaves this at 0: it swats at the cursor.
     */
    var swatCount = 0
        private set

    /** The finger of the newest swat, which drags the swatter while it is down, or `null`. */
    var swatterFingerOrNull: Finger? = null

    private val swatX = FloatArray(MAX_SWATS)
    private val swatY = FloatArray(MAX_SWATS)

    /** Forgets the last frame's swats. */
    fun clearSwats() {
        isSwatPressed = false
        swatCount = 0
    }

    /** Notes a swat at ([x], [y]) in world units, beside the others of this frame. */
    fun addSwat(x: Float, y: Float) {
        isSwatPressed = true
        if (swatCount == MAX_SWATS) return
        swatX[swatCount] = x
        swatY[swatCount] = y
        swatCount++
    }

    /** Returns the world x of this frame's swat at [index], below [swatCount]. */
    fun swatXAt(index: Int): Float = swatX[index]

    /** Returns the world y of this frame's swat at [index], below [swatCount]. */
    fun swatYAt(index: Int): Float = swatY[index]

    override fun toString(): String = "Controls(cursor=$cursorX, $cursorY, swat=$isSwatPressed, places=$swatCount)"
}

/** Ten fingers, the most the engine tracks, and one for a click, a key or a button. */
private const val MAX_SWATS = 11

/**
 * App-level INPUT system: moves the swatter with the mouse, or with the arrow keys, WASD, a stick
 * or the d-pad, and notes the swats. Every finger swats where it lands, a click swats where the
 * mouse is, and the other buttons swat where the swatter is. The game reads its fingers itself, with
 * mouse emulation off, so a tap is never also a click. The autopilot fills [Game.controls] itself
 * in the play scene, so here it only lets go of the button.
 */
fun readControls(app: App) {
    val game = app.game
    val controls = game.controls
    val input = app.input
    val mouse = input.mouse
    controls.clearSwats()
    if (game.isAutopilot) return

    val clicked = mouse.isJustPressed(MouseButton.LEFT)
    val isMouseUsed = clicked || mouse.delta.x != 0f || mouse.delta.y != 0f
    if (isMouseUsed) {
        controls.cursorX = mouse.worldPosition.x
        controls.cursorY = mouse.worldPosition.y
    }
    var x = input.keyboard.axis(Scancode.LEFT, Scancode.RIGHT) + input.keyboard.axis(Scancode.A, Scancode.D)
    var y = input.keyboard.axis(Scancode.UP, Scancode.DOWN) + input.keyboard.axis(Scancode.W, Scancode.S)
    var pressed = clicked || input.keyboard.isJustPressed(Scancode.SPACE) || input.keyboard.isJustPressed(Scancode.ENTER)
    val gamepads = input.gamepads
    for (index in gamepads.indices) {
        val gamepad = gamepads[index]
        x += gamepad.leftStick.x
        y += gamepad.leftStick.y
        if (gamepad.isDown(GamepadButton.DPAD_LEFT)) x -= 1f
        if (gamepad.isDown(GamepadButton.DPAD_RIGHT)) x += 1f
        if (gamepad.isDown(GamepadButton.DPAD_UP)) y -= 1f
        if (gamepad.isDown(GamepadButton.DPAD_DOWN)) y += 1f
        pressed = pressed || gamepad.isJustPressed(GamepadButton.SOUTH)
    }
    val isSteered = x != 0f || y != 0f
    if (isSteered) {
        val step = Tuning.CURSOR_SPEED * app.time.deltaSeconds
        controls.cursorX += x.coerceIn(-1f, 1f) * step
        controls.cursorY += y.coerceIn(-1f, 1f) * step
    }
    if (isMouseUsed || isSteered) keepSwatterInView(app, controls)
    if (pressed) controls.addSwat(controls.cursorX, controls.cursorY)
    readFingers(app, controls)
    if (controls.isSwatPressed) game.slapTimer = Tuning.SWAT_SLAP_SECONDS
}

/**
 * Adds a swat where each finger landed in this frame, except one on the pause button, and keeps the
 * swatter under the finger of the newest swat: there as it lands, and after it while it is dragged.
 */
private fun readFingers(app: App, controls: Controls) {
    val fingers = app.input.fingers
    for (index in fingers.indices) {
        val finger = fingers[index]
        if (!finger.isJustPressed || finger.isOnTouchGamepad) continue
        val position = finger.worldPosition
        controls.addSwat(position.x, position.y)
        controls.cursorX = position.x
        controls.cursorY = position.y
        controls.swatterFingerOrNull = finger
        keepSwatterInView(app, controls)
    }
    val finger = controls.swatterFingerOrNull ?: return
    if (!finger.isDown) {
        controls.swatterFingerOrNull = null
    } else if (finger.delta.x != 0f || finger.delta.y != 0f) {
        controls.cursorX = finger.worldPosition.x
        controls.cursorY = finger.worldPosition.y
        keepSwatterInView(app, controls)
    }
}

/**
 * Keeps the swatter's head inside what the screen shows, which on a screen of another shape than
 * the design size reaches past the world. Reading the area makes a new `Rect`, so this is called
 * only when the swatter moved.
 */
private fun keepSwatterInView(app: App, controls: Controls) {
    val area = app.window.visibleArea
    controls.cursorX = controls.cursorX.coerceIn(area.x, area.x + area.width)
    controls.cursorY = controls.cursorY.coerceIn(area.y, area.y + area.height)
}

/** Returns `true` while the player last used a finger, so the screens name no keys. */
fun isTouch(app: App): Boolean = app.input.lastUsedDevice == InputDevice.TOUCH

// Menu keys. Every check is for a press this frame, so holding a key does not run through screens.

/** Returns `true` if Escape, P or a gamepad's Start went down: pause during play, resume while paused. */
fun isPausePressed(input: Input): Boolean =
    input.keyboard.isJustPressed(Scancode.ESCAPE) || input.keyboard.isJustPressed(Scancode.P) ||
        input.gamepads.isJustPressed(GamepadButton.START)

/** Returns `true` if Escape went down: quit from the title screen, back to it from the end screen. */
fun isEscapePressed(input: Input): Boolean = input.keyboard.isJustPressed(Scancode.ESCAPE)

/** Returns `true` if a gamepad's Start went down, which starts and resumes like a swat does. */
fun isStartPressed(input: Input): Boolean = input.gamepads.isJustPressed(GamepadButton.START)

/**
 * Returns `true` if the play scene should pause: Escape, P, Start, the window losing the focus, or
 * the app not being the active one on a phone, which `app.isActive` reads in every frame, so a round
 * that starts under Control Center pauses too. The autopilot never pauses, so smoke runs play on in
 * the background.
 */
fun isPauseRequested(app: App): Boolean =
    !app.game.isAutopilot && (isPausePressed(app.input) || app.events.any<WindowFocusLost>() || !app.isActive)

/** App-level INPUT system: F11 switches between a window and fullscreen, on any screen. */
fun toggleFullscreen(app: App) {
    if (!app.input.keyboard.isJustPressed(Scancode.F11)) return
    val window = app.window
    window.mode = if (window.mode == WindowMode.FULLSCREEN) WindowMode.WINDOWED else WindowMode.FULLSCREEN
}
