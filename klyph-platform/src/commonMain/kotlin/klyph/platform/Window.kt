package klyph.platform

import klyph.platform.sdl.SDL_WINDOW_BORDERLESS
import klyph.platform.sdl.SDL_WINDOW_FULLSCREEN
import klyph.platform.sdl.SDL_WINDOW_HIDDEN
import klyph.platform.sdl.SDL_WINDOW_HIGH_PIXEL_DENSITY
import klyph.platform.sdl.SDL_WINDOW_RESIZABLE

/**
 * Options a [Window] is created with.
 */
@KlyphPlatformApi
public enum class WindowFlag(internal val bit: ULong) {
    /** The user can resize the window. */
    RESIZABLE(SDL_WINDOW_RESIZABLE),

    /** The window's drawable uses the display's full pixel density. */
    HIGH_PIXEL_DENSITY(SDL_WINDOW_HIGH_PIXEL_DENSITY),

    /** The window covers the whole display. */
    FULLSCREEN(SDL_WINDOW_FULLSCREEN),

    /** The window is not shown until it is made visible. */
    HIDDEN(SDL_WINDOW_HIDDEN),
}

/**
 * Whether the mouse cursor is drawn over a [Window].
 */
public enum class CursorMode {
    /** The cursor is drawn: the system arrow, or the image set with [Window.setCursor]. */
    VISIBLE,

    /** The cursor is not drawn while it is over the window. Mouse input still arrives. */
    HIDDEN,
}

/**
 * How a [Window] takes up the screen.
 */
public enum class WindowMode {
    /** A normal window with a title bar, at the size it was created with or resized to. */
    WINDOWED,

    /**
     * A borderless window covering its whole display at the display's own resolution, without a
     * change of video mode, so switching in and out is quick and other windows keep working.
     */
    FULLSCREEN,
}

/** Returns the SDL window flags for [flags], with the borderless bit added on iOS ([isIos]). */
internal fun windowFlagBits(flags: Set<WindowFlag>, isIos: Boolean): ULong {
    var bits = if (isIos) SDL_WINDOW_BORDERLESS else 0uL
    for (flag in flags) bits = bits or flag.bit
    return bits
}
