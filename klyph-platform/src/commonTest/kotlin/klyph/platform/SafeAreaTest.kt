package klyph.platform

import klyph.platform.sdl.SDL_EVENT_WINDOW_SAFE_AREA_CHANGED
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Reads the safe area of windows made by SDL's dummy video driver, which needs no display and
 * reports no covered strip, as a desktop window outside fullscreen does.
 */
class SafeAreaTest {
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

    private fun pump(): EventPump = EventPump(null, watchesLifecycle = false)

    /** Takes every event off the queue, as a frame would, and returns how many safe area changes were among them. */
    private fun EventPump.drainSafeAreaChanges(): Int {
        var changes = 0
        while (pollNext()) if (eventKind == PlatformEventKind.WINDOW_SAFE_AREA_CHANGED) changes++
        return changes
    }

    /** Pushes the event SDL sends when the safe area of the window [windowId] changes, which carries no rectangle. */
    private fun pushSafeAreaChanged(windowId: UInt) = pushEvent(SDL_EVENT_WINDOW_SAFE_AREA_CHANGED) {
        this.windowId = windowId.toInt()
    }

    @Test
    fun safeAreaOfAnUncoveredWindowIsTheWholeWindow() {
        Window("safe area", width = 320, height = 200).use { window ->
            assertEquals(0, window.safeAreaX)
            assertEquals(0, window.safeAreaY)
            assertEquals(320, window.safeAreaWidth)
            assertEquals(200, window.safeAreaHeight)
        }
    }

    @Test
    fun safeAreaOfAClosedWindowCannotBeRead() {
        val window = Window("safe area", width = 320, height = 200)
        window.close()
        val failure = assertFailsWith<IllegalStateException> { window.safeAreaX }
        assertEquals("Window safe area is closed.", failure.message)
    }

    @Test
    fun resizeReportsTheNewSafeArea() {
        Window("safe area", width = 320, height = 200).use { window ->
            pump().use { pump ->
                pump.drainSafeAreaChanges()
                resize(window, width = 400, height = 300)
                var found = false
                while (pump.pollNext()) {
                    if (pump.eventKind != PlatformEventKind.WINDOW_SAFE_AREA_CHANGED) continue
                    found = true
                    assertEquals(listOf(0, 0, 400, 300), listOf(pump.safeAreaX, pump.safeAreaY, pump.safeAreaWidth, pump.safeAreaHeight))
                }
                assertTrue(found, "A resize reported no safe area change.")
                assertEquals(400, window.safeAreaWidth)
                assertEquals(300, window.safeAreaHeight)
            }
        }
    }

    /**
     * Pushes the event SDL sends for an inset change and checks that the pump reads the area from
     * the window the event names, through both poll calls. It proves the routing and the read, not
     * that a covered strip is reported: SDL sets the insets only inside its video drivers, through
     * a function it does not export, so the area read here is always the whole window.
     */
    @Test
    fun changeIsReadFromTheWindowItNames() {
        Window("safe area", width = 320, height = 200).use { window ->
            pump().use { pump ->
                pump.drainSafeAreaChanges()
                pushSafeAreaChanged(windowIdOf(window))
                assertTrue(pump.pollNext())
                assertEquals(PlatformEventKind.WINDOW_SAFE_AREA_CHANGED, pump.eventKind)
                assertEquals(listOf(0, 0, 320, 200), listOf(pump.safeAreaX, pump.safeAreaY, pump.safeAreaWidth, pump.safeAreaHeight))
                // A poll queues a marker behind the events it found and stops at it, as a frame's
                // poll loop does, so an event pushed before the loop ends waits for the next one.
                assertFalse(pump.pollNext())

                pushSafeAreaChanged(windowIdOf(window))
                assertEquals(PlatformEvent.WindowSafeAreaChanged(x = 0, y = 0, width = 320, height = 200), pump.pollOrNull())
                assertNull(pump.pollOrNull())
            }
        }
    }

    @Test
    fun changeOfAWindowThatIsGoneIsSkipped() {
        pump().use { pump ->
            pump.drainSafeAreaChanges()
            pushSafeAreaChanged(UNKNOWN_WINDOW)
            assertFalse(pump.pollNext())
            pushSafeAreaChanged(UNKNOWN_WINDOW)
            assertNull(pump.pollOrNull())
        }
    }

    private companion object {
        /** A window id SDL never handed out in these tests. */
        const val UNKNOWN_WINDOW: UInt = 9999u
    }
}
