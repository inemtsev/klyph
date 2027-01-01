package klyph.platform

import klyph.platform.sdl.SDL_EVENT_FINGER_CANCELED
import klyph.platform.sdl.SDL_EVENT_FINGER_DOWN
import klyph.platform.sdl.SDL_EVENT_FINGER_MOTION
import klyph.platform.sdl.SDL_EVENT_FINGER_UP
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_ADDED
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_AXIS_MOTION
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_BUTTON_DOWN
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_BUTTON_UP
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_REMOVED
import klyph.platform.sdl.SDL_EVENT_KEY_DOWN
import klyph.platform.sdl.SDL_EVENT_KEY_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_DOWN
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_MOTION
import klyph.platform.sdl.SDL_EVENT_MOUSE_WHEEL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Counts what [EventPump.pollNext] allocates for the events a game gets while it runs. The pump
 * reads a [FakeEventSource], so SDL's own work, such as making a gamepad's name, is not counted.
 * Native alone, since the count is the garbage collector's.
 */
class EventPumpAllocationTest {
    private val source = FakeEventSource()

    /** Every touch device is a screen, and every window is 800 by 600. */
    private class Screens : TouchScreens {
        override val width: Float get() = 800f
        override val height: Float get() = 600f

        override fun isScreen(touchId: ULong): Boolean = true

        override fun readSizeOf(windowId: UInt): Boolean = true

        override fun toString(): String = "Screens"
    }

    @Test
    fun pollNextAllocatesNothingPerEvent() {
        // The fake notes each gamepad it opens and closes in a new string, so these answer without.
        val quiet = object : EventSource by source {
            override fun openGamepad(id: UInt): Long = FakeEventSource.ADDRESS

            override fun gamepadName(gamepad: Long): String = "Pad"

            override fun gamepadRumbles(gamepad: Long): Boolean = false

            override fun closeGamepad(gamepad: Long) = Unit
        }
        EventPump(null, watchesLifecycle = false, touchScreens = Screens(), source = quiet).use { pump ->
            sendGamepad(SDL_EVENT_GAMEPAD_ADDED)
            assertTrue(pump.pollNext())
            val nothing = allocationsOf { }
            fun check(kind: String, objects: Long) {
                // One object an event would show as thousands; reading the statistics makes a few dozen.
                assertTrue(objects - nothing < EVENTS / 10, "$EVENTS $kind events made ${objects - nothing} objects.")
            }
            check("key down", objectsPolling(pump) { sendKey(SDL_EVENT_KEY_DOWN) })
            check("key up", objectsPolling(pump) { sendKey(SDL_EVENT_KEY_UP) })
            check("mouse motion", objectsPolling(pump) { sendMouse(SDL_EVENT_MOUSE_MOTION) })
            check("mouse button down", objectsPolling(pump) { sendMouse(SDL_EVENT_MOUSE_BUTTON_DOWN) })
            check("mouse button up", objectsPolling(pump) { sendMouse(SDL_EVENT_MOUSE_BUTTON_UP) })
            check("mouse wheel", objectsPolling(pump) { sendMouse(SDL_EVENT_MOUSE_WHEEL) })
            check("finger down", objectsPolling(pump) { sendFinger(SDL_EVENT_FINGER_DOWN) })
            check("finger motion", objectsPolling(pump) { sendFinger(SDL_EVENT_FINGER_MOTION) })
            check("finger up", objectsPolling(pump) { sendFinger(SDL_EVENT_FINGER_UP) })
            check("finger canceled", objectsPolling(pump) { sendFinger(SDL_EVENT_FINGER_CANCELED) })
            check("gamepad button down", objectsPolling(pump) { sendGamepad(SDL_EVENT_GAMEPAD_BUTTON_DOWN) })
            check("gamepad button up", objectsPolling(pump) { sendGamepad(SDL_EVENT_GAMEPAD_BUTTON_UP) })
            check("gamepad axis", objectsPolling(pump) { sendGamepad(SDL_EVENT_GAMEPAD_AXIS_MOTION) })
            val reconnections = objectsPolling(pump, eventsPerSend = 2) {
                sendGamepad(SDL_EVENT_GAMEPAD_REMOVED)
                sendGamepad(SDL_EVENT_GAMEPAD_ADDED)
            }
            check("gamepad removed and added", reconnections)
        }
    }

    /**
     * Returns how many objects polling what [EVENTS] calls of [send] queue makes, after a first
     * round that makes whatever is made once. Each call queues [eventsPerSend] events, and the pump
     * must return them all.
     */
    private fun objectsPolling(pump: EventPump, eventsPerSend: Int = 1, send: () -> Unit): Long {
        var returned = 0
        var objects = 0L
        repeat(2) {
            repeat(EVENTS) { send() }
            returned = 0
            objects = allocationsOf { while (pump.pollNext()) returned++ }
        }
        assertEquals(EVENTS * eventsPerSend, returned)
        return objects
    }

    // The ids are large, so that an object made of one would not come from a cache of small numbers.

    private fun sendKey(type: Int) = source.send(type) {
        a = KeyCode.LEFT_SHIFT.code.toInt()
        b = Scancode.LEFT_SHIFT.code.toInt()
        flag = true
    }

    private fun sendMouse(type: Int) = source.send(type) {
        which = 100_000
        a = MouseButton.RIGHT.index + 1
        b = 1
        x = 5f
        y = 6f
    }

    private fun sendFinger(type: Int) = source.send(type) {
        touchId = 0x12_3456_7890L
        fingerId = 123_456_789_012L
        windowId = 100_000
        x = 0.5f
        y = 0.5f
        dx = 0.1f
        dy = 0.1f
    }

    private fun sendGamepad(type: Int) = source.send(type) {
        which = 100_000
        a = 1
        b = 1234
    }

    private companion object {
        /** How many events of each kind are counted. */
        const val EVENTS = 2_000
    }
}
