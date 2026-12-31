package klyph.platform

import klyph.KlyphException
import klyph.platform.sdl.SDL_INIT_AUDIO
import klyph.platform.sdl.SDL_INIT_EVENTS
import klyph.platform.sdl.SDL_INIT_GAMEPAD
import klyph.platform.sdl.SDL_INIT_VIDEO

/**
 * Thrown when an SDL call fails. The message names the call and repeats SDL's own error text.
 */
public class SdlException(message: String) : KlyphException(message)

/**
 * Parts of SDL that [Sdl.init] can start.
 */
@KlyphPlatformApi
public enum class Subsystem(internal val flag: UInt) {
    /** Windows and the display; also starts events. */
    VIDEO(SDL_INIT_VIDEO),

    /** Audio playback devices. */
    AUDIO(SDL_INIT_AUDIO),

    /** The event queue. */
    EVENTS(SDL_INIT_EVENTS),

    /** Gamepad and joystick input. */
    GAMEPAD(SDL_INIT_GAMEPAD),
}
