package klyph.app

import klyph.platform.LifecycleSignal
import klyph.platform.Sdl
import klyph.platform.printError

/** How far the app is from the player's attention, as [AppLifecycle] tracks it. */
internal enum class LifecycleState {
    /** In front of the player and running. */
    ACTIVE,

    /** Covered by Control Center, the notification list, the app switcher or the lock screen; it keeps running and drawing. */
    INACTIVE,

    /** In the background: no frame runs, nothing is drawn and the audio device is paused. */
    BACKGROUND,
}

/** Pauses and resumes the sound the player hears, the audio device in the running app. */
internal interface AudioSwitch {
    /** Stops the sound until [resume]. */
    fun pause()

    /** Starts the sound again after [pause]. */
    fun resume()
}

/**
 * Follows the [LifecycleSignal]s a phone sends and acts on them as they arrive, from inside the
 * poll that is running, because the system may stop the process before the next one.
 *
 * [LifecycleSignal.WILL_ENTER_BACKGROUND] makes an active app [LifecycleState.INACTIVE].
 * [LifecycleSignal.DID_ENTER_BACKGROUND] makes it [LifecycleState.BACKGROUND], counts the trip in
 * [backgroundEntryCount], runs [save] and then [suspend], and pauses [audio], and
 * [LifecycleSignal.DID_ENTER_FOREGROUND] makes it active again from either, resuming [audio] if it
 * was paused. [LifecycleSignal.TERMINATING] runs [save] and [suspend] when they have not
 * run since the app was last active and then calls [endProcess], which in an app on iOS prints
 * that no SHUTDOWN system ran and ends the process with status 2, so that UIKit's own exit with
 * status 0 does not pass for a run that reached its end. [LifecycleSignal.LOW_MEMORY] marks a warning that
 * [takeMemoryWarning] hands out once. [LifecycleSignal.WILL_ENTER_FOREGROUND] changes nothing:
 * the app is back only when it is active again. [saveAtEnd], called by the loop after the last
 * frame of a run that ended by itself, runs [save] alone unless it has run and no frame has begun
 * since.
 *
 * [isActive], which `App.isActive` reads, is `false` whenever the state is not
 * [LifecycleState.ACTIVE], and also in the first frame that runs its systems after the app left
 * that state with no such frame in between, so a system that reads it every frame sees every
 * departure, even a trip to the background and back that no frame ran during. [beginFrame], which
 * the frame intake calls as a frame goes on to its systems, moves that frame along.
 *
 * iOS sends every signal twice, so a signal that would not change the state does nothing: a
 * repeat runs [save] and [suspend] once and pauses or resumes [audio] once. [endProcess] is called for every
 * [LifecycleSignal.TERMINATING], the repeat included; the real one never returns from the first,
 * and a test's fake that returns sees two calls.
 *
 * "Since the app was last active" holds in every order: leaving [LifecycleState.ACTIVE] and
 * becoming active again both forget that [save] and [suspend] ran. In an app the process ends at
 * [LifecycleSignal.TERMINATING], so that matters only where [endProcess] returns, on a desktop,
 * which sends no signal, and in the tests, where a termination followed by more signals still
 * lets the next trip to the background run them. A quit in the background, or one that comes with
 * the return, ends the run with no frame after they ran on the way there, so [saveAtEnd] then runs
 * nothing.
 *
 * [save] and [suspend] run as one sequence: if [save] throws, [suspend] does not run. If either
 * throws, the audio is paused all the same and the exception propagates, and a later
 * [LifecycleSignal.TERMINATING] or [saveAtEnd] does not run them again. At [LifecycleSignal.TERMINATING]
 * the exception is given to [report] at once, because the process ends before the poll that
 * would throw it returns, and then [endProcess] is called; when it returns, the exception
 * propagates.
 */
