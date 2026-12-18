package klyph.app

import klyph.platform.LifecycleSignal
import klyph.platform.Sdl
import klyph.platform.printError

/** How far the app is from the player's attention, as [AppLifecycle] tracks it. */
internal enum class LifecycleState {
    /** In front of the player and running. */
    ACTIVE,

    /** Covered by Control Center, a notification, a call or the app switcher; it keeps running and drawing. */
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
 * [backgroundEntryCount], runs [suspend] and pauses [audio], and
 * [LifecycleSignal.DID_ENTER_FOREGROUND] makes it active again from either, resuming [audio] if it
 * was paused. [LifecycleSignal.TERMINATING] runs [suspend] when it has not
 * run since the app was last active and then calls [endProcess], which in an app on iOS prints
 * that no SHUTDOWN system ran and ends the process with status 2, so that UIKit's own exit with
 * status 0 does not pass for a run that reached its end. [LifecycleSignal.LOW_MEMORY] marks a warning that
 * [takeMemoryWarning] hands out once. [LifecycleSignal.WILL_ENTER_FOREGROUND] changes nothing:
 * the app is back only when it is active again.
 *
 * iOS sends every signal twice, so a signal that would not change the state does nothing: a
 * repeat runs [suspend] once and pauses or resumes [audio] once. [endProcess] is called for every
 * [LifecycleSignal.TERMINATING], the repeat included; the real one never returns from the first,
 * and a test's fake that returns sees two calls.
 *
 * "Since the app was last active" holds in every order: leaving [LifecycleState.ACTIVE] and
 * becoming active again both forget that [suspend] ran. In an app the process ends at
 * [LifecycleSignal.TERMINATING], so that matters only where [endProcess] returns, on a desktop,
 * which sends no signal, and in the tests, where a termination followed by more signals still
 * lets the next trip to the background run [suspend].
 *
 * If [suspend] throws, the audio is paused all the same and the exception propagates, and a later
 * [LifecycleSignal.TERMINATING] does not run [suspend] again. At [LifecycleSignal.TERMINATING]
 * the exception is given to [report] at once, because the process ends before the poll that
 * would throw it returns, and then [endProcess] is called; when it returns, the exception
 * propagates.
 */
internal class AppLifecycle(
    private val suspend: () -> Unit,
    private val audio: AudioSwitch,
    private val report: (Throwable) -> Unit = ::reportTerminationFailure,
    private val endProcess: () -> Unit = Sdl::exitTerminated,
) {
    /** The state the signals so far have left the app in. */
    var state: LifecycleState = LifecycleState.ACTIVE
        private set

    /** Whether [suspend] has run since the app was last active. */
    private var hasSuspended = false

    /** Whether a low memory warning came that [takeMemoryWarning] has not handed out yet. */
    private var hasMemoryWarning = false

    /** Whether the app is in the background, where no frame runs. */
    val isInBackground: Boolean
        get() = state == LifecycleState.BACKGROUND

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

    /** Moves an active app to [next], forgetting a [suspend] run while it was still active. */
    private fun leaveActive(next: LifecycleState) {
        hasSuspended = false
        state = next
    }

    private fun terminate() {
        try {
            suspendOnce()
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
            suspendOnce()
        } finally {
            audio.pause()
        }
    }

    private fun becomeActive() {
        val wasInBackground = state == LifecycleState.BACKGROUND
        state = LifecycleState.ACTIVE
        hasSuspended = false
        if (wasInBackground) audio.resume()
    }

    private fun suspendOnce() {
        if (hasSuspended) return
        hasSuspended = true
        suspend()
    }

    override fun toString(): String = "AppLifecycle(state=$state)"
}

/** Prints [failure], which an `onSuspend` action threw as the system ends the app, with its stack trace. */
private fun reportTerminationFailure(failure: Throwable) {
    printError("klyph: an onSuspend action threw as the app was ending: " + failure.stackTraceToString().trimEnd())
}
