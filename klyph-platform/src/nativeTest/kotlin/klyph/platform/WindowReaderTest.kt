package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class WindowReaderTest {
    @Test
    fun eachKindItReadsGivesItsOwnEvent() {
        WindowReader().use { reader ->
            assertEquals(PlatformEvent.WindowDensityChanged(0f), reader.eventOf(PlatformEventKind.WINDOW_DENSITY_CHANGED))
            assertEquals(
                PlatformEvent.WindowSafeAreaChanged(x = 0, y = 0, width = 0, height = 0),
                reader.eventOf(PlatformEventKind.WINDOW_SAFE_AREA_CHANGED),
            )
        }
    }

    @Test
    fun aKindItDoesNotReadFails() {
        WindowReader().use { reader ->
            val failure = assertFailsWith<IllegalArgumentException> { reader.eventOf(PlatformEventKind.WINDOW_RESIZED) }
            assertEquals("Event kind WINDOW_RESIZED is not one that WindowReader reads.", failure.message)
        }
    }
}
