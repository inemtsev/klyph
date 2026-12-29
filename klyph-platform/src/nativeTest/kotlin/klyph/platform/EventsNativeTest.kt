package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** The part of [EventsTest] that needs the pump. */
class EventsNativeTest {
    @Test
    fun negativeWaitIsRejected() {
        EventPump().use { pump ->
            assertFailsWith<IllegalArgumentException> { pump.waitOrNull((-1).milliseconds) }
        }
    }

    // Native alone, since the exception's message asks SDL for its error.
    @Test
    fun aPumpWhoseWatchCannotBeAddedClosesItsSourceAndFails() {
        val source = FakeEventSource()
        val refusing = object : EventSource by source {
            override fun addLifecycleWatch(relay: LifecycleRelay): Boolean = false
        }
        val failure = assertFailsWith<SdlException> {
            EventPump({}, watchesLifecycle = true, source = refusing)
        }
        assertTrue(failure.message.orEmpty().startsWith("SDL_AddEventWatch"), failure.message)
        assertEquals(listOf("close"), source.calls)
    }
}
