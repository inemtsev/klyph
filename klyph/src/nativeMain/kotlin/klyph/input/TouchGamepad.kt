package klyph.input

import klyph.event.Events
import klyph.event.GamepadButtonPressed
import klyph.event.GamepadButtonReleased
import klyph.event.GamepadConnected
import klyph.event.GamepadDisconnected
import klyph.platform.GamepadAxis
import klyph.platform.GamepadButton
import klyph.platform.GamepadId
import klyph.render.ScreenMapping

/**
 * The on-screen gamepad of `addTouchGamepad`: it decides when the declared pad is shown, takes the
 * fingers that touch its controls and feeds what they do into a [Gamepad] of its own, which is
 * first in [connected], `Input.gamepads`, while the pad is shown, so every edge and the dead zone
 * work as for a real controller, through the same `ButtonStates` and [clock].
 *
 * The declaration that applies is [sceneSpec], the top scene's, or else [appSpec], the app's. The
 * pad is shown while one applies and `Input.lastUsedDevice` is `InputDevice.TOUCH`, which [declare]
 * decides before the frame's events and [update] again after them. Showing connects a new [Gamepad]
 * with a new id and publishes `GamepadConnected`; hiding releases everything, publishes
 * `GamepadDisconnected` and disconnects it, as a real pad's unplugging does. A finger that touches
 * while the pad is hidden, even the finger that brings it back, is the game's.
 *
 * [take] sees every finger as it touches, in the order of the platform's events, and keeps the
 * ones that land on a control away from the mouse: a button is pressed at once, a stick's base
 * jumps under the thumb, and a control whose finger lifted or slid off it earlier in the same
 * events is free for it. [update] then follows the fingers it holds: a button is released when its
 * finger lifts or leaves it, a stick follows its thumb up to its travel and goes home when the
 * thumb lifts. When the declaration that applies changes, as at a scene change, or the area the
 * controls are laid out in changes, as when a phone turns, every control is released and the
 * fingers that held them hold nothing until they lift.
 *
 * Everything is laid out in window points through [screen], so the controls keep their physical
 * size whatever the design size. Nothing here allocates while the pad is shown and the fingers move,
 * except the events a press and a release publish, as a real pad's do.
 */
