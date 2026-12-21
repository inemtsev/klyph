package klyph.input

import klyph.event.Events
import klyph.event.MouseButtonPressed
import klyph.event.MouseButtonReleased
import klyph.event.MouseMoved
import klyph.platform.MouseButton
import klyph.render.ScreenMapping
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Drives [mouse] with a finger as [MouseEmulation.FIRST_FINGER] describes and SDL's own emulation
 * did: the finger that takes it places the mouse inside the window and holds its left button, its
 * moves move the mouse, and its lift releases the button where the mouse is. It also counts the
 * clicks of those touches. [Input] decides which finger takes the mouse and publishes the finger
 * events; this publishes the mouse events into [events].
 */
internal class EmulatedMouse(
    private val mouse: Mouse,
    private val events: Events,
    /** The window's edges in screen units, which the mouse is kept inside, and the size of a point in them. */
    private val screen: ScreenMapping,
) {
    /** The finger down that drives the mouse now, or `null`. [Mouse.fingerOrNull] names it too and keeps naming it after the lift. */
    var driverOrNull: Finger? = null
        private set

    /** Clicks counted so far by the touches that drove the mouse, 0 before the first and after a reset. */
    private var tapCount = 0

    /** When the last touch that drove the mouse came down, by the platform's clock. */
    private var lastTapTime = Duration.ZERO

    /** Where in screen units the mouse was put by the last touch that drove it. */
    private var lastTapX = 0f
    private var lastTapY = 0f

    /**
     * Makes [finger], which has just touched at [timestamp], drive the mouse: the mouse is placed
     * at the finger, kept inside the window, with a [MouseMoved] that moves it by nothing, and then
     * its left button goes down, counting clicks as a mouse does.
     */
    fun take(finger: Finger, timestamp: Duration) {
        driverOrNull = finger
        mouse.fingerOrNull = finger
        val x = windowXOf(finger.x)
        val y = windowYOf(finger.y)
        // SDL drops a motion that leaves the mouse where it was.
        if (!mouse.hasPosition || x != mouse.x || y != mouse.y) {
            mouse.moveTo(x, y)
            events.publish(MouseMoved(x = x, y = y, dx = 0f, dy = 0f))
        }
        val elapsed = timestamp - lastTapTime
        // The distance is SDL's in points, whatever the screen units.
        val isNextClick = tapCount > 0 && elapsed >= Duration.ZERO && elapsed < DOUBLE_CLICK_TIME &&
            abs(x - lastTapX) <= DOUBLE_CLICK_DISTANCE * screen.scaleX && abs(y - lastTapY) <= DOUBLE_CLICK_DISTANCE * screen.scaleY
        tapCount = if (isNextClick) minOf(tapCount + 1, MAX_CLICKS) else 1
        lastTapTime = timestamp
        lastTapX = x
        lastTapY = y
        mouse.press(MouseButton.LEFT)
        events.publish(MouseButtonPressed(MouseButton.LEFT, x = x, y = y, clicks = tapCount))
    }

    /**
     * Moves the mouse with [finger], which has moved to ([x], [y]), when it drives the mouse: kept
     * inside the window and moved by the change of its own position, as SDL's.
     */
    fun follow(finger: Finger, x: Float, y: Float) {
        if (finger !== driverOrNull) return
        val mouseX = windowXOf(x)
        val mouseY = windowYOf(y)
        val dx = mouseX - mouse.x
        val dy = mouseY - mouse.y
        if (dx != 0f || dy != 0f) {
            mouse.move(mouseX, mouseY, dx, dy)
            events.publish(MouseMoved(x = mouseX, y = mouseY, dx = dx, dy = dy))
        }
    }

    /**
     * Lets go of the mouse when [finger], which has just lifted, drives it: releases the left button
     * where the mouse is, with no move to the lift, unless a real mouse or pen released it already.
     * A cancelled touch also starts the click count again.
     */
    fun release(finger: Finger, cancelled: Boolean) {
        if (finger !== driverOrNull) return
        driverOrNull = null
        if (cancelled) resetClicks()
        if (mouse.isDown(MouseButton.LEFT)) {
            mouse.release(MouseButton.LEFT)
            events.publish(MouseButtonReleased(MouseButton.LEFT, x = mouse.x, y = mouse.y))
        }
    }

    /**
     * Notes that a real mouse or a pen pressed [button]: a left press while no finger drives the
     * mouse is not a finger's, so [Mouse.fingerOrNull] stops naming a finger that lifted.
     */
    fun notePress(button: MouseButton) {
        if (button == MouseButton.LEFT && driverOrNull == null) mouse.fingerOrNull = null
    }

    /**
     * Starts the click count again, so the next touch is a first click. SDL keeps the count across
     * a cancelled touch and a focus loss; klyph does not, so a tap after an interruption is never a
     * double click.
     */
    fun resetClicks() {
        tapCount = 0
    }

    /**
     * Converts where the last touch put the mouse, held in screen units of a mapping with
     * [scaleX], [scaleY], [offsetX] and [offsetY], into the current units of [screen], as [Input]
     * converts the positions it holds, so a double tap across a resize compares two positions in
     * the same units.
     */
    fun followScreen(scaleX: Float, scaleY: Float, offsetX: Float, offsetY: Float) {
        lastTapX = screen.xOf((lastTapX - offsetX) / scaleX)
        lastTapY = screen.yOf((lastTapY - offsetY) / scaleY)
    }

    /** Stops naming the lifted finger in [Mouse.fingerOrNull] once a frame and a fixed step have seen its release. */
    fun beginFrame() {
        if (mouse.fingerOrNull?.isLiftSeen == true) mouse.fingerOrNull = null
    }

    /** Returns [x] kept inside the window, from its left edge to its right edge less one point, as SDL keeps its touch mouse. */
    private fun windowXOf(x: Float): Float = min(max(x, screen.windowLeft), screen.windowRight)

    /** Returns [y] kept inside the window, from its top edge to its bottom edge less one point, as SDL keeps its touch mouse. */
    private fun windowYOf(y: Float): Float = min(max(y, screen.windowTop), screen.windowBottom)

    override fun toString(): String = "EmulatedMouse(driver=$driverOrNull, clicks=$tapCount)"

    private companion object {
        /** SDL's default double-click time: a press within it of the previous one may continue the count. */
        val DOUBLE_CLICK_TIME = 500.milliseconds

        /** SDL's default double-click radius in points, on either axis. */
        const val DOUBLE_CLICK_DISTANCE = 32f

        /** The highest click count, as SDL's. */
        const val MAX_CLICKS = 255
    }
}
