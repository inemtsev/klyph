package klyph.platform

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Makes and changes windows on SDL's dummy video driver, which needs no display and draws nothing. */
class WindowSystemTest {
    @BeforeTest
    fun startVideo() {
        selectDummyVideoDriver()
        Sdl.init(setOf(Subsystem.VIDEO))
    }

    @AfterTest
    fun stopVideo() {
        Sdl.quit()
        resetVideoDriver()
    }

    @Test
    fun aWindowHasTheSizeItWasMadeWithAndTheOneItIsGiven() {
        Window("fenêtre 🎮", width = 320, height = 200, flags = setOf(WindowFlag.RESIZABLE)).use { window ->
            assertEquals(listOf(320, 200), listOf(window.width, window.height))
            assertEquals(listOf(320, 200), listOf(window.pixelWidth, window.pixelHeight))
            assertEquals(1f, window.pixelDensity)
            resize(window, width = 400, height = 300)
            assertEquals(listOf(400, 300), listOf(window.width, window.height))
            assertEquals(listOf(400, 300), listOf(window.pixelWidth, window.pixelHeight))
        }
    }

    @Test
    fun theFlagsAskedForReachTheWindow() {
        Window("flags", width = 320, height = 200, flags = setOf(WindowFlag.RESIZABLE)).use { window ->
            assertEquals(WindowFlag.RESIZABLE.bit, platformWindowFlags(window.address) and WindowFlag.RESIZABLE.bit)
        }
        Window("no flags", width = 320, height = 200).use { window ->
            assertEquals(0uL, platformWindowFlags(window.address) and WindowFlag.RESIZABLE.bit)
        }
    }

    @Test
    fun aWindowGoesInAndOutOfFullscreen() {
        Window("fullscreen", width = 320, height = 200).use { window ->
            assertEquals(WindowMode.WINDOWED, window.mode)
            window.mode = WindowMode.FULLSCREEN
            assertEquals(WindowMode.FULLSCREEN, window.mode)
            assertTrue(window.width > 320, "A fullscreen window is ${window.width} points wide.")
            window.mode = WindowMode.WINDOWED
            assertEquals(WindowMode.WINDOWED, window.mode)
        }
    }

    @Test
    fun theCursorIsHiddenShownAndReplaced() {
        Window("cursor", width = 320, height = 200).use { window ->
            assertEquals(CursorMode.VISIBLE, window.cursor)
            window.cursor = CursorMode.HIDDEN
            assertEquals(CursorMode.HIDDEN, window.cursor)
            window.cursor = CursorMode.VISIBLE
            assertEquals(CursorMode.VISIBLE, window.cursor)
            val image = Image(4, 2)
            window.setCursor(image, hotspotX = 3, hotspotY = 1)
            window.setCursor(image, hotspotX = 0, hotspotY = 0)
            window.resetCursor()
        }
    }

    @Test
    fun aCursorSdlCannotMakeSaysWhichCallFailed() {
        // The hotspot is outside the image, which SDL refuses after it has made the surface.
        val failure = assertFailsWith<SdlException> { platformCreateCursor(ByteArray(4 * 2 * 4), 4, 2, 9, 9) }
        assertTrue(failure.message.orEmpty().startsWith("SDL_CreateColorCursor"), failure.message)
        val noSurface = assertFailsWith<SdlException> { platformCreateCursor(ByteArray(4), -1, 1, 0, 0) }
        assertTrue(noSurface.message.orEmpty().startsWith("SDL_CreateSurfaceFrom"), noSurface.message)
    }
}
