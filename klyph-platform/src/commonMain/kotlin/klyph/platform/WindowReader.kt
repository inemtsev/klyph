package klyph.platform

import klyph.platform.sdl.SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED
import klyph.platform.sdl.SDL_EVENT_WINDOW_SAFE_AREA_CHANGED

/**
 * Reads the window events of [EventPump] whose values SDL leaves out of the event: a change of
 * display scale, which the pump reports with the window's pixel density, and a change of safe
 * area, which it reports with the window's safe area. Both are read from the window the event
 * names, as it is when the event is polled, so a later change in the same queue may already show.
 * An event of a window destroyed since it was queued is skipped, as is a density that is not
 * positive. Reading allocates nothing.
 */
internal class WindowReader {
    /** Where a safe area is read into, as x, y, width and height. */
    private val safeArea = IntArray(4)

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
     * Reads the value of [record] from [source] when it is a change of display scale or of safe
     * area and returns its kind, or returns `null` for any other event and for one that is skipped.
     */
    fun readOrNull(record: EventRecord, source: EventSource): PlatformEventKind? = when (record.type) {
        SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED -> {
            val density = source.pixelDensityOf(record.windowId.toUInt())
            if (density > 0f) {
                pixelDensity = density
                PlatformEventKind.WINDOW_DENSITY_CHANGED
            } else {
                null
            }
        }
        SDL_EVENT_WINDOW_SAFE_AREA_CHANGED -> {
            if (source.readSafeArea(record.windowId.toUInt(), safeArea)) {
                safeAreaX = safeArea[0]
                safeAreaY = safeArea[1]
                safeAreaWidth = safeArea[2]
                safeAreaHeight = safeArea[3]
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

    override fun toString(): String =
        "WindowReader(pixelDensity=$pixelDensity, safeArea=($safeAreaX, $safeAreaY, $safeAreaWidth, $safeAreaHeight))"
}