internal class AppLifecycle(
    private val save: () -> Unit,
    private val suspend: () -> Unit,
    private val audio: AudioSwitch,
    private val report: (Throwable) -> Unit = ::reportTerminationFailure,
    private val endProcess: () -> Unit = Sdl::exitTerminated,
) {
    /** The state the signals so far have left the app in. */
    var state: LifecycleState = LifecycleState.ACTIVE
        private set

    /** Whether [save], and [suspend] after it, have run since the app was last active. */
    private var hasLeft = false

    /** Whether a low memory warning came that [takeMemoryWarning] has not handed out yet. */
    private var hasMemoryWarning = false

    /** Whether the app is in the background, where no frame runs. */
    val isInBackground: Boolean
        get() = state == LifecycleState.BACKGROUND

    /** How many times the app has left [LifecycleState.ACTIVE]. */
    private var departureCount = 0

    /** [departureCount] as the frame before the current one went on to its systems. */
    private var departuresSeen = 0

    /** [departureCount] as the current frame, the last to go on to its systems, did so. */
    private var departuresAtFrame = 0

    /** How many frames have gone on to their systems, counted by [beginFrame]. */
    private var frameCount = 0L

    /** [frameCount] when [save] last began, or -1 before it first did. */
    private var frameCountAtSave = -1L

    /**
     * Whether a frame's systems should treat the app as the active one: `false` whenever the state
     * is not [LifecycleState.ACTIVE], and in the first frame after a departure that no frame saw.
     */
    val isActive: Boolean
        get() = state == LifecycleState.ACTIVE && departureCount == departuresSeen

    /**
     * Marks the start of a frame's systems: from here [isActive] answers for this frame, so a
     * departure that the frame before did not see reads as inactive now and is seen from the next
     * frame on.
     */
    fun beginFrame() {
        departuresSeen = departuresAtFrame
        departuresAtFrame = departureCount
        frameCount++
    }

    /**
     * How many times the app has gone to the background, counting each trip once however often
     * the system repeats the signal. A change tells a reader that a trip happened since it last
     * looked, even one that began and ended between two of its looks.
     */
    var backgroundEntryCount: Int = 0
        private set

    /** Acts on [signal] as the class describes. */
    fun handle(signal: LifecycleSignal) {
        when (signal) {
            LifecycleSignal.WILL_ENTER_BACKGROUND -> if (state == LifecycleState.ACTIVE) leaveActive(LifecycleState.INACTIVE)
            LifecycleSignal.DID_ENTER_BACKGROUND -> if (state != LifecycleState.BACKGROUND) enterBackground()
            LifecycleSignal.WILL_ENTER_FOREGROUND -> Unit
            LifecycleSignal.DID_ENTER_FOREGROUND -> if (state != LifecycleState.ACTIVE) becomeActive()
            LifecycleSignal.LOW_MEMORY -> hasMemoryWarning = true
            LifecycleSignal.TERMINATING -> terminate()
        }
    }

    /** Moves an active app to [next], forgetting a [save] and [suspend] run while it was still active. */
    private fun leaveActive(next: LifecycleState) {
        hasLeft = false
        departureCount++
        state = next
    }

    private fun terminate() {
        try {
            leaveOnce()
        } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
            report(e)
            endProcess()
            throw e
        }
        endProcess()
    }

    /** Returns `true` once for each low memory warning since the last call, and `false` otherwise. */
    fun takeMemoryWarning(): Boolean {
        val warned = hasMemoryWarning
        hasMemoryWarning = false
        return warned
    }

    private fun enterBackground() {
        if (state == LifecycleState.ACTIVE) leaveActive(LifecycleState.BACKGROUND) else state = LifecycleState.BACKGROUND
        backgroundEntryCount++
        try {
            leaveOnce()
        } finally {
            audio.pause()
        }
    }

    private fun becomeActive() {
        val wasInBackground = state == LifecycleState.BACKGROUND
        state = LifecycleState.ACTIVE
        hasLeft = false
        if (wasInBackground) audio.resume()
    }

    /** Runs [save] and then [suspend], unless they have run since the app was last active. */
    private fun leaveOnce() {
        if (hasLeft) return
        hasLeft = true
        frameCountAtSave = frameCount
        save()
        suspend()
    }

    /**
     * Runs [save], and not [suspend], unless it has run and no frame has gone on to its systems
     * since, as the loop does once after the last frame of a run that ended by itself. An
     * exception from [save] propagates.
     */
    fun saveAtEnd() {
        if (frameCountAtSave == frameCount) return
        hasLeft = true
        frameCountAtSave = frameCount
        save()
    }

    override fun toString(): String = "AppLifecycle(state=$state)"
}

/** Prints [failure], which an `onSave` or `onSuspend` action threw as the system ends the app, with its stack trace. */
private fun reportTerminationFailure(failure: Throwable) {
    printError("klyph: an onSave or onSuspend action threw as the app was ending: " + failure.stackTraceToString().trimEnd())
}
