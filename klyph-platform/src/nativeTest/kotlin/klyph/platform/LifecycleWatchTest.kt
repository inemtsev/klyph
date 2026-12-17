package klyph.platform

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import sdl3.SDL_Delay
import sdl3.SDL_EVENT_DID_ENTER_BACKGROUND
import sdl3.SDL_EVENT_DID_ENTER_FOREGROUND
import sdl3.SDL_EVENT_FIRST
import sdl3.SDL_EVENT_KEY_DOWN
import sdl3.SDL_EVENT_LAST
import sdl3.SDL_EVENT_LOW_MEMORY
import sdl3.SDL_EVENT_TERMINATING
import sdl3.SDL_EVENT_USER
import sdl3.SDL_EVENT_WILL_ENTER_BACKGROUND
import sdl3.SDL_EVENT_WILL_ENTER_FOREGROUND
import sdl3.SDL_Event
import sdl3.SDL_FlushEvent
import sdl3.SDL_FlushEvents
import sdl3.SDL_PushEvent
import sdl3.SDL_RunOnMainThread
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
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
import kotlin.time.Duration.Companion.hours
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
    /** The record every push sends, made once so a push allocates nothing of its own. */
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

    /** Returns a pump that watches for lifecycle signals on every system, the macOS host included. */
    private fun watchingPump(listener: (LifecycleSignal) -> Unit): EventPump = EventPump(listener, watchesLifecycle = true)

    /** Pushes an event of [type] with no other content into SDL. */
    private fun push(type: UInt) {
        event.type = type
        event.common.timestamp = 0u
        SDL_PushEvent(event.ptr)
    }

    @Test
    fun everyLifecycleEventReachesTheListener() {
        val signals = mutableListOf<LifecycleSignal>()
        watchingPump { signals += it }.use { pump ->
            push(SDL_EVENT_WILL_ENTER_BACKGROUND)
            push(SDL_EVENT_DID_ENTER_BACKGROUND)
            push(SDL_EVENT_WILL_ENTER_FOREGROUND)
            push(SDL_EVENT_DID_ENTER_FOREGROUND)
            push(SDL_EVENT_LOW_MEMORY)
            push(SDL_EVENT_TERMINATING)
            // The watch ran inside each push; the queued copies are skipped.
            assertEquals<List<LifecycleSignal>>(LifecycleSignal.entries.toList(), signals)
            assertFalse(pump.pollNext())
        }
    }

    @Test
    fun otherEventsDoNotReachTheListener() {
        val signals = mutableListOf<LifecycleSignal>()
        watchingPump { signals += it }.use { pump ->
            push(SDL_EVENT_USER)
            assertNull(pump.pollOrNull())
            assertTrue(signals.isEmpty())
        }
    }

    @Test
    fun aClosedPumpNoLongerWatches() {
        val signals = mutableListOf<LifecycleSignal>()
        watchingPump { signals += it }.close()
        push(SDL_EVENT_LOW_MEMORY)
        assertTrue(signals.isEmpty())
    }

    @Test
    fun theListenersExceptionIsThrownFromThePoll() {
        val failure = IllegalStateException("The save folder is full.")
        watchingPump { throw failure }.use { pump ->
            // Nothing escapes into SDL: the push returns.
            push(SDL_EVENT_DID_ENTER_BACKGROUND)
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.pollNext() })
            // Thrown once.
            assertFalse(pump.pollNext())
            push(SDL_EVENT_TERMINATING)
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.pollOrNull() })
            push(SDL_EVENT_LOW_MEMORY)
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.waitOrNull(1.milliseconds) })
        }
    }

    @Test
    fun aWaitThrowsAFailureKeptBeforeItWithNothingQueued() {
        val failure = IllegalStateException("The save folder is full.")
        watchingPump { throw failure }.use { pump ->
            push(SDL_EVENT_DID_ENTER_BACKGROUND)
            // As UIKit's signal leaves it: the failure kept and nothing in the queue to wake a wait.
            SDL_FlushEvents(SDL_EVENT_FIRST, SDL_EVENT_LAST)
            val start = TimeSource.Monotonic.markNow()
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.waitOrNull(LONG_WAIT) })
            assertTrue(start.elapsedNow() < LONG_WAIT / 2, "The wait took ${start.elapsedNow()} to throw.")
        }
    }

    /**
     * On iOS the watch runs inside the pump of a wait, on the main thread, and SDL queues nothing.
     * Here another thread asks SDL to run [pushUnqueuedLowMemory] on the main thread, which SDL does
     * from inside the pump of the wait that is running, as UIKit runs the watch.
     */
    @OptIn(ObsoleteWorkersApi::class)
    @Test
    fun aFailureInTheMiddleOfAWaitEndsTheWait() {
        val failure = IllegalStateException("The save folder is full.")
        watchingPump { throw failure }.use { pump ->
            val worker = Worker.start(name = "lifecycle sender")
            try {
                val sent = worker.execute(TransferMode.SAFE, {}) {
                    // Long enough for the main thread to be waiting in SDL's loop.
                    SDL_Delay(100u)
                    SDL_RunOnMainThread(pushUnqueuedLowMemory, null, false)
                }
                val start = TimeSource.Monotonic.markNow()
                assertSame(failure, assertFailsWith<IllegalStateException> { pump.waitOrNull(LONG_WAIT) })
                assertTrue(start.elapsedNow() < LONG_WAIT / 2, "The wait took ${start.elapsedNow()} to throw.")
                assertTrue(sent.result)
            } finally {
                worker.requestTermination().result
            }
        }
    }

    @Test
    fun theWatchIsAddedOnlyWhereTheSystemSendsSignals() {
        val signals = mutableListOf<LifecycleSignal>()
        EventPump { signals += it }.use {
            push(SDL_EVENT_DID_ENTER_BACKGROUND)
            // In the simulator the watch is there; on a desktop host it is not.
            assertEquals(platformSendsLifecycleSignals, signals.isNotEmpty())
        }
    }

    @Test
    fun aPumpWithoutAListenerSkipsLifecycleEvents() {
        EventPump().use { pump ->
            push(SDL_EVENT_DID_ENTER_BACKGROUND)
            assertFalse(pump.pollNext())
        }
    }

    /**
     * The watch runs for every event SDL adds, so for the others it must allocate nothing. The
     * count is the garbage collector's, as in klyph-physics' `AllocationTest`: collect, push, collect
     * again, and every object the pushes made was either freed or kept by the second collection.
     * Filling the record in Kotlin makes objects of its own, so the same pushes without a watch are
     * taken off.
     */
    @OptIn(NativeRuntimeApi::class, ExperimentalStdlibApi::class)
    @Test
    fun theWatchAllocatesNothing() {
        val pushes = 2_000
        fun pushMany(type: UInt) {
            repeat(pushes) { push(type) }
            SDL_FlushEvents(SDL_EVENT_FIRST, SDL_EVENT_LAST)
        }
        val unwatched = EventPump().use {
            pushMany(SDL_EVENT_KEY_DOWN)
            allocationsOf { pushMany(SDL_EVENT_KEY_DOWN) }
        }
        var calls = 0
        watchingPump { calls++ }.use {
            pushMany(SDL_EVENT_KEY_DOWN)
            pushMany(SDL_EVENT_LOW_MEMORY)
            calls = 0
            val keys = allocationsOf { pushMany(SDL_EVENT_KEY_DOWN) } - unwatched
            val lifecycle = allocationsOf { pushMany(SDL_EVENT_LOW_MEMORY) } - unwatched
            assertEquals(pushes, calls)
            // One object a push would show as thousands; reading the statistics makes a few dozen.
            assertTrue(keys < pushes / 10, "$pushes key events made $keys objects in the watch.")
            assertTrue(lifecycle < pushes / 10, "$pushes lifecycle events made $lifecycle objects in the watch.")
        }
    }

    @OptIn(NativeRuntimeApi::class, ExperimentalStdlibApi::class)
    private fun allocationsOf(block: () -> Unit): Long {
        val interval = GC.regularGCInterval
        val target = GC.targetHeapBytes
        val autotune = GC.autotune
        GC.autotune = false
        GC.regularGCInterval = 24.hours
        GC.targetHeapBytes = 1L shl 34
        try {
            GC.collect()
            val before = checkNotNull(GC.lastGCInfo)
            val keptBefore = before.sweepStatistics.values.sumOf { it.keptCount }
            block()
            GC.collect()
            val after = checkNotNull(GC.lastGCInfo)
            assertTrue(after.epoch == before.epoch + 1, "A collection ran while the block did, so it allocated.")
            val swept = after.sweepStatistics.values.sumOf { it.sweptCount }
            val keptAfter = after.sweepStatistics.values.sumOf { it.keptCount }
            return swept + (keptAfter - keptBefore)
        } finally {
            GC.regularGCInterval = interval
            GC.targetHeapBytes = target
            GC.autotune = autotune
        }
    }

    private companion object {
        /** A wait long enough that one cut short by the pump is told apart from one that ran out. */
        val LONG_WAIT: Duration = 6.seconds

        /**
         * Sends a low memory event to the watches and takes it off the queue again, so the watch
         * runs as it does for UIKit's signal and nothing queued is left to wake a wait.
         */
        val pushUnqueuedLowMemory = staticCFunction { _: COpaquePointer? ->
            memScoped {
                val lowMemory = alloc<SDL_Event>()
                lowMemory.type = SDL_EVENT_LOW_MEMORY
                lowMemory.common.timestamp = 0u
                SDL_PushEvent(lowMemory.ptr)
            }
            SDL_FlushEvent(SDL_EVENT_LOW_MEMORY)
        }
    }
}
