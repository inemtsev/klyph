// One actual for each of EventSource.kt's expects.
@file:Suppress("TooManyFunctions")

package klyph.platform

// Android sends the signals; what the engine does with them is the frame-loop story's (#162).
internal actual val platformSendsLifecycleSignals: Boolean = true

internal actual fun platformEventSource(): EventSource = JniEventSource()

/** The source the JNI layer will fill. */
private class JniEventSource : EventSource {
    override fun poll(record: EventRecord): Boolean = jniNotYet()

    override fun wait(record: EventRecord, milliseconds: Int): Boolean = jniNotYet()

    override fun turnOffTouchEmulation(): Unit = jniNotYet()

    override fun openGamepad(id: UInt): Long = jniNotYet()

    override fun gamepadName(gamepad: Long): String = jniNotYet()

    override fun gamepadRumbles(gamepad: Long): Boolean = jniNotYet()

    override fun closeGamepad(gamepad: Long): Unit = jniNotYet()

    override fun rumbleGamepad(gamepad: Long, speed: UShort, milliseconds: UInt): Unit = jniNotYet()

    override fun pixelDensityOf(windowId: UInt): Float = jniNotYet()

    override fun readSafeArea(windowId: UInt, destination: IntArray): Boolean = jniNotYet()

    override fun addLifecycleWatch(relay: LifecycleRelay): Boolean = jniNotYet()

    override fun removeLifecycleWatch(): Unit = jniNotYet()

    override fun queueWakeUp(): Unit = jniNotYet()

    override fun close(): Unit = jniNotYet()

    override fun toString(): String = "JniEventSource"
}
