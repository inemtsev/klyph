package klyph.platform

/**
 * The native functions of the JVM tests, in `src/jvmTest/c`, which build SDL's events and ask SDL
 * what the module does not. The build compiles them into a library of their own over the same SDL
 * as `libklyphjni`, so none of it is in what the module ships, and names its file in the system
 * property `klyph.testLibrary`.
 */
internal object SdlTestJni {
    init {
        System.load(checkNotNull(System.getProperty("klyph.testLibrary")) { "klyph.testLibrary names no library." })
    }

    // One parameter for each field of an EventRecord, which C copies into the event.
    @Suppress("LongParameterList")
    external fun pushEvent(
        type: Int,
        timestamp: Long,
        windowId: Int,
        which: Int,
        a: Int,
        b: Int,
        flag: Boolean,
        touchId: Long,
        fingerId: Long,
        x: Float,
        y: Float,
        dx: Float,
        dy: Float,
    )

    /** Pushes the event of a [signal], numbered as the C function lists them. */
    external fun pushLifecycleEvent(signal: Int)

    /** Does what [pushLifecycleEvent] does on a new thread of SDL's, which the virtual machine does not know, and waits for it to end. */
    external fun pushLifecycleEventOnSdlThread(signal: Int)

    external fun flushEvents()

    external fun startLowMemorySender(): Long

    external fun finishLowMemorySender(thread: Long): Boolean

    external fun getHint(name: ByteArray): ByteArray?

    external fun setVideoDriver(name: ByteArray?)

    external fun getWindowId(window: Long): Int

    external fun setWindowSize(window: Long, width: Int, height: Int)

    /** Returns the address of [count] floats of 0 in native memory, for [freeFloats]. */
    external fun allocateFloats(count: Int): Long

    /** Fills [destination] from the floats at [address]. */
    external fun readFloats(address: Long, destination: FloatArray)

    external fun freeFloats(address: Long)
}
