package klyph.platform

import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** What the lifecycle watch does with the JVM's own things: a thread it does not know, and its errors. */
class LifecycleWatchJvmTest {
    @BeforeTest
    fun startEvents() {
        Sdl.init(setOf(Subsystem.EVENTS))
    }

    @AfterTest
    fun stopEvents() {
        Sdl.quit()
    }

    @Test
    fun aSignalOnAThreadOfSdlsReachesTheListenerAndTheThreadIsDetached() {
        val threads = Collections.synchronizedList(mutableListOf<Thread>())
        EventPump({ threads += Thread.currentThread() }, watchesLifecycle = true).use {
            repeat(10) { SdlTestJni.pushLifecycleEventOnSdlThread(LifecycleSignal.LOW_MEMORY.number) }
        }
        assertEquals(10, threads.size)
        for (thread in threads) {
            assertEquals("klyph events", thread.name)
            assertTrue(thread.isDaemon)
            assertFalse(thread.isAlive, "$thread was not detached.")
        }
    }

    @Test
    fun anExceptionOnAThreadOfSdlsIsThrownFromThePoll() {
        EventPump({ error("The save folder is full.") }, watchesLifecycle = true).use { pump ->
            SdlTestJni.pushLifecycleEventOnSdlThread(LifecycleSignal.DID_ENTER_BACKGROUND.number)
            assertFailsWith<IllegalStateException> { pump.pollNext() }
        }
    }

    @Test
    fun anErrorOfTheVirtualMachineIsThrownFromThePoll() {
        EventPump({ recurse(0) }, watchesLifecycle = true).use { pump ->
            pushLifecycleEvent(LifecycleSignal.LOW_MEMORY)
            assertIs<StackOverflowError>(runCatching { pump.pollNext() }.exceptionOrNull())
        }
    }

    private fun recurse(depth: Int): Int = 1 + recurse(depth + 1)

    @Test
    fun theWatchOutlivesACollection() {
        val signals = mutableListOf<LifecycleSignal>()
        EventPump({ signals += it }, watchesLifecycle = true).use {
            repeat(5) { System.gc() }
            pushLifecycleEvent(LifecycleSignal.TERMINATING)
        }
        assertEquals<List<LifecycleSignal>>(listOf(LifecycleSignal.TERMINATING), signals)
    }
}
