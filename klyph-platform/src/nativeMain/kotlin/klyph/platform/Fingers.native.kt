// The actual function of Fingers.kt's expect, and the TouchScreens it returns.
package klyph.platform

import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import sdl3.SDL_GetTouchDeviceType
import sdl3.SDL_GetWindowFromID
import sdl3.SDL_GetWindowSize
import sdl3.SDL_TOUCH_DEVICE_DIRECT

internal actual fun platformTouchScreens(): TouchScreens = SdlTouchScreens()

/**
 * Asks SDL: a device is a screen when SDL reports it as a direct touch device, and a window's size
 * in points is `SDL_GetWindowSize`, read into two native integers the instance owns so no query
 * allocates. [close] frees them.
 */
internal class SdlTouchScreens : TouchScreens, AutoCloseable {
    private val nativeWidth = nativeHeap.alloc<IntVar>()
    private val nativeHeight = nativeHeap.alloc<IntVar>()
    private var isClosed = false

    override var width: Float = 0f
        private set

    override var height: Float = 0f
        private set

    override fun isScreen(touchId: ULong): Boolean =
        SDL_GetTouchDeviceType(touchId) == SDL_TOUCH_DEVICE_DIRECT

    override fun readSizeOf(windowId: UInt): Boolean {
        val window = if (windowId == 0u) null else SDL_GetWindowFromID(windowId)
        val hasSize = window != null && SDL_GetWindowSize(window, nativeWidth.ptr, nativeHeight.ptr) &&
            nativeWidth.value > 0 && nativeHeight.value > 0
        if (hasSize) {
            width = nativeWidth.value.toFloat()
            height = nativeHeight.value.toFloat()
        }
        return hasSize
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        nativeHeap.free(nativeWidth)
        nativeHeap.free(nativeHeight)
    }

    override fun toString(): String = "SdlTouchScreens"
}
