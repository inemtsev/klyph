// The actual function of Fingers.kt's expect, and the TouchScreens it returns.
package klyph.platform

internal actual fun platformTouchScreens(): TouchScreens = JniTouchScreens()

/** Asks SDL, as the native build's `SdlTouchScreens` does, and reads a size into an array it owns, so no query allocates. */
private class JniTouchScreens : TouchScreens {
    /** The width and height of the last window read. */
    private val size = IntArray(2)

    override val width: Float get() = size[0].toFloat()

    override val height: Float get() = size[1].toFloat()

    override fun isScreen(touchId: ULong): Boolean = Jni.isTouchScreen(touchId.toLong())

    override fun readSizeOf(windowId: UInt): Boolean = Jni.getWindowSizeById(windowId.toInt(), size)

    override fun toString(): String = "JniTouchScreens"
}
