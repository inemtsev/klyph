package klyph.platform

import kotlinx.cinterop.toKString
import sdl3.SDL_GetHint
import sdl3.SDL_HINT_AUDIO_DRIVER
import sdl3.SDL_SetHint

internal actual fun selectDummyAudioDriver(): Boolean {
    // Does nothing when the environment names a driver, which SDL puts first.
    SDL_SetHint(SDL_HINT_AUDIO_DRIVER, "dummy")
    return SDL_GetHint(SDL_HINT_AUDIO_DRIVER)?.toKString() == "dummy"
}
