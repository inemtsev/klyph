package klyph.platform

import sdl3.SDL_GetScancodeFromKey

internal actual fun platformScancodeFromKey(code: UInt): UInt = SDL_GetScancodeFromKey(code, null)
