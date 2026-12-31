// One actual for each of Window.kt's expects.
@file:Suppress("TooManyFunctions")

package klyph.platform

internal actual fun platformCreateWindow(title: String, width: Int, height: Int, flags: ULong): Long =
    Jni.createWindow(cString(title), width, height, flags.toLong())

internal actual fun platformIsIos(): Boolean = false

internal actual fun platformDestroyWindow(window: Long) {
    Jni.destroyWindow(window)
}

internal actual fun platformWindowWidth(window: Long): Int = Jni.getWindowWidth(window)

internal actual fun platformWindowHeight(window: Long): Int = Jni.getWindowHeight(window)

internal actual fun platformWindowPixelWidth(window: Long): Int = Jni.getWindowPixelWidth(window)

internal actual fun platformWindowPixelHeight(window: Long): Int = Jni.getWindowPixelHeight(window)

internal actual fun platformWindowPixelDensity(window: Long): Float = Jni.getWindowPixelDensity(window)

internal actual fun platformWindowFlags(window: Long): ULong = Jni.getWindowFlags(window).toULong()

internal actual fun platformClearFullscreenMode(window: Long): Boolean = Jni.clearWindowFullscreenMode(window)

internal actual fun platformSetFullscreen(window: Long, fullscreen: Boolean): Boolean = Jni.setWindowFullscreen(window, fullscreen)

internal actual fun platformAllocateRect(): Long = Jni.allocateRect()

internal actual fun platformFreeRect(rect: Long) {
    Jni.freeRect(rect)
}

internal actual fun platformReadSafeArea(window: Long, rect: Long): Boolean = Jni.getWindowSafeArea(window, rect)

internal actual fun platformRectValue(rect: Long, index: Int): Int = Jni.getRectValue(rect, index)

internal actual fun platformIsCursorVisible(): Boolean = Jni.isCursorVisible()

internal actual fun platformShowCursor() {
    Jni.showCursor()
}

internal actual fun platformHideCursor() {
    Jni.hideCursor()
}

internal actual fun platformCreateCursor(pixels: ByteArray, width: Int, height: Int, hotspotX: Int, hotspotY: Int): Long =
    when (val cursor = Jni.createCursor(pixels, width, height, hotspotX, hotspotY)) {
        0L -> sdlFailure("SDL_CreateSurfaceFrom")
        -1L -> sdlFailure("SDL_CreateColorCursor")
        else -> cursor
    }

internal actual fun platformSetCursor(cursor: Long): Boolean = Jni.setCursor(cursor)

internal actual fun platformShowDefaultCursor() {
    Jni.showDefaultCursor()
}

internal actual fun platformDestroyCursor(cursor: Long) {
    Jni.destroyCursor(cursor)
}
