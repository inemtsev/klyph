package klyph.platform

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import sdl3.SDL_EVENT_FINGER_CANCELED
import sdl3.SDL_EVENT_FINGER_DOWN
import sdl3.SDL_EVENT_FINGER_MOTION
import sdl3.SDL_EVENT_FINGER_UP
import sdl3.SDL_EVENT_MOUSE_BUTTON_DOWN
import sdl3.SDL_EVENT_MOUSE_BUTTON_UP
import sdl3.SDL_EVENT_MOUSE_MOTION
import sdl3.SDL_EVENT_MOUSE_WHEEL
import sdl3.SDL_Event
import sdl3.SDL_GetTouchDeviceType
import sdl3.SDL_GetWindowFromID
import sdl3.SDL_GetWindowSize
import sdl3.SDL_TOUCH_DEVICE_DIRECT

/**
 * Identifies one finger on a screen from the moment it comes down until it lifts or the system
 * cancels the touch, as SDL reports it. No two fingers down at once share an id, but a later touch
 * may get the id of one that has lifted.
 */
@KlyphPlatformApi
public value class FingerId(
    /** SDL's finger id. */
    public val value: ULong,
) {
    override fun toString(): String = "FingerId($value)"
}

/**
 * Answers the two questions [EventPump] asks about a finger event: whether its touch device is a
 * screen, and how large in points the window it touched is, so the normalized position SDL
 * reports becomes window points. The size is read once per event. Tests give the pump a fake, since a pushed event names no device
 * SDL knows and no window.
 */
internal interface TouchScreens {
    /** Returns `true` when the touch device [touchId] is a screen, `false` for a trackpad or an unknown device. */
    fun isScreen(touchId: ULong): Boolean

    /**
     * Reads the size in points of the window [windowId] into [width] and [height] and returns
     * `true`, or returns `false`, leaving both as they were, when no such window exists, [windowId]
     * is 0 or the window has no area.
     */
    fun readSizeOf(windowId: UInt): Boolean

    /** Width in points of the window the last `true` [readSizeOf] read. */
    val width: Float

    /** Height in points of the window the last `true` [readSizeOf] read. */
    val height: Float
}

/**
 * Asks SDL: a device is a screen when SDL reports it as a direct touch device, and a window's size
 * in points is `SDL_GetWindowSize`, read into two native integers the instance owns so no query
 * allocates. [close] frees them.
 */
internal class SdlTouchScreens : TouchScreens, AutoCloseable {
    private val nativeWidth = nativeHeap.alloc<IntVar>()
    private val nativeHeight = nativeHeap.alloc<IntVar>()
    private var isClosed = false

    override var width: Float = 0f
        private set

    override var height: Float = 0f
        private set

    override fun isScreen(touchId: ULong): Boolean =
        SDL_GetTouchDeviceType(touchId) == SDL_TOUCH_DEVICE_DIRECT

    override fun readSizeOf(windowId: UInt): Boolean {
        val window = if (windowId == 0u) null else SDL_GetWindowFromID(windowId)
        val hasSize = window != null && SDL_GetWindowSize(window, nativeWidth.ptr, nativeHeight.ptr) &&
            nativeWidth.value > 0 && nativeHeight.value > 0
        if (hasSize) {
            width = nativeWidth.value.toFloat()
            height = nativeHeight.value.toFloat()
        }
        return hasSize
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        nativeHeap.free(nativeWidth)
        nativeHeap.free(nativeHeight)
    }

    override fun toString(): String = "SdlTouchScreens"
}

/**
 * Reads SDL's finger events for [EventPump] into the finger fields it hands out. It keeps the
 * fingers on a screen, asking [touchScreens] about a touch device only when it differs from the
 * last one, turns SDL's fractions of the window into points with one read of the window's size per
 * event, and tells the mouse events SDL makes from touches, which the pump skips.
 */
internal class FingerReader(private val touchScreens: TouchScreens) : AutoCloseable {
    /** The finger of the last event read. */
    var id: FingerId = FingerId(0u)
        private set

    /** Horizontal position in points of the last event read, NaN for a lift in a window whose size cannot be read. */
    var x: Float = 0f
        private set

    /** Vertical position in points of the last event read, NaN when [x] is. */
    var y: Float = 0f
        private set

    /** Horizontal movement in points of the last event read, 0 unless it was a move. */
    var dx: Float = 0f
        private set

    /** Vertical movement in points of the last event read, 0 unless it was a move. */
    var dy: Float = 0f
        private set

    /** The touch device the last finger event came from, so a run of events asks [touchScreens] once. */
    private var lastTouchId: ULong = 0u

    /** Whether [lastTouchId] holds a device already asked about. */
    private var hasLastTouch = false

    /** Whether [lastTouchId] is a screen. */
    private var lastTouchIsScreen = false

