package klyph.platform

import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import sdl3.SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED
import sdl3.SDL_EVENT_WINDOW_SAFE_AREA_CHANGED
import sdl3.SDL_Event
import sdl3.SDL_GetWindowFromID
import sdl3.SDL_GetWindowPixelDensity
import sdl3.SDL_GetWindowSafeArea
import sdl3.SDL_Rect

/**
 * Reads the window events of [EventPump] whose values SDL leaves out of the event: a change of
 * display scale, which the pump reports with the window's pixel density, and a change of safe
 * area, which it reports with the window's safe area. Both are read from the window the event
 * names, as it is when the event is polled, so a later change in the same queue may already show.
 * An event of a window destroyed since it was queued is skipped, as is a density that is not
 * positive. Reading allocates nothing; [close] frees the native rectangle.
 */
internal class WindowReader : AutoCloseable {
    private val safeArea = nativeHeap.alloc<SDL_Rect>()

    /** Pixel density the last [PlatformEventKind.WINDOW_DENSITY_CHANGED] read. */
    var pixelDensity: Float = 0f
        private set

    /** Left edge in window points of the safe area the last [PlatformEventKind.WINDOW_SAFE_AREA_CHANGED] read. */
    var safeAreaX: Int = 0
        private set

    /** Top edge in window points of that safe area. */
    var safeAreaY: Int = 0
        private set

    /** Width in points of that safe area. */
    var safeAreaWidth: Int = 0
        private set

    /** Height in points of that safe area. */
    var safeAreaHeight: Int = 0
        private set

    /**
     * Reads the value of [event] when it is a change of display scale or of safe area and returns
     * its kind, or returns `null` for any other event and for one that is skipped.
     */
    fun readOrNull(event: SDL_Event): PlatformEventKind? = when (event.type) {
        SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED -> {
            val window = SDL_GetWindowFromID(event.window.windowID)
            val density = if (window == null) 0f else SDL_GetWindowPixelDensity(window)
            if (density > 0f) {
                pixelDensity = density
                PlatformEventKind.WINDOW_DENSITY_CHANGED
            } else {
                null
            }
        }
        SDL_EVENT_WINDOW_SAFE_AREA_CHANGED -> {
            val window = SDL_GetWindowFromID(event.window.windowID)
            if (window != null && SDL_GetWindowSafeArea(window, safeArea.ptr)) {
                safeAreaX = safeArea.x
                safeAreaY = safeArea.y
                safeAreaWidth = safeArea.w
                safeAreaHeight = safeArea.h
                PlatformEventKind.WINDOW_SAFE_AREA_CHANGED
            } else {
                null
            }
        }
        else -> null
    }

    /**
     * Returns the [PlatformEvent] of the values [readOrNull] read last, for the window [kind] it
     * returned.
     *
     * @throws IllegalArgumentException if [kind] is not one [readOrNull] returns.
     */
    fun eventOf(kind: PlatformEventKind): PlatformEvent = when (kind) {
        PlatformEventKind.WINDOW_DENSITY_CHANGED -> PlatformEvent.WindowDensityChanged(pixelDensity)
        PlatformEventKind.WINDOW_SAFE_AREA_CHANGED ->
            PlatformEvent.WindowSafeAreaChanged(x = safeAreaX, y = safeAreaY, width = safeAreaWidth, height = safeAreaHeight)
        else -> throw IllegalArgumentException("Event kind $kind is not one that WindowReader reads.")
    }

    private var isClosed = false

    override fun close() {
        if (isClosed) return
        isClosed = true
        nativeHeap.free(safeArea)
    }

    override fun toString(): String =
        "WindowReader(pixelDensity=$pixelDensity, safeArea=($safeAreaX, $safeAreaY, $safeAreaWidth, $safeAreaHeight))"
}
