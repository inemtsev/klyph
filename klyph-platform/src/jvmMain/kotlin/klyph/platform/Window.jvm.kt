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

/** What the safe area is read into. A window is used on the main thread only, so one array serves every window. */
private object WindowScratch {
    val safeArea = IntArray(4)
}

internal actual fun platformWindowSafeArea(window: Long, index: Int): Int {
    val area = WindowScratch.safeArea
    if (!Jni.getWindowSafeArea(window, area)) sdlFailure("SDL_GetWindowSafeArea")
    return area[index]
}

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
