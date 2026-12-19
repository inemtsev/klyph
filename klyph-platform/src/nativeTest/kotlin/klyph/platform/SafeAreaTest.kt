package klyph.platform

import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import sdl3.SDL_EVENT_WINDOW_SAFE_AREA_CHANGED
import sdl3.SDL_Event
import sdl3.SDL_GetWindowID
import sdl3.SDL_HINT_VIDEO_DRIVER
import sdl3.SDL_PushEvent
import sdl3.SDL_ResetHint
import sdl3.SDL_SetHint
import sdl3.SDL_SetWindowSize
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
    private val event = nativeHeap.alloc<SDL_Event>()

    @BeforeTest
    fun startVideo() {
        SDL_SetHint(SDL_HINT_VIDEO_DRIVER, "dummy")
        Sdl.init(setOf(Subsystem.VIDEO))
    }

    @AfterTest
    fun stopVideo() {
        Sdl.quit()
        SDL_ResetHint(SDL_HINT_VIDEO_DRIVER)
        nativeHeap.free(event)
    }

    private fun pump(): EventPump = EventPump(null, watchesLifecycle = false)

    /** Takes every event off the queue, as a frame would, and returns how many safe area changes were among them. */
    private fun EventPump.drainSafeAreaChanges(): Int {
        var changes = 0
        while (pollNext()) if (eventKind == PlatformEventKind.WINDOW_SAFE_AREA_CHANGED) changes++
        return changes
    }

    /** Pushes the event SDL sends when the safe area of the window [windowId] changes, which carries no rectangle. */
    private fun pushSafeAreaChanged(windowId: UInt) {
        event.type = SDL_EVENT_WINDOW_SAFE_AREA_CHANGED
        event.common.timestamp = 0u
        event.window.windowID = windowId
        event.window.data1 = 0
        event.window.data2 = 0
        SDL_PushEvent(event.ptr)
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
                SDL_SetWindowSize(window.handle, 400, 300)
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
                pushSafeAreaChanged(SDL_GetWindowID(window.handle))
                assertTrue(pump.pollNext())
                assertEquals(PlatformEventKind.WINDOW_SAFE_AREA_CHANGED, pump.eventKind)
                assertEquals(listOf(0, 0, 320, 200), listOf(pump.safeAreaX, pump.safeAreaY, pump.safeAreaWidth, pump.safeAreaHeight))
                // A poll queues a marker behind the events it found and stops at it, as a frame's
                // poll loop does, so an event pushed before the loop ends waits for the next one.
                assertFalse(pump.pollNext())

                pushSafeAreaChanged(SDL_GetWindowID(window.handle))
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
