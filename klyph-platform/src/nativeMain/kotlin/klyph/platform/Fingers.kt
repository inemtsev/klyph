package klyph.platform

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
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

/** SDL's `SDL_TOUCH_MOUSEID`, the mouse id of the mouse events SDL makes from touches. */
internal const val TOUCH_MOUSE_ID: UInt = UInt.MAX_VALUE

/** SDL's `SDL_MOUSE_TOUCHID`, the touch device id of the touches SDL makes from the mouse. */
internal const val MOUSE_TOUCH_ID: ULong = ULong.MAX_VALUE

/** SDL's `SDL_PEN_TOUCHID`, the touch device id of the touches SDL makes from a pen. */
internal const val PEN_TOUCH_ID: ULong = 0xFFFF_FFFF_FFFF_FFFEuL
