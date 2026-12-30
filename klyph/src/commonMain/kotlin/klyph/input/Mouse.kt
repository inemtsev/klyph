package klyph.input

import klyph.math.Vec2
import klyph.platform.MouseButton
import klyph.render.Camera
import klyph.render.screenCenterX
import klyph.render.screenCenterY
import kotlin.math.cos
import kotlin.math.sin

/**
 * Holds the mouse's position, its movement and scrolling this frame, and which buttons are down,
 * read through [Input.mouse].
 *
 * Positions are in screen units, the unit `App.canvas` draws in: window points with (0, 0) at
 * the top-left corner of the window's client area, the unit of `Window.width`, or design units
 * from the design rectangle's corner when `AppConfig.designSize` is set. The position is (0, 0)
 * until the mouse first moves over the window.
 * On a touch screen the mouse follows a finger, as [Input.mouseEmulation] describes: the first
 * finger down holds [MouseButton.LEFT] and moves the mouse until it lifts, so mouse code works on
 * a phone. [fingerOrNull] tells which finger that is.
 * "Just pressed" is `true` for one frame after a button goes down, and "just released" for one
 * frame after it goes up; a click within one frame reads as both. Inside `Phase.FIXED_UPDATE`
 * they are `true` for one fixed step instead, as [isJustPressed] describes. When the window loses
 * focus every held button is released.
 *
 * [toString] gives the position and the number of buttons down, for example
 * `Mouse(position=Vec2(10.0, 20.0), down=1)`.
 *
 * Samples live in the sandbox because they need a display.
 */
public class Mouse internal constructor(clock: StepClock) {
    private val buttons = ButtonStates(MouseButton.COUNT, clock)

    /** Horizontal position in screen units, as of the last event. */
    internal var x = 0f
        private set

    /** Vertical position in screen units, as of the last event. */
    internal var y = 0f
        private set

    /** Whether an event has placed the mouse yet, as SDL tracks it to drop a first motion that moves nothing. */
    internal var hasPosition = false
        private set

    private var deltaX = 0f
    private var deltaY = 0f
    private var wheelX = 0f
    private var wheelY = 0f

    /**
     * The mouse's position in screen units, as of the last event of this frame. While a finger
     * drives the mouse it is that finger's position; once the finger lifts it keeps its last value
     * until the next finger comes down or a real mouse moves.
     */
    public var position: Vec2 = Vec2.ZERO
        private set

    /**
     * How far the mouse moved this frame in screen units, the sum of every movement reported this
     * frame. Positive x is to the right and positive y is down. It is zero in a frame without
     * movement.
     */
    public var delta: Vec2 = Vec2.ZERO
        private set

    /**
     * How far the wheel or touchpad scrolled this frame, the sum of every scroll reported this frame.
     * Positive x scrolls right and positive y scrolls up, the wheel rolled away from the user, on
     * every system. One notch of a wheel is usually 1; touchpads report fractions. It is zero in a
     * frame without scrolling.
     */
    public var wheel: Vec2 = Vec2.ZERO
        private set

    /**
     * The world point under the mouse, [position] seen through `App.camera` as the camera stood at
     * the start of this frame's `Phase.INPUT`, `Camera.offsetX` and `offsetY` included, so during a
     * shake it is the point the cursor is over on screen. The offsets keep their value from frame to
     * frame until the game changes them or a scene transition sets them to 0.
     *
     * A system that moves the camera later in the frame, such as a camera that follows the player
     * in `Phase.LATE_UPDATE`, makes this value one frame behind the picture. A game that needs the
     * point under the camera as it is now calls `camera.screenToWorld(mouse.position)`; both are in
     * screen units, so no pixel density is involved.
     */
    public var worldPosition: Vec2 = Vec2.ZERO
        private set

    /**
     * The finger that drives the mouse, as [Input.mouseEmulation] describes, or `null` while none
     * does, as with a real mouse. It still names the finger after it lifts, while the release of
     * [MouseButton.LEFT] it made is being seen: until both a frame and a fixed step have seen it,
     * as for the finger's place in [Input.fingers]. So a system that reads
     * `isJustReleased(MouseButton.LEFT)` can ask `fingerOrNull?.isCancelled` whether the player
     * lifted the finger on purpose. A new finger that comes down and takes the mouse replaces it at
     * once, and a left press of a real mouse or a pen sets it to `null`, since that click is no
     * finger's.
     */
    public var fingerOrNull: Finger? = null
        internal set

    /** Returns `true` while [button] is held down. */
    public fun isDown(button: MouseButton): Boolean = buttons.isDown(button.index)

    /**
     * Returns `true` if [button] went down this frame.
     *
     * Inside `Phase.FIXED_UPDATE` it answers for fixed steps instead of frames: it is `true` in the
     * first step after the button went down, and in no other, even when frames ran no step in
     * between or a frame runs several steps. A button pressed and released before the step reads as
     * both just pressed and just released in it.
     */
    public fun isJustPressed(button: MouseButton): Boolean = buttons.isJustPressed(button.index)

