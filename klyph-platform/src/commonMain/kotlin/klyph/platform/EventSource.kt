// What EventPump asks the platform and the record its events arrive in, so the pump itself is written once.
@file:Suppress("TooManyFunctions")

package klyph.platform

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * The fields [EventPump] reads from one SDL event, whatever its kind, so the translation is
 * written once. A pump makes one and every poll fills it: [type] and [timestamp] for each event,
 * and of the rest the fields of its kind alone. The others hold nothing to read: what an earlier
 * event left on Kotlin/Native, and 0 on the JVM.
 * SDL's unsigned numbers are kept bit for bit in the signed type of the same width.
 *
 * | Kind of event | Fields |
 * |---|---|
 * | quit, focus gained, focus lost | none |
 * | key down, key up | [a] key code, [b] scancode, [flag] whether it is a repeat |
 * | mouse motion | [which] mouse, [x], [y], [dx], [dy] |
 * | mouse button down, up | [which] mouse, [a] SDL's button number, [b] clicks, [x], [y] |
 * | mouse wheel | [which] mouse, [flag] whether the direction is flipped, [x], [y] the scrolled amounts |
 * | finger down, motion, up, cancel | [touchId], [fingerId], [windowId], [x], [y], [dx], [dy] in fractions of the window |
 * | gamepad added, removed | [which] gamepad |
 * | gamepad button down, up | [which] gamepad, [a] button |
 * | gamepad axis | [which] gamepad, [a] axis, [b] value |
 * | pixel size changed | [a] width, [b] height |
 * | display scale changed, safe area changed | [windowId] |
 */
internal class EventRecord {
    /** SDL's event type. */
    var type: Int = 0

    /** When the event happened, in nanoseconds since SDL started. */
    var timestamp: Long = 0L

    /** The window the event names. */
    var windowId: Int = 0

    /** The mouse or gamepad the event came from. */
    var which: Int = 0

    /** The first number of the event's kind. */
    var a: Int = 0

    /** The second number of the event's kind. */
    var b: Int = 0

    /** The yes or no of the event's kind. */
    var flag: Boolean = false

    /** The touch device of a finger event. */
    var touchId: Long = 0L

    /** The finger of a finger event. */
    var fingerId: Long = 0L

    /** Horizontal position or scrolled amount. */
    var x: Float = 0f

    /** Vertical position or scrolled amount. */
    var y: Float = 0f

    /** Horizontal movement. */
    var dx: Float = 0f

    /** Vertical movement. */
    var dy: Float = 0f

    override fun toString(): String = "EventRecord(type=$type, timestamp=$timestamp)"
}

/**
 * Everything [EventPump] asks the platform: SDL's event queue, the gamepads, two values of a window
 * and the lifecycle watch. A gamepad is the address of its native object. [close] frees what the
 * source holds itself; the pump removes the watch and closes the gamepads first. Tests give the
 * pump a fake scripted with records.
 */
internal interface EventSource : AutoCloseable {
    /** Takes the next event off the queue into [record] and returns `true`, or returns `false` when it is empty. */
    fun poll(record: EventRecord): Boolean

    /**
     * Waits up to [milliseconds], or without a limit for -1, for an event, takes it into [record]
     * and returns `true`, or returns `false` when none arrives.
     */
    fun wait(record: EventRecord, milliseconds: Int): Boolean

    /** Turns off the events SDL makes from touches for the mouse, from the mouse for touches and from a pen for touches. */
    fun turnOffTouchEmulation()

    /** Opens the gamepad [id] and returns its address, or returns 0 when it cannot be opened. */
    fun openGamepad(id: UInt): Long

    /** Returns the name of the open [gamepad], empty when the platform knows none. */
    fun gamepadName(gamepad: Long): String

    /** Returns `true` when the open [gamepad] has rumble motors. */
    fun gamepadRumbles(gamepad: Long): Boolean

    /** Closes the open [gamepad]. */
    fun closeGamepad(gamepad: Long)

    /** Runs both motors of [gamepad] at [speed] for [milliseconds]. */
    fun rumbleGamepad(gamepad: Long, speed: UShort, milliseconds: UInt)

    /** Returns the pixel density of the window [windowId], or 0 when there is no such window. */
    fun pixelDensityOf(windowId: UInt): Float

    /**
     * Writes the safe area of the window [windowId] into [destination] as x, y, width and height
     * and returns `true`, or returns `false`, leaving it as it was, when it cannot be read.
     */
    fun readSafeArea(windowId: UInt, destination: IntArray): Boolean

    /** Hands [relay] the lifecycle signals from now on and returns `true`, or returns `false` when the watch cannot be added. */
    fun addLifecycleWatch(relay: LifecycleRelay): Boolean

    /** Removes the watch [addLifecycleWatch] added. */
    fun removeLifecycleWatch()

    /**
     * Adds an event no poll models to the queue without calling the watch, so a wait that is
     * running returns.
     */
    fun queueWakeUp()
}

/** Returns the source that reads SDL. */
internal expect fun platformEventSource(): EventSource

/** Whether the system this program was built for sends [LifecycleSignal]s, which iOS and Android do. */
internal expect val platformSendsLifecycleSignals: Boolean

/**
 * Hands lifecycle signals to [listener] from the watch of [source] and keeps what it throws for the
 * poll to throw. SDL's documentation says an event watch may be called from another thread than
 * the one that added it, so the kept exception is an atomic, although on iOS and Android the
 * lifecycle events reach the watch on the thread that pumps events.
 */
@OptIn(ExperimentalAtomicApi::class)
internal class LifecycleRelay(private val listener: (LifecycleSignal) -> Unit, private val source: EventSource) {
    /** The first exception the listener threw since the last [throwFailure]. */
    private val failure = AtomicReference<Throwable?>(null)

    /** Hands [signal] to the listener, keeping what it throws and waking a wait that is running. */
    fun deliver(signal: LifecycleSignal) {
        try {
            listener(signal)
        } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
            // A Kotlin exception must not unwind through SDL's C frames; the poll throws it instead.
            if (failure.compareAndSet(null, e)) {
                // SDL never queues the lifecycle event itself, so without this a wait would sleep on.
                source.queueWakeUp()
            }
        }
    }

    /** Throws, once, the exception the listener threw since the last call. */
    fun throwFailure() {
        // Every poll comes through here, so without a failure it is one load.
        if (failure.load() == null) return
        failure.exchange(null)?.let { throw it }
    }

    override fun toString(): String = "LifecycleRelay(failed=${failure.load() != null})"
}
