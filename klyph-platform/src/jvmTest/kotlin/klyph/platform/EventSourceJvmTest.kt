package klyph.platform

import klyph.platform.sdl.SDL_EVENT_FINGER_DOWN
import klyph.platform.sdl.SDL_EVENT_KEY_DOWN
import klyph.platform.sdl.SDL_EVENT_QUIT
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EventSourceJvmTest {
    /** One source and one record, as a pump has: what an event does not set is 0, not what the event before left. */
    @Test
    fun anEventLeavesNothingOfTheEventBeforeItInTheRecord() {
        Sdl.init(setOf(Subsystem.EVENTS))
        try {
            platformEventSource().use { source ->
                val record = EventRecord()
                pushEvent(SDL_EVENT_FINGER_DOWN, timestamp = 1L) {
                    windowId = 3
                    touchId = 5L
                    fingerId = 7L
                    x = 0.25f
                    y = 0.5f
                    dx = 0.125f
                    dy = 0.75f
                }
                pushEvent(SDL_EVENT_KEY_DOWN, timestamp = 2L) {
                    a = 97
                    b = 4
                    flag = true
                }
                pushEvent(SDL_EVENT_QUIT, timestamp = 3L)
                assertTrue(source.poll(record))
                assertEquals("3 5 7 0.25 0.5 0.125 0.75", record.run { "$windowId $touchId $fingerId $x $y $dx $dy" })
                assertTrue(source.poll(record))
                assertEquals(SDL_EVENT_KEY_DOWN, record.type)
                assertEquals("0 0 97 4 true 0 0 0.0 0.0 0.0 0.0", record.fields())
                assertTrue(source.poll(record))
                assertEquals(SDL_EVENT_QUIT, record.type)
                assertEquals(3L, record.timestamp)
                assertEquals("0 0 0 0 false 0 0 0.0 0.0 0.0 0.0", record.fields())
            }
        } finally {
            Sdl.quit()
        }
    }

    /** Returns every field of this record but its type and time. */
    private fun EventRecord.fields(): String = "$windowId $which $a $b $flag $touchId $fingerId $x $y $dx $dy"
}
