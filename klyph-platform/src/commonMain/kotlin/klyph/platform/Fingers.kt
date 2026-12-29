package klyph.platform

import klyph.platform.sdl.SDL_EVENT_FINGER_CANCELED
import klyph.platform.sdl.SDL_EVENT_FINGER_DOWN
import klyph.platform.sdl.SDL_EVENT_FINGER_MOTION
import klyph.platform.sdl.SDL_EVENT_FINGER_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_DOWN
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_MOTION
import klyph.platform.sdl.SDL_EVENT_MOUSE_WHEEL
import kotlin.jvm.JvmInline

/**
 * Identifies one finger on a screen from the moment it comes down until it lifts or the system
 * cancels the touch, as SDL reports it. No two fingers down at once share an id, but a later touch
 * may get the id of one that has lifted.
 */
@KlyphPlatformApi
@JvmInline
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

/** Returns the [TouchScreens] that asks SDL. */
internal expect fun platformTouchScreens(): TouchScreens

/** SDL's `SDL_TOUCH_MOUSEID`, the mouse id of the mouse events SDL makes from touches. */
internal const val TOUCH_MOUSE_ID: UInt = UInt.MAX_VALUE

/** SDL's `SDL_MOUSE_TOUCHID`, the touch device id of the touches SDL makes from the mouse. */
internal const val MOUSE_TOUCH_ID: ULong = ULong.MAX_VALUE

/** SDL's `SDL_PEN_TOUCHID`, the touch device id of the touches SDL makes from a pen. */
internal const val PEN_TOUCH_ID: ULong = 0xFFFF_FFFF_FFFF_FFFEuL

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
     * Reads [record] into the fields and returns its finger kind, or returns `null`, leaving the
     * fields as they were, for any other event, for a finger on no screen, and for a press or a
     * move in a window whose size cannot be read; a lift there is read with [x] and [y] at NaN.
     */
    fun readOrNull(record: EventRecord): PlatformEventKind? {
        val kind = fingerKindOrNull(record.type)
        val isRead = kind != null && isScreen(record.touchId.toULong()) && read(record, kind)
        return if (isRead) kind else null
    }

    /**
     * Fills the fields from the finger event [record] of [kind] and returns `true`, or returns
     * `false` for a press or a move without the window's size, which leaves the finger where it was.
     */
    private fun read(record: EventRecord, kind: PlatformEventKind): Boolean {
        val hasSize = touchScreens.readSizeOf(record.windowId.toUInt())
        val isLift = kind == PlatformEventKind.FINGER_UP || kind == PlatformEventKind.FINGER_CANCELLED
        if (hasSize || isLift) {
            id = FingerId(record.fingerId.toULong())
            // SDL gives the position as a fraction of the window and the movement as a fraction of its size.
            x = if (hasSize) record.x * touchScreens.width else Float.NaN
            y = if (hasSize) record.y * touchScreens.height else Float.NaN
            dx = if (kind == PlatformEventKind.FINGER_MOVED) record.dx * touchScreens.width else 0f
            dy = if (kind == PlatformEventKind.FINGER_MOVED) record.dy * touchScreens.height else 0f
        }
        return hasSize || isLift
    }

    /**
     * Returns `true` when [record] is a mouse event SDL made from a touch. The pump turns that
     * emulation off as it is created, so such events come from touches that arrived before the
     * pump existed, which SDL still turned into mouse events, or from an app that turned the
     * emulation on again.
     */
    fun isMouseMadeFromTouch(record: EventRecord): Boolean = when (record.type) {
        SDL_EVENT_MOUSE_MOTION, SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP, SDL_EVENT_MOUSE_WHEEL ->
            record.which.toUInt() == TOUCH_MOUSE_ID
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
        // Compared as Longs: comparing two ULongs that are not constants makes an object.
        if (!hasLastTouch || touchId.toLong() != lastTouchId.toLong()) {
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
private fun fingerKindOrNull(type: Int): PlatformEventKind? = when (type) {
    SDL_EVENT_FINGER_DOWN -> PlatformEventKind.FINGER_DOWN
    SDL_EVENT_FINGER_MOTION -> PlatformEventKind.FINGER_MOVED
    SDL_EVENT_FINGER_UP -> PlatformEventKind.FINGER_UP
    SDL_EVENT_FINGER_CANCELED -> PlatformEventKind.FINGER_CANCELLED
    else -> null
}
