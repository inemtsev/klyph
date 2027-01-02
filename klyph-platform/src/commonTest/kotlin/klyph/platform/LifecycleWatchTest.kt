package klyph.platform

import klyph.platform.sdl.SDL_EVENT_KEY_DOWN
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Drives the pump's lifecycle watch with events pushed through SDL, with the watch forced on so the
 * tests run on the desktop host as well as in the simulator. SDL calls every event watch
 * from `SDL_PushEvent` too, so a pushed lifecycle event reaches the watch as UIKit's would; unlike
 * UIKit's, it is also queued, and the pump's polls skip it as an event they do not model.
 */
class LifecycleWatchTest {
    @BeforeTest
    fun startEvents() {
        Sdl.init(setOf(Subsystem.EVENTS))
    }

    @AfterTest
    fun stopEvents() {
        Sdl.quit()
    }

    /** Returns a pump that watches for lifecycle signals on every system, the macOS host included. */
    private fun watchingPump(listener: (LifecycleSignal) -> Unit): EventPump = EventPump(listener, watchesLifecycle = true)

    @Test
    fun everyLifecycleEventReachesTheListener() {
        val signals = mutableListOf<LifecycleSignal>()
        watchingPump { signals += it }.use { pump ->
            pushLifecycleEvent(LifecycleSignal.WILL_ENTER_BACKGROUND)
            pushLifecycleEvent(LifecycleSignal.DID_ENTER_BACKGROUND)
            pushLifecycleEvent(LifecycleSignal.WILL_ENTER_FOREGROUND)
            pushLifecycleEvent(LifecycleSignal.DID_ENTER_FOREGROUND)
            pushLifecycleEvent(LifecycleSignal.LOW_MEMORY)
            pushLifecycleEvent(LifecycleSignal.TERMINATING)
            // The watch ran inside each push; the queued copies are skipped.
            assertEquals<List<LifecycleSignal>>(LifecycleSignal.entries.toList(), signals)
            assertFalse(pump.pollNext())
        }
    }

    @Test
    fun otherEventsDoNotReachTheListener() {
        val signals = mutableListOf<LifecycleSignal>()
        watchingPump { signals += it }.use { pump ->
            pushEvent(USER_EVENT)
            assertNull(pump.pollOrNull())
            assertTrue(signals.isEmpty())
        }
    }

    @Test
    fun aClosedPumpNoLongerWatches() {
        val signals = mutableListOf<LifecycleSignal>()
        watchingPump { signals += it }.close()
        pushLifecycleEvent(LifecycleSignal.LOW_MEMORY)
        assertTrue(signals.isEmpty())
    }

    @Test
    fun theListenersExceptionIsThrownFromThePoll() {
        val failure = IllegalStateException("The save folder is full.")
        watchingPump { throw failure }.use { pump ->
            // Nothing escapes into SDL: the push returns.
            pushLifecycleEvent(LifecycleSignal.DID_ENTER_BACKGROUND)
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.pollNext() })
            // Thrown once.
            assertFalse(pump.pollNext())
            pushLifecycleEvent(LifecycleSignal.TERMINATING)
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.pollOrNull() })
            pushLifecycleEvent(LifecycleSignal.LOW_MEMORY)
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.waitOrNull(1.milliseconds) })
        }
    }

    @Test
    fun aWaitThrowsAFailureKeptBeforeItWithNothingQueued() {
        val failure = IllegalStateException("The save folder is full.")
        watchingPump { throw failure }.use { pump ->
            pushLifecycleEvent(LifecycleSignal.DID_ENTER_BACKGROUND)
            // As UIKit's signal leaves it: the failure kept and nothing in the queue to wake a wait.
            flushEvents()
            val start = TimeSource.Monotonic.markNow()
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.waitOrNull(LONG_WAIT) })
            assertTrue(start.elapsedNow() < LONG_WAIT / 2, "The wait took ${start.elapsedNow()} to throw.")
        }
    }

    /**
     * On iOS and Android the watch runs inside the pump of a wait, on the thread that waits, and SDL
     * queues nothing. [sendUnqueuedLowMemoryDuringAWait] has SDL do the same here.
     */
    @Test
    fun aFailureInTheMiddleOfAWaitEndsTheWait() {
        val failure = IllegalStateException("The save folder is full.")
        watchingPump { throw failure }.use { pump ->
            val sent = sendUnqueuedLowMemoryDuringAWait()
            val start = TimeSource.Monotonic.markNow()
            val thrown = runCatching { pump.waitOrNull(LONG_WAIT) }.exceptionOrNull()
            val waited = start.elapsedNow()
            assertTrue(sent())
            assertSame<Throwable?>(failure, thrown)
            assertTrue(waited < LONG_WAIT / 2, "The wait took $waited to throw.")
        }
    }

    @Test
    fun theWatchIsAddedOnlyWhereTheSystemSendsSignals() {
        val signals = mutableListOf<LifecycleSignal>()
        EventPump { signals += it }.use {
            pushLifecycleEvent(LifecycleSignal.DID_ENTER_BACKGROUND)
            // In the simulator the watch is there; on a desktop host it is not.
            assertEquals(platformSendsLifecycleSignals, signals.isNotEmpty())
        }
    }

    @Test
    fun aPumpWithoutAListenerSkipsLifecycleEvents() {
        EventPump().use { pump ->
            pushLifecycleEvent(LifecycleSignal.DID_ENTER_BACKGROUND)
            assertFalse(pump.pollNext())
        }
    }

    /**
     * The watch runs for every event SDL adds, so for the others it must allocate nothing. Pushing
     * may make objects of its own, so the same pushes without a watch are taken off.
     */
    @Test
    fun theWatchAllocatesNothing() {
        val key = EventRecord().apply { type = SDL_EVENT_KEY_DOWN }
        fun pushKeys() {
            repeat(PUSHES) { pushEvent(key) }
            flushEvents()
        }
        fun pushLowMemory() {
            repeat(PUSHES) { pushLifecycleEvent(LifecycleSignal.LOW_MEMORY) }
            flushEvents()
        }
        val unwatched = EventPump().use {
            pushKeys()
            allocationsOf { pushKeys() }
        }
        val unwatchedLowMemory = EventPump().use {
            pushLowMemory()
            allocationsOf { pushLowMemory() }
        }
        var calls = 0
        watchingPump { calls++ }.use {
            pushKeys()
            pushLowMemory()
            calls = 0
            val keys = allocationsOf { pushKeys() } - unwatched
            val lifecycle = allocationsOf { pushLowMemory() } - unwatchedLowMemory
            assertEquals(PUSHES, calls)
            // One object a push would show as thousands; counting makes a few dozen.
            assertTrue(keys < PUSHES / 10, "$PUSHES key events allocated $keys in the watch.")
            assertTrue(lifecycle < PUSHES / 10, "$PUSHES lifecycle events allocated $lifecycle in the watch.")
        }
    }

    private companion object {
        /** A wait long enough that one cut short by the pump is told apart from one that ran out. */
        val LONG_WAIT: Duration = 6.seconds

        /** `SDL_EVENT_USER`, the first type SDL leaves to programs, which no poll models. */
        const val USER_EVENT = 0x8000

        const val PUSHES = 2_000
    }
}
