// The actual declarations of EventSource.kt's expects: the source that reads SDL, and the object its event watch calls.
@file:Suppress("TooManyFunctions")

package klyph.platform

// Android sends the signals and the watch below hands them on, but the frame loop has not run through
// an Android background yet. Turning this on belongs to that work (issue 162).
internal actual val platformSendsLifecycleSignals: Boolean = false

internal actual fun platformEventSource(): EventSource = JniEventSource()

/**
 * Reads SDL through `src/jvmMain/c/events.c`. C copies the fields of an event into two arrays the
 * source owns, so no Kotlin code knows where SDL keeps them and a poll allocates nothing.
 */
private class JniEventSource : EventSource {
    private val integers = LongArray(INTEGER_COUNT)
    private val floats = FloatArray(FLOAT_COUNT)

    /** The handle of the watch, or 0 without one. */
    private var watch = 0L

    override fun poll(record: EventRecord): Boolean {
        val polled = Jni.pollEvent(integers, floats)
        if (polled) fill(record)
        return polled
    }

    override fun wait(record: EventRecord, milliseconds: Int): Boolean {
        val received = Jni.waitEvent(integers, floats, milliseconds)
        if (received) fill(record)
        return received
    }

    /** Copies the arrays into [record]; the elements the event's kind does not set hold what an earlier event left. */
    private fun fill(record: EventRecord) {
        record.type = integers[TYPE].toInt()
        record.timestamp = integers[TIMESTAMP]
        record.windowId = integers[WINDOW_ID].toInt()
        record.which = integers[WHICH].toInt()
        record.a = integers[A].toInt()
        record.b = integers[B].toInt()
        record.flag = integers[FLAG] != 0L
        record.touchId = integers[TOUCH_ID]
        record.fingerId = integers[FINGER_ID]
        record.x = floats[X]
        record.y = floats[Y]
        record.dx = floats[DX]
        record.dy = floats[DY]
    }

    override fun turnOffTouchEmulation() {
        Jni.turnOffTouchEmulation()
    }

    override fun openGamepad(id: UInt): Long = Jni.openGamepad(id.toInt())

    override fun gamepadName(gamepad: Long): String = Jni.getGamepadName(gamepad)?.decodeToString().orEmpty()

    override fun gamepadRumbles(gamepad: Long): Boolean = Jni.hasGamepadRumble(gamepad)

    override fun closeGamepad(gamepad: Long) {
        Jni.closeGamepad(gamepad)
    }

    override fun rumbleGamepad(gamepad: Long, speed: UShort, milliseconds: UInt) {
        Jni.rumbleGamepad(gamepad, speed.toInt(), milliseconds.toInt())
    }

    override fun pixelDensityOf(windowId: UInt): Float = Jni.getPixelDensityById(windowId.toInt())

    override fun readSafeArea(windowId: UInt, destination: IntArray): Boolean = Jni.getSafeAreaById(windowId.toInt(), destination)

    override fun addLifecycleWatch(relay: LifecycleRelay): Boolean {
        watch = Jni.addLifecycleWatch(LifecycleWatch(relay))
        return watch != 0L
    }

    override fun removeLifecycleWatch() {
        if (watch == 0L) return
        Jni.removeLifecycleWatch(watch)
        watch = 0L
    }

    override fun queueWakeUp() {
        Jni.queueWakeUp()
    }

    /** Does nothing: the source holds no native memory of its own. */
    override fun close() = Unit

    override fun toString(): String = "JniEventSource(watching=${watch != 0L})"

    /** The elements of the two arrays, which `events.c` numbers the same way. */
    private companion object {
        const val TYPE = 0
        const val TIMESTAMP = 1
        const val WINDOW_ID = 2
        const val WHICH = 3
        const val A = 4
        const val B = 5
        const val FLAG = 6
        const val TOUCH_ID = 7
        const val FINGER_ID = 8
        const val INTEGER_COUNT = 9

        const val X = 0
        const val Y = 1
        const val DX = 2
        const val DY = 3
        const val FLOAT_COUNT = 4
    }
}

/**
 * What the event watch in `events.c` calls for each lifecycle event, on the thread SDL reports it
 * on. C holds one for as long as the watch is added and looks [deliver] up by name.
 */
internal class LifecycleWatch(private val relay: LifecycleRelay) {
    /**
     * Hands on the [signal]th of the [LifecycleSignal]s, which `events.c` counts in their order. The
     * relay keeps what the listener throws.
     */
    fun deliver(signal: Int) {
        relay.deliver(LifecycleSignal.entries[signal])
    }
}
