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
import klyph.platform.sdl.SDL_EVENT_QUIT
import klyph.platform.sdl.SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED
import klyph.platform.sdl.SDL_EVENT_WINDOW_FOCUS_GAINED
import klyph.platform.sdl.SDL_EVENT_WINDOW_FOCUS_LOST
import klyph.platform.sdl.SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED
import klyph.platform.sdl.SDL_EVENT_WINDOW_SAFE_AREA_CHANGED
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Sends events of every kind the pump reads through SDL's queue into the platform's own
 * [EventSource] and compares every field of the [EventRecord] it fills. Each field of an event has
 * a value of its own, and the ids use the top bit of their type, so a field read from the wrong
 * place, or cut short, shows.
 */
class EventSourceTest {
    @BeforeTest
    fun startEvents() {
        Sdl.init(setOf(Subsystem.EVENTS))
    }

    @AfterTest
    fun stopEvents() {
        Sdl.quit()
    }

    /** Returns every field of this record as text. */
    private fun EventRecord.describe(): String =
        "type=$type timestamp=$timestamp windowId=$windowId which=$which a=$a b=$b flag=$flag " +
            "touchId=$touchId fingerId=$fingerId x=$x y=$y dx=$dx dy=$dy"

    /** Sends an event of [type] and checks that a source reads back the fields [fill] sets, and leaves the others at 0. */
    private fun check(type: Int, fill: EventRecord.() -> Unit = {}) {
        val sent = EventRecord()
        sent.type = type
        sent.timestamp = 123_456_789_012L + type
        sent.fill()
        val read = EventRecord()
        platformEventSource().use { source ->
            pushEvent(sent)
            assertTrue(source.poll(read), "Event type $type was not read.")
            assertEquals(sent.describe(), read.describe())
            assertFalse(source.poll(read))
        }
    }

    @Test
    fun eventsWithNoFieldsOfTheirOwnGiveTheirTypeAndTime() {
        check(SDL_EVENT_QUIT)
        check(SDL_EVENT_WINDOW_FOCUS_GAINED)
        check(SDL_EVENT_WINDOW_FOCUS_LOST)
    }

    @Test
    fun keysGiveTheirKeyScancodeAndRepeat() {
        for (type in listOf(SDL_EVENT_KEY_DOWN, SDL_EVENT_KEY_UP)) {
            for (isRepeat in listOf(false, true)) {
                check(type) {
                    a = 0xC000_0050u.toInt()
                    b = 82
                    flag = isRepeat
                }
            }
        }
    }

    @Test
    fun theMouseGivesItsPositionAndMovement() {
        check(SDL_EVENT_MOUSE_MOTION) {
            which = 0xF000_0001u.toInt()
            x = 101.5f
            y = 202.25f
            dx = -3.5f
            dy = 4.75f
        }
    }

    @Test
    fun mouseButtonsGiveTheirNumberClicksAndPosition() {
        for (type in listOf(SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP)) {
            check(type) {
                which = 0xF000_0002u.toInt()
                a = 5
                b = 200
                x = 11.5f
                y = 22.25f
            }
        }
    }

    @Test
    fun theWheelGivesItsAmountsAndDirection() {
        for (isFlipped in listOf(false, true)) {
            check(SDL_EVENT_MOUSE_WHEEL) {
                which = 0xF000_0003u.toInt()
                flag = isFlipped
                x = 1.25f
                y = -2.5f
            }
        }
    }

    @Test
    fun fingersGiveTheirDeviceIdWindowPositionAndMovement() {
        for (type in listOf(SDL_EVENT_FINGER_DOWN, SDL_EVENT_FINGER_MOTION, SDL_EVENT_FINGER_UP, SDL_EVENT_FINGER_CANCELED)) {
            check(type) {
                touchId = 0xF123_4567_89AB_CDEFuL.toLong()
                fingerId = 0xE123_4567_89AB_CDEFuL.toLong()
                windowId = 0xD000_0004u.toInt()
                x = 0.125f
                y = 0.25f
                dx = -0.375f
                dy = 0.5f
            }
        }
    }

    @Test
    fun gamepadsGiveTheirIdButtonAndAxis() {
        for (type in listOf(SDL_EVENT_GAMEPAD_ADDED, SDL_EVENT_GAMEPAD_REMOVED)) {
            check(type) { which = 0xC000_0005u.toInt() }
        }
        for (type in listOf(SDL_EVENT_GAMEPAD_BUTTON_DOWN, SDL_EVENT_GAMEPAD_BUTTON_UP)) {
            check(type) {
                which = 0xC000_0006u.toInt()
                a = 14
            }
        }
        for (position in listOf(-32768, -12_345, 32_767)) {
            check(SDL_EVENT_GAMEPAD_AXIS_MOTION) {
                which = 0xC000_0007u.toInt()
                a = 3
                b = position
            }
        }
    }

    @Test
    fun windowsGiveTheirSizeOrTheirId() {
        check(SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED) {
            a = 2560
            b = 1440
        }
        for (type in listOf(SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED, SDL_EVENT_WINDOW_SAFE_AREA_CHANGED)) {
            check(type) { windowId = 0xD000_0008u.toInt() }
        }
    }

    @Test
    fun aWaitFillsTheRecordAsAPollDoes() {
        platformEventSource().use { source ->
            val read = EventRecord()
            assertFalse(source.wait(read, milliseconds = 1))
            pushEvent(SDL_EVENT_KEY_DOWN, timestamp = 7L) { a = 97 }
            assertTrue(source.wait(read, milliseconds = 1000))
            assertEquals(SDL_EVENT_KEY_DOWN, read.type)
            assertEquals(7L, read.timestamp)
            assertEquals(97, read.a)
        }
    }

    @Test
    fun aGamepadThatIsNotThereAndAWindowThatIsNotThereAreAnswered() {
        platformEventSource().use { source ->
            assertEquals(0L, source.openGamepad(4_000_000_000u))
            assertEquals(0f, source.pixelDensityOf(4_000_000_000u))
            val area = intArrayOf(1, 2, 3, 4)
            assertFalse(source.readSafeArea(4_000_000_000u, area))
            assertEquals(listOf(1, 2, 3, 4), area.toList())
        }
    }
}
