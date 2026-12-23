package klyph.sandbox

import klyph.app.App
import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.addTouchGamepad
import klyph.app.deltaSeconds
import klyph.app.runApp
import klyph.app.safeArea
import klyph.event.FingerPressed
import klyph.event.GamepadButtonPressed
import klyph.event.GamepadButtonReleased
import klyph.event.GamepadConnected
import klyph.event.GamepadDisconnected
import klyph.event.KeyPressed
import klyph.event.MouseButtonPressed
import klyph.event.WindowSafeAreaChanged
import klyph.math.Vec2
import klyph.platform.Color
import klyph.platform.GamepadButton
import klyph.platform.KeyCode
import klyph.render.DrawSpace
import klyph.text.TextAlign
import kotlin.math.roundToInt

private val PAD_BACKGROUND = Color(red = 0.12f, green = 0.16f, blue = 0.22f)
private val MARKER_COLOR = Color(red = 1f, green = 0.6f, blue = 0.2f)
private val AIM_COLOR = Color(red = 0.4f, green = 0.9f, blue = 1f)
private val JUMP_COLOR = Color(red = 0.4f, green = 1f, blue = 0.5f)
private val FINGER_COLOR = Color(red = 1f, green = 0.85f, blue = 0.2f, alpha = 0.8f)

/** How fast the left stick moves the marker at full tilt, in screen units a second. */
private const val MARKER_SPEED = 240f

/**
 * Runs the touch gamepad scene with [config], the check of `addTouchGamepad`: the app declares two
 * sticks, SOUTH labelled `JUMP` and START. The left stick moves an orange square, the right stick
 * points a cyan line out of it, SOUTH turns the square green while held and START counts its
 * presses. The top lines name the last used device, the gamepads listed and each one's sticks, all
 * inside the safe area. It prints a line for every gamepad button press and release, connection
 * and disconnection, and every finger press and click, so a run shows that a thumb on a control
 * makes no click. `KLYPH_TOUCH=1` shows the pad on a desktop, where the mouse is one finger; a key
 * press hides it and a click brings it back. With `KLYPH_DESIGN` the scene has that design size, to
 * check that the pad keeps its size in points. Escape quits.
 */
internal fun runTouchPadScene(config: AppConfig) {
    runApp(config) {
        clearColor = PAD_BACKGROUND
        addTouchGamepad {
            leftStick()
            rightStick()
            button(GamepadButton.SOUTH, label = "JUMP")
            button(GamepadButton.START)
        }
        var markerX = Float.NaN
        var markerY = Float.NaN
        var startPresses = 0
        addSystem(Phase.STARTUP) { app ->
            val visible = app.window.safeArea
            markerX = visible.x + visible.width / 2
            markerY = visible.y + visible.height / 2
            println("Touch pad scene: safe area ${app.window.safeArea}, last used ${app.input.lastUsedDevice}.")
        }
        addSystem(Phase.INPUT) { app ->
            app.events.forEach<KeyPressed> { if (it.key == KeyCode.ESCAPE) app.quit() }
            app.events.forEach<GamepadConnected> { println("Connected: $it, ${app.input}.") }
            app.events.forEach<GamepadDisconnected> { println("Disconnected: $it, ${app.input}.") }
            app.events.forEach<GamepadButtonPressed> { event ->
                val pad = app.input.gamepadOrNull(event.id)
                println("Pressed ${nameOf(event.button)} on ${pad?.name}, left ${pad?.leftStick}, right ${pad?.rightStick}.")
                if (event.button == GamepadButton.START) startPresses++
            }
            app.events.forEach<GamepadButtonReleased> { println("Released ${nameOf(it.button)}.") }
            app.events.forEach<FingerPressed> { println("Finger pressed at (${it.x}, ${it.y}), last used ${app.input.lastUsedDevice}.") }
            app.events.forEach<MouseButtonPressed> { println("Mouse ${it.button} pressed at (${it.x}, ${it.y}).") }
            app.events.forEach<WindowSafeAreaChanged> { println("Safe area: ${it.safeArea}.") }
        }
        addSystem(Phase.UPDATE) { app ->
            val safe = app.window.safeArea
            for (pad in app.input.gamepads) {
                markerX += pad.leftStick.x * MARKER_SPEED * app.time.deltaSeconds
                markerY += pad.leftStick.y * MARKER_SPEED * app.time.deltaSeconds
            }
            markerX = markerX.coerceIn(safe.x, safe.x + safe.width)
            markerY = markerY.coerceIn(safe.y, safe.y + safe.height)
        }
        addSystem(Phase.RENDER) { app -> drawTouchPadScene(app, markerX, markerY, startPresses) }
    }
}

private fun drawTouchPadScene(app: App, markerX: Float, markerY: Float, startPresses: Int) {
    val canvas = app.canvas
    val font = app.assets.defaultFont
    val safe = app.window.safeArea
    val pads = app.input.gamepads
    val isJumping = pads.any { it.isDown(GamepadButton.SOUTH) }
    canvas.drawRect(x = markerX - 16f, y = markerY - 16f, width = 32f, height = 32f, color = if (isJumping) JUMP_COLOR else MARKER_COLOR)
    val aim = pads.firstOrNull { it.rightStick != Vec2.ZERO }?.rightStick
    if (aim != null) {
        for (i in 1..8) {
            val reach = i * 8f
            canvas.drawRect(x = markerX + aim.x * reach - 2f, y = markerY + aim.y * reach - 2f, width = 4f, height = 4f, color = AIM_COLOR)
        }
    }
    val lines = buildString {
        append("last used ").append(app.input.lastUsedDevice).append(", ").append(pads.size).append(" pads, START ").append(startPresses)
        for (pad in pads) {
            append('\n').append(pad.name)
            append("\nL ").append(textOf(pad.leftStick)).append(" R ").append(textOf(pad.rightStick))
        }
    }
    // Under the START button, which sits 24 points in from the top right.
    canvas.drawText(font, lines, x = safe.x + safe.width / 2, y = safe.y + 80f, scale = 1.5f, align = TextAlign.CENTER)
    // A dot under every finger, as in the main scene, to see which ones the pad took.
    val fingers = app.input.fingers
    if (fingers.isEmpty()) return
    val disc = app.assets.disc(24)
    for (finger in fingers) {
        if (!finger.isDown) continue
        canvas.drawSprite(disc, x = finger.position.x, y = finger.position.y, color = FINGER_COLOR, space = DrawSpace.SCREEN)
    }
}

/** Returns [stick] with two decimals, as `(0.41, -1.00)`. */
private fun textOf(stick: Vec2): String = "(${twoDecimals(stick.x)}, ${twoDecimals(stick.y)})"

private fun twoDecimals(value: Float): String {
    val hundredths = (value * 100f).roundToInt()
    val sign = if (hundredths < 0) "-" else ""
    val magnitude = kotlin.math.abs(hundredths)
    return "$sign${magnitude / 100}.${(magnitude % 100).toString().padStart(2, '0')}"
}

/** Returns the name of [button] for the lines the scene prints. */
private fun nameOf(button: GamepadButton): String = when (button) {
    GamepadButton.SOUTH -> "SOUTH"
    GamepadButton.START -> "START"
    else -> button.toString()
}
