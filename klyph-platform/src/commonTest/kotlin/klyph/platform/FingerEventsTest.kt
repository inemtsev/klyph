package klyph.platform

import klyph.platform.sdl.SDL_EVENT_FINGER_CANCELED
import klyph.platform.sdl.SDL_EVENT_FINGER_DOWN
import klyph.platform.sdl.SDL_EVENT_FINGER_MOTION
import klyph.platform.sdl.SDL_EVENT_FINGER_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_DOWN
import klyph.platform.sdl.SDL_EVENT_MOUSE_MOTION
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

/**
 * Drives the pump's finger translation with events pushed through SDL. A pushed event names no
 * touch device and no window SDL knows, so the pump gets [FakeScreens]: device [SCREEN] is a
 * screen, every other one a trackpad, and window [WINDOW] is 800 by 600 points while no other
 * window has a size.
 */
class FingerEventsTest {
    @BeforeTest
    fun startEvents() {
        Sdl.init(setOf(Subsystem.EVENTS))
    }

    @AfterTest
    fun stopEvents() {
        Sdl.quit()
    }

    private class FakeScreens : TouchScreens {
        var questions = 0

        override fun isScreen(touchId: ULong): Boolean {
            questions++
            return touchId == SCREEN
        }

        var sizeReads = 0

        override var width = 0f

        override var height = 0f

        override fun readSizeOf(windowId: UInt): Boolean {
            sizeReads++
            if (windowId != WINDOW) return false
            width = 800f
            height = 600f
            return true
        }
    }

    private fun pump(screens: TouchScreens = FakeScreens()): EventPump = EventPump(null, watchesLifecycle = false, touchScreens = screens)

    /** Pushes a finger event of [type] from [touch] at the window fractions ([x], [y]), moved by ([dx], [dy]). */
    private fun pushFinger(
        type: Int,
        finger: ULong,
        x: Float,
        y: Float,
        dx: Float = 0f,
        dy: Float = 0f,
        touch: ULong = SCREEN,
        window: UInt = WINDOW,
        nanoseconds: Long = 0L,
    ) = pushEvent(type, timestamp = nanoseconds) {
        touchId = touch.toLong()
        fingerId = finger.toLong()
        this.x = x
        this.y = y
        this.dx = dx
        this.dy = dy
        windowId = window.toInt()
    }

    private fun pushMouseMotion(which: UInt, x: Float, y: Float) = pushEvent(SDL_EVENT_MOUSE_MOTION) {
        this.which = which.toInt()
        this.x = x
        this.y = y
    }

    @Test
    fun fingersOnAScreenArriveInWindowPoints() {
        pump().use { pump ->
            pushFinger(SDL_EVENT_FINGER_DOWN, finger = 7u, x = 0.5f, y = 0.25f)
            pushFinger(SDL_EVENT_FINGER_MOTION, finger = 7u, x = 0.75f, y = 0.5f, dx = 0.25f, dy = 0.25f)
            pushFinger(SDL_EVENT_FINGER_UP, finger = 7u, x = 0.75f, y = 0.5f)
            pushFinger(SDL_EVENT_FINGER_CANCELED, finger = 8u, x = 0f, y = 1f)

            assertTrue(pump.pollNext())
            assertEquals(PlatformEventKind.FINGER_DOWN, pump.eventKind)
            assertEquals(FingerId(7u), pump.fingerId)
            assertEquals(400f, pump.fingerX)
            assertEquals(150f, pump.fingerY)
            assertTrue(pump.pollNext())
            assertEquals(PlatformEventKind.FINGER_MOVED, pump.eventKind)
            assertEquals(600f, pump.fingerX)
            assertEquals(300f, pump.fingerY)
            assertEquals(200f, pump.fingerDx)
            assertEquals(150f, pump.fingerDy)
            assertTrue(pump.pollNext())
            assertEquals(PlatformEventKind.FINGER_UP, pump.eventKind)
            assertTrue(pump.pollNext())
            assertEquals(PlatformEventKind.FINGER_CANCELLED, pump.eventKind)
            assertEquals(FingerId(8u), pump.fingerId)
            assertEquals(600f, pump.fingerY)
            assertFalse(pump.pollNext())
        }
    }

