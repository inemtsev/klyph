// The actual functions of Window.kt's expects and the pointer views of a Window's native handles.
@file:Suppress("TooManyFunctions")

package klyph.platform

import cnames.structs.SDL_GPUTexture
import cnames.structs.SDL_Window
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import sdl3.SDL_CreateColorCursor
import sdl3.SDL_CreateSurfaceFrom
import sdl3.SDL_CreateWindow
import sdl3.SDL_CursorVisible
import sdl3.SDL_DestroyCursor
import sdl3.SDL_DestroySurface
import sdl3.SDL_DestroyWindow
import sdl3.SDL_GetDefaultCursor
import sdl3.SDL_GetWindowFlags
import sdl3.SDL_GetWindowPixelDensity
import sdl3.SDL_GetWindowSafeArea
import sdl3.SDL_GetWindowSize
import sdl3.SDL_GetWindowSizeInPixels
import sdl3.SDL_HideCursor
import sdl3.SDL_PIXELFORMAT_RGBA32
import sdl3.SDL_Rect
import sdl3.SDL_SetCursor
import sdl3.SDL_SetWindowFullscreen
import sdl3.SDL_SetWindowFullscreenMode
import sdl3.SDL_ShowCursor
import kotlin.experimental.ExperimentalNativeApi

/** The native window. */
internal val Window.handle: CPointer<SDL_Window>
    get() = address.toCPointer()!!

/** The swapchain texture last acquired for this window, or `null` before the first. */
internal var Window.swapchainTexture: CPointer<SDL_GPUTexture>?
    get() = swapchainAddress.toCPointer()
    set(value) {
        swapchainAddress = value.toLong()
    }

internal actual fun platformCreateWindow(title: String, width: Int, height: Int, flags: ULong): Long =
    SDL_CreateWindow(title, width, height, flags).toLong()

@OptIn(ExperimentalNativeApi::class)
internal actual fun platformIsIos(): Boolean = Platform.osFamily == OsFamily.IOS

internal actual fun platformDestroyWindow(window: Long) {
    SDL_DestroyWindow(window.toCPointer())
}

internal actual fun platformWindowWidth(window: Long): Int = memScoped {
    val width = alloc<IntVar>()
    SDL_GetWindowSize(window.toCPointer(), width.ptr, null)
    width.value
}

internal actual fun platformWindowHeight(window: Long): Int = memScoped {
    val height = alloc<IntVar>()
    SDL_GetWindowSize(window.toCPointer(), null, height.ptr)
    height.value
}

internal actual fun platformWindowPixelWidth(window: Long): Int = memScoped {
    val width = alloc<IntVar>()
    SDL_GetWindowSizeInPixels(window.toCPointer(), width.ptr, null)
    width.value
}

internal actual fun platformWindowPixelHeight(window: Long): Int = memScoped {
    val height = alloc<IntVar>()
    SDL_GetWindowSizeInPixels(window.toCPointer(), null, height.ptr)
    height.value
}

internal actual fun platformWindowPixelDensity(window: Long): Float = SDL_GetWindowPixelDensity(window.toCPointer())

internal actual fun platformWindowFlags(window: Long): ULong = SDL_GetWindowFlags(window.toCPointer())

// No exclusive display mode: fullscreen is the borderless desktop kind.
internal actual fun platformClearFullscreenMode(window: Long): Boolean = SDL_SetWindowFullscreenMode(window.toCPointer(), null)

internal actual fun platformSetFullscreen(window: Long, fullscreen: Boolean): Boolean =
    SDL_SetWindowFullscreen(window.toCPointer(), fullscreen)

/**
 * A process-wide native rectangle every read of a window's safe area fills, so a read does not call `malloc`/`free`. SDL
 * takes window calls on the main thread only, so two reads never run at once.
 */
private object WindowScratch {
    val safeArea = nativeHeap.alloc<SDL_Rect>().zeroed()
}

internal actual fun platformWindowSafeArea(window: Long, index: Int): Int {
    val area = WindowScratch.safeArea
    if (!SDL_GetWindowSafeArea(window.toCPointer(), area.ptr)) sdlFailure("SDL_GetWindowSafeArea")
    return when (index) {
        SAFE_AREA_X -> area.x
        SAFE_AREA_Y -> area.y
        SAFE_AREA_WIDTH -> area.w
        else -> area.h
    }
}

internal actual fun platformIsCursorVisible(): Boolean = SDL_CursorVisible()

internal actual fun platformShowCursor() {
    SDL_ShowCursor()
}

internal actual fun platformHideCursor() {
    SDL_HideCursor()
}

internal actual fun platformCreateCursor(pixels: ByteArray, width: Int, height: Int, hotspotX: Int, hotspotY: Int): Long =
    pixels.usePinned { pinned ->
        // The surface borrows the pixels; the cursor copies them, so the surface can go right away.
        val surface = SDL_CreateSurfaceFrom(
            width,
            height,
            SDL_PIXELFORMAT_RGBA32,
            pinned.addressOf(0),
            width * 4,
        ) ?: sdlFailure("SDL_CreateSurfaceFrom")
        try {
            val cursor = SDL_CreateColorCursor(surface, hotspotX, hotspotY) ?: sdlFailure("SDL_CreateColorCursor")
            cursor.toLong()
        } finally {
            SDL_DestroySurface(surface)
        }
    }

internal actual fun platformSetCursor(cursor: Long): Boolean = SDL_SetCursor(cursor.toCPointer())

internal actual fun platformShowDefaultCursor() {
    SDL_GetDefaultCursor()?.let { SDL_SetCursor(it) }
}

internal actual fun platformDestroyCursor(cursor: Long) {
    SDL_DestroyCursor(cursor.toCPointer())
}