internal class TouchGamepad(
    private val clock: StepClock,
    private val events: Events,
    private val connected: MutableList<Gamepad>,
    /** The app's mapping onto screen units, through which the pad lays itself out in window points. */
    val screen: ScreenMapping,
) {
    /** The app's declaration, from `App.addTouchGamepad`, used whenever the top scene has none. */
    var appSpec: TouchGamepadSpec? = null

    /** The top scene's declaration, which [declare] sets before each frame's events. */
    var sceneSpec: TouchGamepadSpec? = null
        private set

    /**
     * Called once each time one of the pad's buttons goes down, from inside the input intake, after
     * `Input.lastUsedDevice` reads `TOUCH` for the finger that presses it. The app sets it to its
     * haptic tap with `Haptics.tapOnPressesOf`. It takes no button, since a value class passed to a
     * function type is boxed.
     */
    var onButtonPressed: () -> Unit = NO_TICK

    /** The dead zone a new gamepad starts with, kept equal to `Input.deadZone` by [Input]. */
    var deadZone: Float = 0f

    /** The declaration in use: what [update] last found to apply. */
    var spec: TouchGamepadSpec? = null
        private set

    /** The gamepad the pad feeds while it is shown, or `null` while it is hidden. */
    var gamepadOrNull: Gamepad? = null
        private set

    /** `true` while the pad is shown, and listed in `Input.gamepads`. */
    val isShown: Boolean get() = gamepadOrNull != null

    /** Where the controls of [spec] are, in window points. */
    val layout: TouchGamepadLayout = TouchGamepadLayout()

    /** Counts the layouts made, so what is drawn can keep what it measured for one. */
    var layoutCount: Int = 0
        private set

    /** The left stick's thumb and where its base is, and the right's. */
    val left: StickHold = StickHold(GamepadAxis.LEFT_X, GamepadAxis.LEFT_Y)
    val right: StickHold = StickHold(GamepadAxis.RIGHT_X, GamepadAxis.RIGHT_Y)

    /** The finger holding each button of [spec], by its index there, or `null`. */
    private var buttonFingers = arrayOfNulls<Finger>(0)

    private var nextId = UInt.MAX_VALUE

    // What the layout was made for: the declaration, the mapping's version and the area.
    private var layoutSpec: TouchGamepadSpec? = null
    private var layoutVersion = -1
    private val area = PadArea()

    /** Returns `true` while the button at [index] in [spec] is held by a finger. */
    fun isHeld(index: Int): Boolean = index < buttonFingers.size && buttonFingers[index] != null

    /**
     * Takes [finger], which has just touched, when the pad is shown and the finger lands on one of
     * its controls, and returns `true` if it did, so the finger is kept from the mouse. A finger on
     * a button presses it, unless another finger still holds it, and is kept either way; a finger
     * in a stick's half, outside the buttons, takes that stick unless another finger still holds
     * it. A control whose finger lifted or slid off it earlier in this frame's events counts as
     * free: it is let go first, so that and a touch in one frame read as a release and a press, as
     * on a real pad. Only a button can be slid off; a stick follows its thumb anywhere. Any other
     * finger is left to the game.
     */
    fun take(finger: Finger): Boolean {
        val gamepad = gamepadOrNull
        val spec = spec
        if (gamepad == null || spec == null || !refreshLayout(spec)) return false
        val x = screen.pointXOf(finger.x)
        val y = screen.pointYOf(finger.y)
        val index = layout.buttonAt(spec, x, y)
        if (index >= 0) {
            val holder = buttonFingers[index]
            val button = spec.buttons[index].button
            if (holder != null && !holdsButton(holder, index)) {
                buttonFingers[index] = null
                events.release(gamepad, button)
            }
            if (buttonFingers[index] == null) {
                buttonFingers[index] = finger
                if (events.press(gamepad, button)) onButtonPressed()
            }
        }
        return index >= 0 || takeStick(gamepad, spec, finger, x, y)
    }

    /**
     * Gives [finger] the stick of the half ([x], [y]) is in, when [spec] has it and no finger that is
     * still down holds it, and returns whether it did.
     */
    private fun takeStick(gamepad: Gamepad, spec: TouchGamepadSpec, finger: Finger, x: Float, y: Float): Boolean {
        val stick = when {
            x < layout.splitX -> if (spec.hasLeftStick) left else null
            else -> if (spec.hasRightStick) right else null
        }
        val holder = stick?.finger
        if (holder != null && !holder.isDown) stick.letGo(gamepad)
        val isFree = stick != null && stick.finger == null
        if (isFree) {
            val place = if (stick === left) layout.leftStick else layout.rightStick
            stick.grab(finger, x, y, place.baseRadius, layout)
        }
        return isFree
    }

    /**
     * Hands the pad the top scene's declaration, [sceneSpec], before the frame's events, and
     * applies it at once, with [lastUsedDevice] as the last frame left it, so the frame's touches
     * are judged by the controls of the scene now on top.
     */
    fun declare(sceneSpec: TouchGamepadSpec?, lastUsedDevice: InputDevice) {
        this.sceneSpec = sceneSpec
        update(lastUsedDevice)
    }

    /**
     * Applies the frame's input to the pad, once all of its events are in: changes the declaration
     * in use when another one applies, shows or hides the pad for [lastUsedDevice], and follows the
     * fingers it holds.
     */
    fun update(lastUsedDevice: InputDevice) {
        val wanted = sceneSpec ?: appSpec
        if (wanted !== spec) {
            releaseAll()
            spec = wanted
            if (buttonFingers.size < (wanted?.buttons?.size ?: 0)) buttonFingers = arrayOfNulls(wanted!!.buttons.size)
        }
        val shouldShow = wanted != null && lastUsedDevice == InputDevice.TOUCH
        if (shouldShow && gamepadOrNull == null) connect()
        if (!shouldShow && gamepadOrNull != null) disconnect()
        val gamepad = gamepadOrNull
        val spec = spec
        if (gamepad != null && spec != null && refreshLayout(spec)) follow(gamepad, spec)
    }

    /** Releases every control the pad holds, publishing a release for each button that was down. */
    fun releaseAll() {
        val gamepad = gamepadOrNull
        val spec = spec
        for (i in buttonFingers.indices) {
            if (buttonFingers[i] == null) continue
            buttonFingers[i] = null
            if (gamepad != null && spec != null && i < spec.buttons.size) events.release(gamepad, spec.buttons[i].button)
        }
        left.letGo(gamepad)
        right.letGo(gamepad)
    }

    private fun follow(gamepad: Gamepad, spec: TouchGamepadSpec) {
        for (i in 0 until spec.buttons.size) {
            val finger = buttonFingers[i] ?: continue
            if (!holdsButton(finger, i)) {
                buttonFingers[i] = null
                events.release(gamepad, spec.buttons[i].button)
            }
        }
        left.follow(gamepad, this)
        right.follow(gamepad, this)
    }

    private fun connect() {
        val gamepad = Gamepad(GamepadId(nextId), NAME, deadZone, clock)
        nextId--
        gamepadOrNull = gamepad
        // First in the list: it is shown only while touch is what the player uses, so a game that
        // reads the first pad reads it, even with a controller connected.
        connected.add(0, gamepad)
        events.publish(GamepadConnected(gamepad.id, gamepad.name))
    }

    private fun disconnect() {
        val gamepad = gamepadOrNull ?: return
        releaseAll()
        gamepadOrNull = null
        connected.remove(gamepad)
        gamepad.disconnect()
        events.publish(GamepadDisconnected(gamepad.id))
    }

    /**
     * Lays [spec] out again when it, or the area it is laid out in, changed since the last layout,
     * releasing every control first, and returns whether there is an area to lay out in.
     */
    private fun refreshLayout(spec: TouchGamepadSpec): Boolean {
        if (spec !== layoutSpec || screen.version != layoutVersion) {
            layoutVersion = screen.version
            val isMoved = area.measure(screen)
            if (spec !== layoutSpec || isMoved) {
                if (layoutSpec != null) releaseAll()
                layoutSpec = spec
                layout.place(spec, area.left, area.top, area.right, area.bottom)
                layoutCount++
            }
        }
        return layout.hasArea
    }

    override fun toString(): String = "TouchGamepad(isShown=$isShown, spec=$spec)"

    companion object {
        /** The name the pad's gamepad reports, as `Gamepad.name` and `GamepadConnected.name`. */
        const val NAME: String = "klyph touch gamepad"

        private val NO_TICK: () -> Unit = {}
    }
}