    /**
     * Returns `true` if [button] went up this frame.
     *
     * Inside `Phase.FIXED_UPDATE` it answers for fixed steps instead of frames: it is `true` in the
     * first step after the button went up, and in no other, even when frames ran no step in between
     * or a frame runs several steps. A button pressed and released before the step reads as both
     * just pressed and just released in it.
     */
    public fun isJustReleased(button: MouseButton): Boolean = buttons.isJustReleased(button.index)

    internal fun beginFrame() {
        buttons.clearEdges()
        deltaX = 0f
        deltaY = 0f
        wheelX = 0f
        wheelY = 0f
    }

    internal fun moveTo(x: Float, y: Float) {
        this.x = x
        this.y = y
        hasPosition = true
    }

    internal fun move(x: Float, y: Float, dx: Float, dy: Float) {
        moveTo(x, y)
        deltaX += dx
        deltaY += dy
    }

    internal fun scroll(dx: Float, dy: Float) {
        wheelX += dx
        wheelY += dy
    }

    internal fun press(button: MouseButton) = buttons.press(button.index)

    internal fun release(button: MouseButton) = buttons.release(button.index)

    internal val downCount: Int get() = buttons.downCount

    internal fun releaseAll() = buttons.releaseAll()

    /**
     * Publishes this frame's position, delta and wheel as [Vec2] values, reusing the previous ones
     * when they did not change, and computes [worldPosition] through [camera], whose screen
     * coordinates are screen units like the mouse's.
     */
    internal fun endFrame(camera: Camera) {
        if (position.x != x || position.y != y) position = Vec2(x, y)
        delta = vectorOf(delta, deltaX, deltaY)
        wheel = vectorOf(wheel, wheelX, wheelY)
        worldPosition = vectorOf(worldPosition, camera.worldXOf(x, y), camera.worldYOf(x, y))
    }

    override fun toString(): String = "Mouse(position=$position, down=${buttons.downCount})"

    /** Returns [previous] if it already holds ([x], [y]), [Vec2.ZERO] for zero, or a new vector. */
    private fun vectorOf(previous: Vec2, x: Float, y: Float): Vec2 = when {
        previous.x == x && previous.y == y -> previous
        x == 0f && y == 0f -> Vec2.ZERO
        else -> Vec2(x, y)
    }
}

/**
 * Names whether the first finger on a touch screen also drives [Input.mouse], set through
 * `AppConfig.mouseEmulation` and changed at run time through [Input.mouseEmulation].
 */
public enum class MouseEmulation {
    /**
     * The first finger that touches the screen while no finger drives the mouse holds
     * [MouseButton.LEFT] and moves the mouse, with the usual mouse events, until it lifts, which
     * releases the button; a cancelled touch releases it too. Fingers that touch meanwhile never
     * move the mouse, and none takes over when the first lifts: the mouse follows the next finger
     * that touches. Code written for the mouse, such as a click or a drag, works on a phone.
     *
     * The events follow SDL's own emulation. The touch first places the mouse at the finger, kept
     * inside the window, with a `MouseMoved` whose `dx` and `dy` are 0 (none when the mouse is
     * there already), and then presses the button; every move of the finger moves the mouse; the
     * lift releases the button where the mouse is, with no move to the point of the lift, and the
     * mouse keeps that place. A touch counts clicks as a mouse button
     * does: one that comes within 500 ms of the previous touch and no more than 32 points from it
     * on either axis continues the count, so a double tap gives `clicks = 2`, and any other starts
     * it again at 1. Unlike SDL's, the count also starts again after a cancelled touch and after
     * the window loses focus, so the first tap after an interruption is never a double click.
     *
     * A real mouse or a pen, which SDL turns into the mouse, shares the left button with the
     * finger: a real left press while no finger drives the mouse sets [Mouse.fingerOrNull] to
     * `null`, and a finger whose button a real release has let go of releases nothing as it lifts.
     */
    FIRST_FINGER,

    /** No finger drives the mouse; a game that reads [Input.fingers] alone sets it, so a tap is not also a click. */
    NONE,
}

/** Returns the world x of the screen point ([x], [y]) in screen units, as [Mouse.worldPosition] computes it, offsets included. */
internal fun Camera.worldXOf(x: Float, y: Float): Float {
    val vx = (x - screenCenterX) / zoom
    val vy = (y - screenCenterY) / zoom
    return if (rotation == 0f) this.x + offsetX + vx else this.x + offsetX + cos(rotation) * vx - sin(rotation) * vy
}

/** Returns the world y of the screen point ([x], [y]) in screen units, as [Mouse.worldPosition] computes it, offsets included. */
internal fun Camera.worldYOf(x: Float, y: Float): Float {
    val vx = (x - screenCenterX) / zoom
    val vy = (y - screenCenterY) / zoom
    return if (rotation == 0f) this.y + offsetY + vy else this.y + offsetY + sin(rotation) * vx + cos(rotation) * vy
}
