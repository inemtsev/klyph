package klyph.platform

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.milliseconds

/** The part of [EventsTest] that needs the pump. */
class EventsNativeTest {
    @Test
    fun negativeWaitIsRejected() {
        EventPump().use { pump ->
            assertFailsWith<IllegalArgumentException> { pump.waitOrNull((-1).milliseconds) }
        }
    }
}
