package klyph.platform

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import sdl3.SDL_Delay
import sdl3.SDL_EVENT_DID_ENTER_BACKGROUND
import sdl3.SDL_EVENT_DID_ENTER_FOREGROUND
import sdl3.SDL_EVENT_FINGER_CANCELED
import sdl3.SDL_EVENT_FINGER_DOWN
import sdl3.SDL_EVENT_FINGER_MOTION
import sdl3.SDL_EVENT_FINGER_UP
import sdl3.SDL_EVENT_FIRST
import sdl3.SDL_EVENT_GAMEPAD_ADDED
import sdl3.SDL_EVENT_GAMEPAD_AXIS_MOTION
import sdl3.SDL_EVENT_GAMEPAD_BUTTON_DOWN
import sdl3.SDL_EVENT_GAMEPAD_BUTTON_UP
import sdl3.SDL_EVENT_GAMEPAD_REMOVED
import sdl3.SDL_EVENT_KEY_DOWN
import sdl3.SDL_EVENT_KEY_UP
import sdl3.SDL_EVENT_LAST
import sdl3.SDL_EVENT_LOW_MEMORY
import sdl3.SDL_EVENT_MOUSE_BUTTON_DOWN
import sdl3.SDL_EVENT_MOUSE_BUTTON_UP
import sdl3.SDL_EVENT_MOUSE_MOTION
import sdl3.SDL_EVENT_MOUSE_WHEEL
import sdl3.SDL_EVENT_TERMINATING
import sdl3.SDL_EVENT_WILL_ENTER_BACKGROUND
import sdl3.SDL_EVENT_WILL_ENTER_FOREGROUND
import sdl3.SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED
import sdl3.SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED
import sdl3.SDL_EVENT_WINDOW_SAFE_AREA_CHANGED
import sdl3.SDL_Event
import sdl3.SDL_FlushEvent
import sdl3.SDL_FlushEvents
import sdl3.SDL_GetHint
import sdl3.SDL_GetWindowID
import sdl3.SDL_HINT_VIDEO_DRIVER
import sdl3.SDL_MouseWheelDirection
import sdl3.SDL_PushEvent
import sdl3.SDL_ResetHint
import sdl3.SDL_RunOnMainThread
import sdl3.SDL_SetHint
import sdl3.SDL_SetWindowSize
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker

internal actual fun pushEvent(record: EventRecord) {
    memScoped {
        val event = alloc<SDL_Event>().zeroed()
        event.type = record.type.toUInt()
        event.common.timestamp = record.timestamp.toULong()
        event.fill(record)
        SDL_PushEvent(event.ptr)
    }
}

/** Writes [record] into the union member of the event's type. */
@Suppress("LongMethod")
private fun SDL_Event.fill(record: EventRecord) {
    when (type) {
        SDL_EVENT_KEY_DOWN, SDL_EVENT_KEY_UP -> {
            key.key = record.a.toUInt()
            key.scancode = record.b.toUInt()
            key.repeat = record.flag
        }
        SDL_EVENT_MOUSE_MOTION -> {
            motion.which = record.which.toUInt()
            motion.x = record.x
            motion.y = record.y
            motion.xrel = record.dx
            motion.yrel = record.dy
        }
        SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP -> {
            button.which = record.which.toUInt()
            button.button = record.a.toUByte()
            button.clicks = record.b.toUByte()
            button.x = record.x
            button.y = record.y
        }
        SDL_EVENT_MOUSE_WHEEL -> {
            wheel.which = record.which.toUInt()
            wheel.direction =
                if (record.flag) SDL_MouseWheelDirection.SDL_MOUSEWHEEL_FLIPPED else SDL_MouseWheelDirection.SDL_MOUSEWHEEL_NORMAL
            wheel.x = record.x
            wheel.y = record.y
        }
        SDL_EVENT_FINGER_DOWN, SDL_EVENT_FINGER_MOTION, SDL_EVENT_FINGER_UP, SDL_EVENT_FINGER_CANCELED -> {
            tfinger.touchID = record.touchId.toULong()
            tfinger.fingerID = record.fingerId.toULong()
            tfinger.windowID = record.windowId.toUInt()
            tfinger.x = record.x
            tfinger.y = record.y
            tfinger.dx = record.dx
            tfinger.dy = record.dy
        }
        SDL_EVENT_GAMEPAD_ADDED, SDL_EVENT_GAMEPAD_REMOVED -> gdevice.which = record.which.toUInt()
        SDL_EVENT_GAMEPAD_BUTTON_DOWN, SDL_EVENT_GAMEPAD_BUTTON_UP -> {
            gbutton.which = record.which.toUInt()
            gbutton.button = record.a.toUByte()
        }
        SDL_EVENT_GAMEPAD_AXIS_MOTION -> {
            gaxis.which = record.which.toUInt()
            gaxis.axis = record.a.toUByte()
            gaxis.value = record.b.toShort()
        }
        SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED -> {
            window.data1 = record.a
            window.data2 = record.b
        }
        SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED, SDL_EVENT_WINDOW_SAFE_AREA_CHANGED -> window.windowID = record.windowId.toUInt()
    }
}

internal actual fun pushLifecycleEvent(signal: LifecycleSignal) {
    val type = when (signal) {
        LifecycleSignal.WILL_ENTER_BACKGROUND -> SDL_EVENT_WILL_ENTER_BACKGROUND
        LifecycleSignal.DID_ENTER_BACKGROUND -> SDL_EVENT_DID_ENTER_BACKGROUND
        LifecycleSignal.WILL_ENTER_FOREGROUND -> SDL_EVENT_WILL_ENTER_FOREGROUND
        LifecycleSignal.DID_ENTER_FOREGROUND -> SDL_EVENT_DID_ENTER_FOREGROUND
        LifecycleSignal.LOW_MEMORY -> SDL_EVENT_LOW_MEMORY
        LifecycleSignal.TERMINATING -> SDL_EVENT_TERMINATING
    }
    memScoped {
        val event = alloc<SDL_Event>().zeroed()
        event.type = type
        SDL_PushEvent(event.ptr)
    }
}

internal actual fun flushEvents() {
    SDL_FlushEvents(SDL_EVENT_FIRST, SDL_EVENT_LAST)
}

@OptIn(ObsoleteWorkersApi::class)
internal actual fun sendUnqueuedLowMemoryDuringAWait(): () -> Boolean {
    val worker = Worker.start(name = "lifecycle sender")
    val sent = worker.execute(TransferMode.SAFE, {}) {
        SDL_Delay(100u)
        SDL_RunOnMainThread(pushUnqueuedLowMemory, null, false)
    }
    return {
        val isTaken = sent.result
        worker.requestTermination().result
        isTaken
    }
}

private val pushUnqueuedLowMemory = staticCFunction { _: COpaquePointer? ->
    pushLifecycleEvent(LifecycleSignal.LOW_MEMORY)
    SDL_FlushEvent(SDL_EVENT_LOW_MEMORY)
}

internal actual fun hintOrNull(name: String): String? = SDL_GetHint(name)?.toKString()

internal actual fun selectDummyVideoDriver() {
    SDL_SetHint(SDL_HINT_VIDEO_DRIVER, "dummy")
}

internal actual fun resetVideoDriver() {
    SDL_ResetHint(SDL_HINT_VIDEO_DRIVER)
}

internal actual fun windowIdOf(window: Window): UInt = SDL_GetWindowID(window.handle)

internal actual fun resize(window: Window, width: Int, height: Int) {
    SDL_SetWindowSize(window.handle, width, height)
}
