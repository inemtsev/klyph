// One actual for each of Window.kt's expects.
@file:Suppress("TooManyFunctions")

package klyph.platform

internal actual fun platformCreateWindow(title: String, width: Int, height: Int, flags: ULong): Long = jniNotYet()

internal actual fun platformIsIos(): Boolean = jniNotYet()

internal actual fun platformDestroyWindow(window: Long): Unit = jniNotYet()

internal actual fun platformWindowWidth(window: Long): Int = jniNotYet()

internal actual fun platformWindowHeight(window: Long): Int = jniNotYet()

internal actual fun platformWindowPixelWidth(window: Long): Int = jniNotYet()

internal actual fun platformWindowPixelHeight(window: Long): Int = jniNotYet()

internal actual fun platformWindowPixelDensity(window: Long): Float = jniNotYet()

internal actual fun platformWindowFlags(window: Long): ULong = jniNotYet()

internal actual fun platformClearFullscreenMode(window: Long): Boolean = jniNotYet()

internal actual fun platformSetFullscreen(window: Long, fullscreen: Boolean): Boolean = jniNotYet()

internal actual fun platformAllocateRect(): Long = jniNotYet()

internal actual fun platformFreeRect(rect: Long): Unit = jniNotYet()

internal actual fun platformReadSafeArea(window: Long, rect: Long): Boolean = jniNotYet()

internal actual fun platformRectValue(rect: Long, index: Int): Int = jniNotYet()

internal actual fun platformIsCursorVisible(): Boolean = jniNotYet()

internal actual fun platformShowCursor(): Unit = jniNotYet()

internal actual fun platformHideCursor(): Unit = jniNotYet()

internal actual fun platformCreateCursor(pixels: ByteArray, width: Int, height: Int, hotspotX: Int, hotspotY: Int): Long = jniNotYet()

internal actual fun platformSetCursor(cursor: Long): Boolean = jniNotYet()

internal actual fun platformShowDefaultCursor(): Unit = jniNotYet()

internal actual fun platformDestroyCursor(cursor: Long): Unit = jniNotYet()