    @Test
    fun pollOrNullMakesFingerEvents() {
        pump().use { pump ->
            pushFinger(SDL_EVENT_FINGER_DOWN, finger = 3u, x = 0.5f, y = 0.5f)
            pushFinger(SDL_EVENT_FINGER_MOTION, finger = 3u, x = 0.5f, y = 1f, dy = 0.5f)
            pushFinger(SDL_EVENT_FINGER_UP, finger = 3u, x = 0.5f, y = 1f)
            pushFinger(SDL_EVENT_FINGER_CANCELED, finger = 4u, x = 0f, y = 0f)
            assertEquals(PlatformEvent.FingerDown(FingerId(3u), x = 400f, y = 300f), pump.pollOrNull())
            assertEquals(PlatformEvent.FingerMoved(FingerId(3u), x = 400f, y = 600f, dx = 0f, dy = 300f), pump.pollOrNull())
            assertEquals(PlatformEvent.FingerUp(FingerId(3u), x = 400f, y = 600f), pump.pollOrNull())
            assertEquals(PlatformEvent.FingerCancelled(FingerId(4u), x = 0f, y = 0f), pump.pollOrNull())
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun aFingerInAWindowWithoutASizeHasNoPosition() {
        val screens = FakeScreens()
        pump(screens).use { pump ->
            pushFinger(SDL_EVENT_FINGER_DOWN, finger = 1u, x = 0.5f, y = 0.5f, window = 0u)
            pushFinger(SDL_EVENT_FINGER_MOTION, finger = 2u, x = 0.5f, y = 0.5f, dx = 0.1f, dy = 0.1f, window = 9u)
            pushFinger(SDL_EVENT_FINGER_UP, finger = 2u, x = 0.5f, y = 0.5f, window = 9u)
            pushFinger(SDL_EVENT_FINGER_CANCELED, finger = 3u, x = 0.5f, y = 0.5f, window = 0u)
            // The press and the move are skipped.
            assertEquals(PlatformEvent.FingerUp(FingerId(2u), x = Float.NaN, y = Float.NaN), pump.pollOrNull())
            assertEquals(PlatformEvent.FingerCancelled(FingerId(3u), x = Float.NaN, y = Float.NaN), pump.pollOrNull())
            assertNull(pump.pollOrNull())
            assertEquals(4, screens.sizeReads, "The window is read once per event.")
        }
    }

    @Test
    fun theTimestampIsTheEventsOwn() {
        pump().use { pump ->
            pushFinger(SDL_EVENT_FINGER_DOWN, finger = 1u, x = 0.5f, y = 0.5f, nanoseconds = 1_500_000_000L)
            pushFinger(SDL_EVENT_FINGER_UP, finger = 1u, x = 0.5f, y = 0.5f, nanoseconds = 1_700_000_001L)
            assertTrue(pump.pollNext())
            assertEquals(1500.milliseconds, pump.timestamp)
            assertTrue(pump.pollNext())
            assertEquals(1_700_000_001.nanoseconds, pump.timestamp)
        }
    }

    @Test
    fun trackpadTouchesAreSkippedAndEachDeviceIsAskedOnce() {
        val screens = FakeScreens()
        pump(screens).use { pump ->
            repeat(3) { pushFinger(SDL_EVENT_FINGER_MOTION, finger = 1u, x = 0.1f, y = 0.1f, touch = TRACKPAD) }
            pushFinger(SDL_EVENT_FINGER_DOWN, finger = 2u, x = 0.5f, y = 0.5f)
            assertTrue(pump.pollNext())
            assertEquals(FingerId(2u), pump.fingerId)
            assertFalse(pump.pollNext())
            assertEquals(2, screens.questions)
            assertEquals(1, screens.sizeReads, "A trackpad's window is never read.")
        }
    }

    @Test
    fun touchesSdlMakesFromTheMouseOrAPenAreSkipped() {
        val screens = FakeScreens()
        pump(screens).use { pump ->
            pushFinger(SDL_EVENT_FINGER_DOWN, finger = 1u, x = 0.5f, y = 0.5f, touch = MOUSE_TOUCH_ID)
            pushFinger(SDL_EVENT_FINGER_DOWN, finger = 1u, x = 0.5f, y = 0.5f, touch = PEN_TOUCH_ID)
            assertNull(pump.pollOrNull())
            assertEquals(0, screens.questions)
        }
    }

    @Test
    fun mouseEventsSdlMakesFromTouchesAreSkipped() {
        pump().use { pump ->
            pushMouseMotion(TOUCH_MOUSE_ID, x = 10f, y = 10f)
            pushEvent(SDL_EVENT_MOUSE_BUTTON_DOWN) {
                which = TOUCH_MOUSE_ID.toInt()
                a = 1
            }
            pushMouseMotion(which = 1u, x = 20f, y = 30f)
            assertEquals(PlatformEvent.MouseMoved(x = 20f, y = 30f, dx = 0f, dy = 0f), pump.pollOrNull())
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun aPumpTurnsSdlsOwnEmulationOff() {
        pump().use {
            assertEquals("0", hintOrNull("SDL_TOUCH_MOUSE_EVENTS"))
            assertEquals("0", hintOrNull("SDL_MOUSE_TOUCH_EVENTS"))
            assertEquals("0", hintOrNull("SDL_PEN_TOUCH_EVENTS"))
        }
    }

    @Test
    fun fingerEventsPrintTheirFields() {
        assertEquals("FingerDown(id=FingerId(3), x=1.0, y=2.0)", PlatformEvent.FingerDown(FingerId(3u), x = 1f, y = 2f).toString())
        assertEquals(
            "FingerMoved(id=FingerId(3), x=1.0, y=2.0, dx=3.0, dy=4.0)",
            PlatformEvent.FingerMoved(FingerId(3u), x = 1f, y = 2f, dx = 3f, dy = 4f).toString(),
        )
        assertEquals("FingerUp(id=FingerId(3), x=1.0, y=2.0)", PlatformEvent.FingerUp(FingerId(3u), x = 1f, y = 2f).toString())
        val cancelled = PlatformEvent.FingerCancelled(FingerId(3u), x = 1f, y = 2f)
        assertEquals("FingerCancelled(id=FingerId(3), x=1.0, y=2.0)", cancelled.toString())
        assertFalse(PlatformEvent.FingerUp(FingerId(3u), x = 1f, y = 2f).equals(cancelled))
    }

    private companion object {
        const val SCREEN: ULong = 42u
        const val TRACKPAD: ULong = 43u
        const val WINDOW: UInt = 1u
    }
}
