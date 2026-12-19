package klyph.platform

import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import sdl3.SDL_EVENT_FINGER_CANCELED
import sdl3.SDL_EVENT_FINGER_DOWN
import sdl3.SDL_EVENT_FINGER_MOTION
import sdl3.SDL_EVENT_FINGER_UP
import sdl3.SDL_EVENT_MOUSE_BUTTON_DOWN
import sdl3.SDL_EVENT_MOUSE_MOTION
import sdl3.SDL_Event
import sdl3.SDL_GetHint
import sdl3.SDL_HINT_MOUSE_TOUCH_EVENTS
import sdl3.SDL_HINT_PEN_TOUCH_EVENTS
import sdl3.SDL_HINT_TOUCH_MOUSE_EVENTS
import sdl3.SDL_PushEvent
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
    private val event = nativeHeap.alloc<SDL_Event>()

    @BeforeTest
    fun startEvents() {
        Sdl.init(setOf(Subsystem.EVENTS))
    }

    @AfterTest
    fun stopEvents() {
        Sdl.quit()
        nativeHeap.free(event)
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
        type: UInt,
        finger: ULong,
        x: Float,
        y: Float,
        dx: Float = 0f,
        dy: Float = 0f,
        touch: ULong = SCREEN,
        window: UInt = WINDOW,
        nanoseconds: ULong = 0u,
    ) {
        event.type = type
        event.common.timestamp = nanoseconds
        val tfinger = event.tfinger
        tfinger.touchID = touch
        tfinger.fingerID = finger
        tfinger.x = x
        tfinger.y = y
        tfinger.dx = dx
        tfinger.dy = dy
        tfinger.pressure = 1f
        tfinger.windowID = window
        SDL_PushEvent(event.ptr)
    }

    private fun pushMouseMotion(which: UInt, x: Float, y: Float) {
        event.type = SDL_EVENT_MOUSE_MOTION
        event.common.timestamp = 0u
        event.motion.which = which
        event.motion.x = x
        event.motion.y = y
        event.motion.xrel = 0f
        event.motion.yrel = 0f
        SDL_PushEvent(event.ptr)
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
            pushFinger(SDL_EVENT_FINGER_DOWN, finger = 1u, x = 0.5f, y = 0.5f, nanoseconds = 1_500_000_000u)
            pushFinger(SDL_EVENT_FINGER_UP, finger = 1u, x = 0.5f, y = 0.5f, nanoseconds = 1_700_000_001u)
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
            event.type = SDL_EVENT_MOUSE_BUTTON_DOWN
            event.button.which = TOUCH_MOUSE_ID
            event.button.button = 1u
            SDL_PushEvent(event.ptr)
            pushMouseMotion(which = 1u, x = 20f, y = 30f)
            assertEquals(PlatformEvent.MouseMoved(x = 20f, y = 30f, dx = 0f, dy = 0f), pump.pollOrNull())
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun aPumpTurnsSdlsOwnEmulationOff() {
        pump().use {
            assertEquals("0", SDL_GetHint(SDL_HINT_TOUCH_MOUSE_EVENTS)?.toKString())
            assertEquals("0", SDL_GetHint(SDL_HINT_MOUSE_TOUCH_EVENTS)?.toKString())
            assertEquals("0", SDL_GetHint(SDL_HINT_PEN_TOUCH_EVENTS)?.toKString())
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