/**
 * A stick of the touch gamepad while a thumb holds it: the [finger], where it touched, which is
 * where the base is drawn, and the knob's offset from there, at most the stick's travel, all in
 * window points. Feeds the gamepad's [axisX] and [axisY].
 */
internal class StickHold(private val axisX: GamepadAxis, private val axisY: GamepadAxis) {
    /** The thumb holding the stick, or `null` while it rests at home. */
    var finger: Finger? = null
        private set

    /** Where the base is while [finger] holds the stick. */
    var baseX: Float = 0f
        private set
    var baseY: Float = 0f
        private set

    /** The knob's offset from the base, at most the travel long. */
    var knobX: Float = 0f
        private set
    var knobY: Float = 0f
        private set

    /**
     * Holds the stick with [finger], which touched at ([x], [y]) in window points. The base goes
     * there, moved inside [layout]'s area by as much as it takes for the whole ring of [radius] to
     * be in it, so the thumb reaches full tilt every way; the knob starts under the thumb.
     */
    fun grab(finger: Finger, x: Float, y: Float, radius: Float, layout: TouchGamepadLayout) {
        this.finger = finger
        baseX = clampInto(x, layout.left + radius, layout.right - radius)
        baseY = clampInto(y, layout.top + radius, layout.bottom - radius)
        knobX = x - baseX
        knobY = y - baseY
    }

    /** Lets the stick go home, centering its axes on [gamepad] when there is one. */
    fun letGo(gamepad: Gamepad?) {
        if (finger == null) return
        finger = null
        knobX = 0f
        knobY = 0f
        if (gamepad != null) {
            setAxis(gamepad, axisX, 0f)
            setAxis(gamepad, axisY, 0f)
        }
    }

