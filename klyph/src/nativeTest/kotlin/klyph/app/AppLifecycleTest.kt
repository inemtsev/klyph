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
    private val lifecycle = AppLifecycle(
        save = { log += "save" },
        suspend = { log += "suspend" },
        audio = RecordingAudioSwitch(log),
        endProcess = { log += "end" },
    )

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
        assertEquals(listOf("save", "suspend", "pause"), log)
        sendTwice(LifecycleSignal.WILL_ENTER_FOREGROUND)
        assertEquals(LifecycleState.BACKGROUND, lifecycle.state)
        sendTwice(LifecycleSignal.DID_ENTER_FOREGROUND)
        assertEquals(LifecycleState.ACTIVE, lifecycle.state)
        assertEquals(listOf("save", "suspend", "pause", "resume"), log)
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
        assertEquals(List(3) { listOf("save", "suspend", "pause", "resume") }.flatten(), log)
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
        assertEquals(listOf("save", "suspend", "end", "end"), log)
    }

    @Test
    fun terminatingInTheBackgroundDoesNotSuspendAgainButEndsTheProcess() {
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND, LifecycleSignal.TERMINATING)
        assertEquals(listOf("save", "suspend", "pause", "end", "end"), log)
    }

    @Test
    fun terminatingAfterAReturnSuspendsAgain() {
        sendTwice(LifecycleSignal.DID_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_FOREGROUND, LifecycleSignal.TERMINATING)
        assertEquals(listOf("save", "suspend", "pause", "resume", "save", "suspend", "end", "end"), log)
    }

    @Test
    fun terminatingWhileInactiveSuspends() {
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.TERMINATING)
        assertEquals(listOf("save", "suspend", "end", "end"), log)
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
        assertEquals(listOf("save", "suspend", "end", "end", "save", "suspend", "pause", "resume"), log)
    }

    @Test
    fun aTerminationCalledOffBeforeABackgroundTripWithoutInactiveSavesToo() {
        sendTwice(LifecycleSignal.TERMINATING, LifecycleSignal.DID_ENTER_BACKGROUND)
        assertEquals(listOf("save", "suspend", "end", "end", "save", "suspend", "pause"), log)
    }

    @Test
    fun anActionThrowingAtTerminationIsReportedAtOnceThenTheProcessEnds() {
        val failure = IllegalStateException("The save folder is full.")
        val throwing = AppLifecycle(
            save = {},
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
            save = {},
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
        val throwing = AppLifecycle(
            save = {},
            suspend = { throw failure },
            audio = RecordingAudioSwitch(log),
            endProcess = { log += "end" },
        )
        assertEquals(failure, assertFailsWith<IllegalStateException> { throwing.handle(LifecycleSignal.DID_ENTER_BACKGROUND) })
        assertEquals(listOf("pause"), log)
        assertTrue(throwing.isInBackground)
        // The repeat and a later termination find the action already run.
        throwing.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
        throwing.handle(LifecycleSignal.TERMINATING)
        assertEquals(listOf("pause", "end"), log)
    }

    @Test
    fun isActiveFollowsTheSignalsAsTheyCome() {
        val readings = mutableListOf<Boolean>()

        // Sends the signals during a frame's events, then reads as that frame's systems do; no frame runs in the background.
        fun read(vararg signals: LifecycleSignal) {
            sendTwice(*signals)
            if (!lifecycle.isInBackground) lifecycle.beginFrame()
            readings += lifecycle.isActive
        }
        // No signal, as on a desktop.
        read()
        // Control Center and back.
        read(LifecycleSignal.WILL_ENTER_BACKGROUND)
        read(LifecycleSignal.DID_ENTER_FOREGROUND)
        // A lock: inactive, active again for about a second, then the background.
        read(LifecycleSignal.WILL_ENTER_BACKGROUND)
        read(LifecycleSignal.DID_ENTER_FOREGROUND)
        read(LifecycleSignal.WILL_ENTER_BACKGROUND)
        read(LifecycleSignal.DID_ENTER_BACKGROUND)
        // The unlock: active only once the app is in front again.
        read(LifecycleSignal.WILL_ENTER_FOREGROUND)
        read(LifecycleSignal.DID_ENTER_FOREGROUND)
        // A low memory warning changes nothing.
        read(LifecycleSignal.LOW_MEMORY)
        assertEquals(listOf(true, false, true, false, true, false, false, false, true, true), readings)
    }

    @Test
    fun saveAndSuspendActionsReadTheAppAsInactive() {
        lateinit var reading: AppLifecycle
        reading = AppLifecycle(
            save = { log += "save active=${reading.isActive}" },
            suspend = { log += "suspend active=${reading.isActive}" },
            audio = RecordingAudioSwitch(log),
        )
        reading.handle(LifecycleSignal.WILL_ENTER_BACKGROUND)
        reading.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
        assertEquals(listOf("save active=false", "suspend active=false", "pause"), log)
    }

    @Test
    fun theEndOfARunSavesAnActiveAppOnceAndDoesNotSuspend() {
        lifecycle.saveAtEnd()
        lifecycle.saveAtEnd()
        assertEquals(listOf("save"), log)
    }

    @Test
    fun theEndOfARunSavesAnInactiveApp() {
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND)
        lifecycle.saveAtEnd()
        assertEquals(listOf("save"), log)
    }

    @Test
    fun theEndOfARunInTheBackgroundSavesNoSecondTime() {
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND)
        lifecycle.saveAtEnd()
        assertEquals(listOf("save", "suspend", "pause"), log)
    }

    @Test
    fun theEndOfARunAfterAReturnAndAFrameSavesAgain() {
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        lifecycle.beginFrame()
        lifecycle.saveAtEnd()
        assertEquals(listOf("save", "suspend", "pause", "resume", "save"), log)
    }

    @Test
    fun theEndOfARunRightAfterAReturnSavesNoSecondTime() {
        // A quit that comes with the return: the app is active again, but no frame ran since the save.
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        lifecycle.saveAtEnd()
        assertEquals(listOf("save", "suspend", "pause", "resume"), log)
    }

    @Test
    fun aDepartureNoFrameSawReadsInactiveInTheNextFrameOnly() {
        lifecycle.beginFrame()
        sendTwice(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        // Active again, but the frame that has not begun yet must still see the trip.
        assertFalse(lifecycle.isActive)
        lifecycle.beginFrame()
        assertFalse(lifecycle.isActive)
        lifecycle.beginFrame()
        assertTrue(lifecycle.isActive)
    }

    @Test
    fun aThrowingSaveKeepsTheSuspendActionsFromRunningAndIsNotRunAgain() {
        val failure = IllegalStateException("The save folder is full.")
        val throwing = AppLifecycle(
            save = { throw failure },
            suspend = { log += "suspend" },
            audio = RecordingAudioSwitch(log),
            endProcess = { log += "end" },
        )
        assertEquals(failure, assertFailsWith<IllegalStateException> { throwing.handle(LifecycleSignal.DID_ENTER_BACKGROUND) })
        assertEquals(listOf("pause"), log)
        // A termination and the end of the run find the actions already run.
        throwing.handle(LifecycleSignal.TERMINATING)
        throwing.saveAtEnd()
        assertEquals(listOf("pause", "end"), log)
    }

    @Test
    fun aSaveThrowingAtTerminationIsReportedAtOnceThenTheProcessEnds() {
        val throwing = AppLifecycle(
            save = { error("The save folder is full.") },
            suspend = { log += "suspend" },
            audio = RecordingAudioSwitch(log),
            report = { log += "report ${it.message}" },
            endProcess = { log += "end" },
        )
        assertFailsWith<IllegalStateException> { throwing.handle(LifecycleSignal.TERMINATING) }
        assertEquals(listOf("report The save folder is full.", "end"), log)
    }

    @Test
    fun aSaveThrowingAtTheEndOfARunPropagates() {
        val throwing = AppLifecycle(
            save = { error("The save folder is full.") },
            suspend = { log += "suspend" },
            audio = RecordingAudioSwitch(log),
        )
        assertFailsWith<IllegalStateException> { throwing.saveAtEnd() }
        assertTrue(log.isEmpty())
    }

    @Test
    fun toStringNamesTheState() {
        lifecycle.handle(LifecycleSignal.WILL_ENTER_BACKGROUND)
        assertEquals("AppLifecycle(state=INACTIVE)", lifecycle.toString())
    }
}
