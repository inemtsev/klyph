package klyph.platform

import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory

internal actual fun pushEvent(record: EventRecord) {
    SdlTestJni.pushEvent(
        type = record.type,
        timestamp = record.timestamp,
        windowId = record.windowId,
        which = record.which,
        a = record.a,
        b = record.b,
        flag = record.flag,
        touchId = record.touchId,
        fingerId = record.fingerId,
        x = record.x,
        y = record.y,
        dx = record.dx,
        dy = record.dy,
    )
}

internal actual fun pushLifecycleEvent(signal: LifecycleSignal) {
    SdlTestJni.pushLifecycleEvent(signal.number)
}

/** The number sdltesting.c gives this signal, written out so that the tests also hold the engine to the order of the enum. */
internal val LifecycleSignal.number: Int
    get() = when (this) {
        LifecycleSignal.WILL_ENTER_BACKGROUND -> 0
        LifecycleSignal.DID_ENTER_BACKGROUND -> 1
        LifecycleSignal.WILL_ENTER_FOREGROUND -> 2
        LifecycleSignal.DID_ENTER_FOREGROUND -> 3
        LifecycleSignal.LOW_MEMORY -> 4
        LifecycleSignal.TERMINATING -> 5
    }

internal actual fun flushEvents() {
    SdlTestJni.flushEvents()
}

internal actual fun sendUnqueuedLowMemoryDuringAWait(): () -> Boolean {
    val thread = SdlTestJni.startLowMemorySender()
    return { SdlTestJni.finishLowMemorySender(thread) }
}

internal actual fun hintOrNull(name: String): String? = SdlTestJni.getHint(cString(name))?.decodeToString()

internal actual fun selectDummyVideoDriver() {
    SdlTestJni.setVideoDriver(cString("dummy"))
}

internal actual fun resetVideoDriver() {
    SdlTestJni.setVideoDriver(null)
}

internal actual fun windowIdOf(window: Window): UInt = SdlTestJni.getWindowId(window.address).toUInt()

internal actual fun resize(window: Window, width: Int, height: Int) {
    SdlTestJni.setWindowSize(window.address, width, height)
}

private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

/** The size of the smallest object: a header of 12 bytes, padded to a multiple of 8. */
private const val SMALLEST_OBJECT_BYTES = 16

/** Counts what the calling thread allocates, in Kotlin or through JNI. */
internal actual fun allocationsOf(block: () -> Unit): Long {
    val before = threads.currentThreadAllocatedBytes
    block()
    return (threads.currentThreadAllocatedBytes - before) / SMALLEST_OBJECT_BYTES
}