    /**
     * Moves the knob after the thumb, up to [pad]'s travel for this stick, and the axes with it, or
     * lets the stick go when the thumb has lifted.
     */
    fun follow(gamepad: Gamepad, pad: TouchGamepad) {
        val finger = finger ?: return
        if (!finger.isDown) {
            letGo(gamepad)
            return
        }
        val place = if (axisX.index == GamepadAxis.LEFT_X.index) pad.layout.leftStick else pad.layout.rightStick
        val travel = place.travel
        var dx = pad.screen.pointXOf(finger.x) - baseX
        var dy = pad.screen.pointYOf(finger.y) - baseY
        val length = lengthOf(dx, dy)
        if (length > travel) {
            dx *= travel / length
            dy *= travel / length
        }
        knobX = dx
        knobY = dy
        setAxis(gamepad, axisX, dx / travel)
        setAxis(gamepad, axisY, dy / travel)
    }

    private fun setAxis(gamepad: Gamepad, axis: GamepadAxis, value: Float) {
        if (gamepad.axis(axis) != value) gamepad.moveAxis(axis, value)
    }

    override fun toString(): String = "StickHold(isHeld=${finger != null}, base=($baseX, $baseY), knob=($knobX, $knobY))"
}

/**
 * The area the touch gamepad is laid out in, in window points: the safe area, and with a design
 * size the part of it inside the visible area, since only that shows anything.
 */
private class PadArea {
    var left = Float.NaN
        private set
    var top = Float.NaN
        private set
    var right = Float.NaN
        private set
    var bottom = Float.NaN
        private set

    /** Measures the area again from [screen] and returns `true` if it moved. */
    fun measure(screen: ScreenMapping): Boolean {
        val visible = screen.visibleArea
        val isClipped = screen.designSize != null
        val l = if (isClipped) maxOf(screen.safeLeft, screen.pointXOf(visible.x)) else screen.safeLeft
        val t = if (isClipped) maxOf(screen.safeTop, screen.pointYOf(visible.y)) else screen.safeTop
        val r = if (isClipped) minOf(screen.safeRight, screen.pointXOf(visible.x + visible.width)) else screen.safeRight
        val b = if (isClipped) minOf(screen.safeBottom, screen.pointYOf(visible.y + visible.height)) else screen.safeBottom
        val isMoved = l != left || t != top || r != right || b != bottom
        left = l
        top = t
        right = r
        bottom = b
        return isMoved
    }

    override fun toString(): String = "PadArea($left, $top, $right, $bottom)"
}

/** Returns the window x in points of the screen x [screenX], as fingers report it. */
internal fun ScreenMapping.pointXOf(screenX: Float): Float = (screenX - offsetX) / scaleX

/** Returns the window y in points of the screen y [screenY], as fingers report it. */
internal fun ScreenMapping.pointYOf(screenY: Float): Float = (screenY - offsetY) / scaleY

/** Returns `true` while [finger], which pressed the button at [index] in the declaration in use, is down and still on it. */
private fun TouchGamepad.holdsButton(finger: Finger, index: Int): Boolean =
    finger.isDown && layout.isOnButton(index, screen.pointXOf(finger.x), screen.pointYOf(finger.y))

/**
 * Presses [button] on the touch gamepad's [gamepad] and publishes it, unless it is down already,
 * and returns `true` if it did.
 */
private fun Events.press(gamepad: Gamepad, button: GamepadButton): Boolean {
    if (gamepad.isDown(button)) return false
    gamepad.press(button)
    publish(GamepadButtonPressed(gamepad.id, button))
    return true
}

/** Releases [button] on the touch gamepad's [gamepad] and publishes it, when it is down. */
private fun Events.release(gamepad: Gamepad, button: GamepadButton) {
    // After a focus loss the gamepad has released everything itself, and publishes nothing, as a real pad does.
    if (!gamepad.isDown(button)) return
    gamepad.release(button)
    publish(GamepadButtonReleased(gamepad.id, button))
}

/** Returns [value] moved into [min]..[max], or the middle of the two when the range is empty. */
private fun clampInto(value: Float, min: Float, max: Float): Float =
    if (min > max) (min + max) * 0.5f else value.coerceIn(min, max)
