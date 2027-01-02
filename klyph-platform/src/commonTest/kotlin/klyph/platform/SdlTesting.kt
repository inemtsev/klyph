package klyph.platform

// What the tests ask SDL directly, past the module's own API: cinterop answers on Kotlin/Native and a
// library only the tests load, src/jvmTest/c, on the JVM.

/** Has SDL queue an event made of the fields of [record] that [EventRecord] lists for its type. SDL stamps a timestamp of 0 itself. */
internal expect fun pushEvent(record: EventRecord)

/** Has SDL queue the event it reports [signal] with, which it hands to the event watches first. */
internal expect fun pushLifecycleEvent(signal: LifecycleSignal)

/** Takes every event off SDL's queue. */
internal expect fun flushEvents()

/**
 * Starts a thread that after 100 milliseconds, long enough for the caller to be waiting in SDL's
 * loop, asks SDL to run a function on the main thread, which SDL does from inside the pump of the
 * wait that is running, as UIKit runs an event watch. The function sends a low memory event to the
 * watches and takes it off the queue again, so nothing queued is left to wake the wait. Returns a
 * function that waits for the thread and returns whether SDL took the request.
 */
internal expect fun sendUnqueuedLowMemoryDuringAWait(): () -> Boolean

/** Returns the value of SDL's hint [name], or `null` when it is not set. */
internal expect fun hintOrNull(name: String): String?

/** Has SDL's video subsystem start on its dummy driver, which needs no display, until [resetVideoDriver]. */
internal expect fun selectDummyVideoDriver()

/** Undoes [selectDummyVideoDriver]. */
internal expect fun resetVideoDriver()

/** Returns SDL's id of [window], which its events carry. */
internal expect fun windowIdOf(window: Window): UInt

/** Resizes [window] to [width] by [height] points, as a player would. */
internal expect fun resize(window: Window, width: Int, height: Int)

/**
 * Returns how many objects [block] allocates: their number on Kotlin/Native, and on the JVM, which
 * counts bytes, the most there can be in them. Counting makes a few dozen of its own, so have the
 * block do the same thing thousands of times and compare with a fraction of that.
 */
internal expect fun allocationsOf(block: () -> Unit): Long

/** Has SDL queue an event of [type] whose other fields [fill] sets. */
internal fun pushEvent(type: Int, timestamp: Long = 0L, fill: EventRecord.() -> Unit = {}) {
    val record = EventRecord()
    record.type = type
    record.timestamp = timestamp
    record.fill()
    pushEvent(record)
}
