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
    fun aPumpWhoseWatchCannotBeAddedClosesItsSourceAndTouchScreensAndFails() {
        val source = FakeEventSource()
        val screens = ClosingScreens()
        val refusing = object : EventSource by source {
            override fun addLifecycleWatch(relay: LifecycleRelay): Boolean = false
        }
        val failure = assertFailsWith<SdlException> {
            EventPump({}, watchesLifecycle = true, touchScreens = screens, source = refusing)
        }
        assertTrue(failure.message.orEmpty().startsWith("SDL_AddEventWatch"), failure.message)
        assertEquals(listOf("close"), source.calls)
        assertEquals(1, screens.closes)
    }

    /** Touch screens that are never asked anything and count how often they are closed. */
    private class ClosingScreens : TouchScreens, AutoCloseable {
        var closes = 0

        override val width: Float get() = 0f
        override val height: Float get() = 0f

        override fun isScreen(touchId: ULong): Boolean = false

        override fun readSizeOf(windowId: UInt): Boolean = false

        override fun close() {
            closes++
        }

        override fun toString(): String = "ClosingScreens(closes=$closes)"
    }
}