    /**
     * Reads [event] into the fields and returns its finger kind, or returns `null`, leaving the
     * fields as they were, for any other event, for a finger on no screen, and for a press or a
     * move in a window whose size cannot be read; a lift there is read with [x] and [y] at NaN.
     */
    fun readOrNull(event: SDL_Event): PlatformEventKind? {
        val kind = fingerKindOrNull(event.type)
        val isRead = kind != null && isScreen(event.tfinger.touchID) && read(event, kind)
        return if (isRead) kind else null
    }

    /**
     * Fills the fields from the finger event [event] of [kind] and returns `true`, or returns
     * `false` for a press or a move without the window's size, which leaves the finger where it was.
     */
    private fun read(event: SDL_Event, kind: PlatformEventKind): Boolean {
        val finger = event.tfinger
        val hasSize = touchScreens.readSizeOf(finger.windowID)
        val isLift = kind == PlatformEventKind.FINGER_UP || kind == PlatformEventKind.FINGER_CANCELLED
        if (hasSize || isLift) {
            id = FingerId(finger.fingerID)
            // SDL gives the position as a fraction of the window and the movement as a fraction of its size.
            x = if (hasSize) finger.x * touchScreens.width else Float.NaN
            y = if (hasSize) finger.y * touchScreens.height else Float.NaN
            dx = if (kind == PlatformEventKind.FINGER_MOVED) finger.dx * touchScreens.width else 0f
            dy = if (kind == PlatformEventKind.FINGER_MOVED) finger.dy * touchScreens.height else 0f
        }
        return hasSize || isLift
    }

    /**
     * Returns `true` when [event] is a mouse event SDL made from a touch. The pump turns that
     * emulation off as it is created, so such events come from touches that arrived before the
     * pump existed, which SDL still turned into mouse events, or from an app that turned the
     * emulation on again.
     */
    fun isMouseMadeFromTouch(event: SDL_Event): Boolean = when (event.type) {
        SDL_EVENT_MOUSE_MOTION -> event.motion.which == TOUCH_MOUSE_ID
        SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP -> event.button.which == TOUCH_MOUSE_ID
        SDL_EVENT_MOUSE_WHEEL -> event.wheel.which == TOUCH_MOUSE_ID
        else -> false
    }

    /** Returns the [PlatformEvent] of the fields [readOrNull] filled last, for the finger [kind]. */
    fun eventOf(kind: PlatformEventKind): PlatformEvent = when (kind) {
        PlatformEventKind.FINGER_DOWN -> PlatformEvent.FingerDown(id, x = x, y = y)
        PlatformEventKind.FINGER_MOVED -> PlatformEvent.FingerMoved(id, x = x, y = y, dx = dx, dy = dy)
        PlatformEventKind.FINGER_UP -> PlatformEvent.FingerUp(id, x = x, y = y)
        else -> PlatformEvent.FingerCancelled(id, x = x, y = y)
    }

    /**
     * Returns `true` when the touch device [touchId] is a screen. The touches SDL makes from the
     * mouse or a pen are on none. The answer for the last device asked about is kept.
     */
    private fun isScreen(touchId: ULong): Boolean {
        if (touchId == MOUSE_TOUCH_ID || touchId == PEN_TOUCH_ID) return false
        if (!hasLastTouch || touchId != lastTouchId) {
            lastTouchId = touchId
            lastTouchIsScreen = touchScreens.isScreen(touchId)
            hasLastTouch = true
        }
        return lastTouchIsScreen
    }

    /** Closes [touchScreens] when it holds native memory. */
    override fun close() {
        (touchScreens as? AutoCloseable)?.close()
    }

    override fun toString(): String = "FingerReader(id=$id, x=$x, y=$y)"
}

/** Returns the finger kind of the SDL event [type], or `null` for an event that is no finger's. */
private fun fingerKindOrNull(type: UInt): PlatformEventKind? = when (type) {
    SDL_EVENT_FINGER_DOWN -> PlatformEventKind.FINGER_DOWN
    SDL_EVENT_FINGER_MOTION -> PlatformEventKind.FINGER_MOVED
    SDL_EVENT_FINGER_UP -> PlatformEventKind.FINGER_UP
    SDL_EVENT_FINGER_CANCELED -> PlatformEventKind.FINGER_CANCELLED
    else -> null
}

/** SDL's `SDL_TOUCH_MOUSEID`, the mouse id of the mouse events SDL makes from touches. */
internal const val TOUCH_MOUSE_ID: UInt = UInt.MAX_VALUE

/** SDL's `SDL_MOUSE_TOUCHID`, the touch device id of the touches SDL makes from the mouse. */
internal const val MOUSE_TOUCH_ID: ULong = ULong.MAX_VALUE

/** SDL's `SDL_PEN_TOUCHID`, the touch device id of the touches SDL makes from a pen. */
internal const val PEN_TOUCH_ID: ULong = 0xFFFF_FFFF_FFFF_FFFEuL
