package klyph.app

import klyph.platform.LifecycleSignal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Writes what an [AppLifecycle] did to the sound into [log]. */
internal class RecordingAudioSwitch(private val log: MutableList<String>) : AudioSwitch {
    override fun pause() {
        log += "pause"
    }

    override fun resume() {
        log += "resume"
    }
}

class AppLifecycleTest {
    private val log = mutableListOf<String>()
    private val lifecycle = AppLifecycle(suspend = { log += "suspend" }, audio = RecordingAudioSwitch(log), endProcess = { log += "end" })

    /** Hands each of [signals] to the lifecycle twice in a row, as iOS sends them. */
    private fun sendTwice(vararg signals: LifecycleSignal) {
        for (signal in signals) repeat(2) { lifecycle.handle(signal) }
    }

    @Test
    fun aTripToTheBackgroundSuspendsOnceAndPausesTheSoundOnce() {
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND)
        assertEquals(LifecycleState.INACTIVE, lifecycle.state)
        assertTrue(log.isEmpty())
        sendTwice(LifecycleSignal.DID_ENTER_BACKGROUND)
        assertEquals(LifecycleState.BACKGROUND, lifecycle.state)
        assertTrue(lifecycle.isInBackground)
        // The action runs before the sound stops.
        assertEquals(listOf("suspend", "pause"), log)
        sendTwice(LifecycleSignal.WILL_ENTER_FOREGROUND)
        assertEquals(LifecycleState.BACKGROUND, lifecycle.state)
        sendTwice(LifecycleSignal.DID_ENTER_FOREGROUND)
        assertEquals(LifecycleState.ACTIVE, lifecycle.state)
        assertEquals(listOf("suspend", "pause", "resume"), log)
    }

    @Test
    fun everyTripSuspendsAgain() {
        repeat(3) {
            sendTwice(
                LifecycleSignal.WILL_ENTER_BACKGROUND,
                LifecycleSignal.DID_ENTER_BACKGROUND,
                LifecycleSignal.WILL_ENTER_FOREGROUND,
                LifecycleSignal.DID_ENTER_FOREGROUND,
            )
        }
        assertEquals(List(3) { listOf("suspend", "pause", "resume") }.flatten(), log)
        assertEquals(3, lifecycle.backgroundEntryCount)
    }

    @Test
    fun onlyATripToTheBackgroundIsCounted() {
        // Control Center and back: inactive only.
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        sendTwice(LifecycleSignal.LOW_MEMORY)
        assertEquals(0, lifecycle.backgroundEntryCount)
        // A lock: active again for a moment, then the background.
        sendTwice(
            LifecycleSignal.WILL_ENTER_BACKGROUND,
            LifecycleSignal.DID_ENTER_FOREGROUND,
            LifecycleSignal.WILL_ENTER_BACKGROUND,
            LifecycleSignal.DID_ENTER_BACKGROUND,
        )
        assertEquals(1, lifecycle.backgroundEntryCount)
    }

    @Test
    fun beingInactiveAloneNeitherSuspendsNorTouchesTheSound() {
        // Control Center: the app resigns active and becomes active again, with no foreground event first.
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        assertEquals(LifecycleState.ACTIVE, lifecycle.state)
        assertTrue(log.isEmpty())
    }

    @Test
    fun terminatingSuspendsAnActiveAppOnceAndThenEndsTheProcess() {
        sendTwice(LifecycleSignal.TERMINATING)
        // The real end never returns; the fake does, so the repeat calls it again.
        assertEquals(listOf("suspend", "end", "end"), log)
    }

    @Test
    fun terminatingInTheBackgroundDoesNotSuspendAgainButEndsTheProcess() {
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND, LifecycleSignal.TERMINATING)
        assertEquals(listOf("suspend", "pause", "end", "end"), log)
    }

    @Test
    fun terminatingAfterAReturnSuspendsAgain() {
        sendTwice(LifecycleSignal.DID_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_FOREGROUND, LifecycleSignal.TERMINATING)
        assertEquals(listOf("suspend", "pause", "resume", "suspend", "end", "end"), log)
    }

    @Test
    fun terminatingWhileInactiveSuspends() {
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.TERMINATING)
        assertEquals(listOf("suspend", "end", "end"), log)
    }

    @Test
    fun aTerminationCalledOffDoesNotKeepTheNextTripFromSaving() {
        // In an app the process ends at the termination; with an end that returns, the state
        // logic still lets the next trip save.
        sendTwice(LifecycleSignal.TERMINATING)
        sendTwice(
            LifecycleSignal.WILL_ENTER_BACKGROUND,
            LifecycleSignal.DID_ENTER_BACKGROUND,
            LifecycleSignal.WILL_ENTER_FOREGROUND,
            LifecycleSignal.DID_ENTER_FOREGROUND,
        )
        assertEquals(listOf("suspend", "end", "end", "suspend", "pause", "resume"), log)
    }

    @Test
    fun aTerminationCalledOffBeforeABackgroundTripWithoutInactiveSavesToo() {
        sendTwice(LifecycleSignal.TERMINATING, LifecycleSignal.DID_ENTER_BACKGROUND)
        assertEquals(listOf("suspend", "end", "end", "suspend", "pause"), log)
    }

    @Test
    fun anActionThrowingAtTerminationIsReportedAtOnceThenTheProcessEnds() {
        val failure = IllegalStateException("The save folder is full.")
        val throwing = AppLifecycle(
            suspend = { throw failure },
            audio = RecordingAudioSwitch(log),
            report = { log += "report ${it.message}" },
            endProcess = { log += "end" },
        )
        // With an end that returns, the exception still propagates.
        assertEquals(failure, assertFailsWith<IllegalStateException> { throwing.handle(LifecycleSignal.TERMINATING) })
        assertEquals(listOf("report The save folder is full.", "end"), log)
        // The repeat finds the action already run and only ends the process.
        throwing.handle(LifecycleSignal.TERMINATING)
        assertEquals(listOf("report The save folder is full.", "end", "end"), log)
    }

    @Test
    fun anActionThrowingInTheBackgroundIsLeftToThePoll() {
        val reported = mutableListOf<Throwable>()
        val throwing = AppLifecycle(
            suspend = { error("The save folder is full.") },
            audio = RecordingAudioSwitch(log),
            report = { reported += it },
        )
        assertFailsWith<IllegalStateException> { throwing.handle(LifecycleSignal.DID_ENTER_BACKGROUND) }
        assertTrue(reported.isEmpty())
    }

    @Test
    fun aLowMemoryWarningIsTakenOnce() {
        assertFalse(lifecycle.takeMemoryWarning())
        sendTwice(LifecycleSignal.LOW_MEMORY)
        assertTrue(lifecycle.takeMemoryWarning())
        assertFalse(lifecycle.takeMemoryWarning())
        assertEquals(LifecycleState.ACTIVE, lifecycle.state)
        assertTrue(log.isEmpty())
    }

    @Test
    fun aThrowingActionStillPausesTheSoundAndRunsNoMore() {
        val failure = IllegalStateException("The save folder is full.")
        val throwing = AppLifecycle(suspend = { throw failure }, audio = RecordingAudioSwitch(log), endProcess = { log += "end" })
        assertEquals(failure, assertFailsWith<IllegalStateException> { throwing.handle(LifecycleSignal.DID_ENTER_BACKGROUND) })
        assertEquals(listOf("pause"), log)
        assertTrue(throwing.isInBackground)
        // The repeat and a later termination find the action already run.
        throwing.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
        throwing.handle(LifecycleSignal.TERMINATING)
        assertEquals(listOf("pause", "end"), log)
    }

    @Test
    fun toStringNamesTheState() {
        lifecycle.handle(LifecycleSignal.WILL_ENTER_BACKGROUND)
        assertEquals("AppLifecycle(state=INACTIVE)", lifecycle.toString())
    }
}
