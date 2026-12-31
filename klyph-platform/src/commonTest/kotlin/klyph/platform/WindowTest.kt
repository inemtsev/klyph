package klyph.platform

import klyph.platform.sdl.SDL_WINDOW_BORDERLESS
import klyph.platform.sdl.SDL_WINDOW_FULLSCREEN
import klyph.platform.sdl.SDL_WINDOW_HIDDEN
import klyph.platform.sdl.SDL_WINDOW_HIGH_PIXEL_DENSITY
import klyph.platform.sdl.SDL_WINDOW_RESIZABLE
import kotlin.test.Test
import kotlin.test.assertEquals

class WindowTest {
    @Test
    fun cursorModeToStringIsItsName() {
        assertEquals(listOf("VISIBLE", "HIDDEN"), CursorMode.entries.map { it.toString() })
    }

    @Test
    fun windowModeToStringIsItsName() {
        assertEquals(listOf("WINDOWED", "FULLSCREEN"), WindowMode.entries.map { it.toString() })
    }

    @Test
    fun desktopWindowGetsExactlyTheFlagsAskedFor() {
        assertEquals(0uL, windowFlagBits(emptySet(), isIos = false))
        assertEquals(SDL_WINDOW_RESIZABLE, windowFlagBits(setOf(WindowFlag.RESIZABLE), isIos = false))
        val all = SDL_WINDOW_RESIZABLE or SDL_WINDOW_HIGH_PIXEL_DENSITY or SDL_WINDOW_FULLSCREEN or SDL_WINDOW_HIDDEN
        assertEquals(all, windowFlagBits(WindowFlag.entries.toSet(), isIos = false))
    }

    @Test
    fun iosWindowIsAlsoBorderless() {
        assertEquals(SDL_WINDOW_BORDERLESS, windowFlagBits(emptySet(), isIos = true))
        assertEquals(
            SDL_WINDOW_BORDERLESS or SDL_WINDOW_RESIZABLE or SDL_WINDOW_HIGH_PIXEL_DENSITY,
            windowFlagBits(setOf(WindowFlag.RESIZABLE, WindowFlag.HIGH_PIXEL_DENSITY), isIos = true),
        )
    }
}
