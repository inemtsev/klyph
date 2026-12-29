// The actual declarations of EventSource.kt's expects: the source that reads SDL, and the event watch SDL calls.
@file:Suppress("TooManyFunctions")

package klyph.platform

import klyph.platform.sdl.SDL_EVENT_FINGER_CANCELED
import klyph.platform.sdl.SDL_EVENT_FINGER_DOWN
import klyph.platform.sdl.SDL_EVENT_FINGER_MOTION
import klyph.platform.sdl.SDL_EVENT_FINGER_UP
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_ADDED
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_AXIS_MOTION
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_BUTTON_DOWN
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_BUTTON_UP
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_REMOVED
import klyph.platform.sdl.SDL_EVENT_KEY_DOWN
import klyph.platform.sdl.SDL_EVENT_KEY_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_DOWN
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_MOTION
import klyph.platform.sdl.SDL_EVENT_MOUSE_WHEEL
import klyph.platform.sdl.SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED
import klyph.platform.sdl.SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED
import klyph.platform.sdl.SDL_EVENT_WINDOW_SAFE_AREA_CHANGED
import kotlin.experimental.ExperimentalNativeApi
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.free
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import sdl3.SDL_AddEventWatch
import sdl3.SDL_CloseGamepad
import sdl3.SDL_EVENT_DID_ENTER_BACKGROUND
import sdl3.SDL_EVENT_DID_ENTER_FOREGROUND
import sdl3.SDL_EVENT_LOW_MEMORY
import sdl3.SDL_EVENT_TERMINATING
import sdl3.SDL_EVENT_USER
import sdl3.SDL_EVENT_WILL_ENTER_BACKGROUND
import sdl3.SDL_EVENT_WILL_ENTER_FOREGROUND
import sdl3.SDL_Event
import sdl3.SDL_EventAction
import sdl3.SDL_GetBooleanProperty
import sdl3.SDL_GetGamepadName
import sdl3.SDL_GetGamepadProperties
import sdl3.SDL_GetWindowFromID
import sdl3.SDL_GetWindowPixelDensity
import sdl3.SDL_GetWindowSafeArea
import sdl3.SDL_HINT_MOUSE_TOUCH_EVENTS
import sdl3.SDL_HINT_PEN_TOUCH_EVENTS
import sdl3.SDL_HINT_TOUCH_MOUSE_EVENTS
import sdl3.SDL_MouseWheelDirection
import sdl3.SDL_OpenGamepad
import sdl3.SDL_PROP_GAMEPAD_CAP_RUMBLE_BOOLEAN
import sdl3.SDL_PeepEvents
import sdl3.SDL_PollEvent
import sdl3.SDL_Rect
import sdl3.SDL_RemoveEventWatch
import sdl3.SDL_RumbleGamepad
import sdl3.SDL_SetHint
import sdl3.SDL_WaitEventTimeout
import sdl3.klyph_event_type

@OptIn(ExperimentalNativeApi::class)
internal actual val platformSendsLifecycleSignals: Boolean = Platform.osFamily == OsFamily.IOS

internal actual fun platformEventSource(): EventSource = SdlEventSource()

/**
 * Reads SDL. Owns one native event and one native rectangle, so a poll copies an event into the
 * pump's record and a window's safe area is read without allocating; [close] frees both.
 */
internal class SdlEventSource : EventSource {
    private val event = nativeHeap.alloc<SDL_Event>()
    private val safeArea = nativeHeap.alloc<SDL_Rect>()

    /** The relay as the watch's `userdata`, or `null` without a watch. */
    private var watchRef: StableRef<LifecycleRelay>? = null
    private var isClosed = false

    override fun poll(record: EventRecord): Boolean {
        val polled = SDL_PollEvent(event.ptr)
        if (polled) fill(record)
        return polled
    }

    override fun wait(record: EventRecord, milliseconds: Int): Boolean {
        val received = SDL_WaitEventTimeout(event.ptr, milliseconds)
        if (received) fill(record)
        return received
    }

    /** Copies [event] into [record], reading only the union member of its type. */
    private fun fill(record: EventRecord) {
        record.type = klyph_event_type(event.ptr).toInt()
        record.timestamp = event.common.timestamp.toLong()
        when (record.type) {
            SDL_EVENT_KEY_DOWN, SDL_EVENT_KEY_UP -> {
                val key = event.key
                record.a = key.key.toInt()
                record.b = key.scancode.toInt()
                record.flag = key.repeat
            }
            SDL_EVENT_MOUSE_MOTION -> fillMotion(record)
            SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP -> fillButton(record)
            SDL_EVENT_MOUSE_WHEEL -> fillWheel(record)
            SDL_EVENT_FINGER_DOWN, SDL_EVENT_FINGER_MOTION, SDL_EVENT_FINGER_UP, SDL_EVENT_FINGER_CANCELED ->
                fillFinger(record)
            else -> fillDeviceOrWindow(record)
        }
    }

    private fun fillMotion(record: EventRecord) {
        val motion = event.motion
        record.which = motion.which.toInt()
        record.x = motion.x
        record.y = motion.y
        record.dx = motion.xrel
        record.dy = motion.yrel
    }

    private fun fillButton(record: EventRecord) {
        val button = event.button
        record.which = button.which.toInt()
        record.a = button.button.toInt()
        record.b = button.clicks.toInt()
        record.x = button.x
        record.y = button.y
    }

    private fun fillWheel(record: EventRecord) {
        val wheel = event.wheel
        record.which = wheel.which.toInt()
        record.flag = wheel.direction == SDL_MouseWheelDirection.SDL_MOUSEWHEEL_FLIPPED
        record.x = wheel.x
        record.y = wheel.y
    }

    private fun fillFinger(record: EventRecord) {
        val finger = event.tfinger
        record.touchId = finger.touchID.toLong()
        record.fingerId = finger.fingerID.toLong()
        record.windowId = finger.windowID.toInt()
        record.x = finger.x
        record.y = finger.y
        record.dx = finger.dx
        record.dy = finger.dy
    }

    private fun fillDeviceOrWindow(record: EventRecord) {
        when (record.type) {
            SDL_EVENT_GAMEPAD_ADDED, SDL_EVENT_GAMEPAD_REMOVED -> record.which = event.gdevice.which.toInt()
            SDL_EVENT_GAMEPAD_BUTTON_DOWN, SDL_EVENT_GAMEPAD_BUTTON_UP -> {
                val button = event.gbutton
                record.which = button.which.toInt()
                record.a = button.button.toInt()
            }
            SDL_EVENT_GAMEPAD_AXIS_MOTION -> {
                val axis = event.gaxis
                record.which = axis.which.toInt()
                record.a = axis.axis.toInt()
                record.b = axis.value.toInt()
            }
            SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED -> {
                val window = event.window
                record.a = window.data1
                record.b = window.data2
            }
            SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED, SDL_EVENT_WINDOW_SAFE_AREA_CHANGED ->
                record.windowId = event.window.windowID.toInt()
        }
    }

    override fun turnOffTouchEmulation() {
        // klyph turns fingers into the mouse itself, so SDL must not do it as well, either way, and
        // a pen stays the mouse, with no fingers made from its strokes.
        SDL_SetHint(SDL_HINT_TOUCH_MOUSE_EVENTS, "0")
        SDL_SetHint(SDL_HINT_MOUSE_TOUCH_EVENTS, "0")
        SDL_SetHint(SDL_HINT_PEN_TOUCH_EVENTS, "0")
    }

    override fun openGamepad(id: UInt): Long = SDL_OpenGamepad(id).toLong()

    override fun gamepadName(gamepad: Long): String = SDL_GetGamepadName(gamepad.toCPointer())?.toKString().orEmpty()

    override fun gamepadRumbles(gamepad: Long): Boolean = SDL_GetBooleanProperty(
        SDL_GetGamepadProperties(gamepad.toCPointer()),
        SDL_PROP_GAMEPAD_CAP_RUMBLE_BOOLEAN,
        false,
    )

    override fun closeGamepad(gamepad: Long) {
        SDL_CloseGamepad(gamepad.toCPointer())
    }

    override fun rumbleGamepad(gamepad: Long, speed: UShort, milliseconds: UInt) {
        SDL_RumbleGamepad(gamepad.toCPointer(), speed, speed, milliseconds)
    }

    override fun pixelDensityOf(windowId: UInt): Float {
        val window = SDL_GetWindowFromID(windowId)
        return if (window == null) 0f else SDL_GetWindowPixelDensity(window)
    }

    override fun readSafeArea(windowId: UInt, destination: IntArray): Boolean {
        val window = SDL_GetWindowFromID(windowId)
        val isRead = window != null && SDL_GetWindowSafeArea(window, safeArea.ptr)
        if (isRead) {
            destination[0] = safeArea.x
            destination[1] = safeArea.y
            destination[2] = safeArea.w
            destination[3] = safeArea.h
        }
        return isRead
    }

    override fun addLifecycleWatch(relay: LifecycleRelay): Boolean {
        val ref = StableRef.create(relay)
        val isAdded = SDL_AddEventWatch(lifecycleWatch, ref.asCPointer())
        if (isAdded) watchRef = ref else ref.dispose()
        return isAdded
    }

    override fun removeLifecycleWatch() {
        val ref = watchRef ?: return
        SDL_RemoveEventWatch(lifecycleWatch, ref.asCPointer())
        ref.dispose()
        watchRef = null
    }

    /** `SDL_PeepEvents` adds the event without calling the watches again. */
    override fun queueWakeUp() {
        memScoped {
            val wakeUp = alloc<SDL_Event>()
            wakeUp.type = SDL_EVENT_USER
            wakeUp.common.timestamp = 0u
            SDL_PeepEvents(wakeUp.ptr, 1, SDL_EventAction.SDL_ADDEVENT, SDL_EVENT_USER, SDL_EVENT_USER)
        }
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        nativeHeap.free(event)
        nativeHeap.free(safeArea)
    }

    override fun toString(): String = "SdlEventSource(watching=${watchRef != null})"
}

/**
 * The event watch SDL calls for every event it adds, on the thread that adds it, and for
 * the lifecycle events it never queues, on the main thread. It reads the type and returns
 * for every other event, so the common case allocates nothing and never touches the pump.
 * Its return value only matters to an event filter, which this is not.
 *
 * The type is read through a C function and compared as an `Int`: reading the field from
 * Kotlin makes an object, and comparing `UInt`s in a `when` boxes them in a debug build.
 * `LifecycleWatchTest` counts the objects.
 */
private val lifecycleWatch = staticCFunction { userdata: COpaquePointer?, event: CPointer<SDL_Event>? ->
    if (userdata != null && event != null) {
        val type = klyph_event_type(event).toInt()
        val signal = when (type) {
            SDL_EVENT_WILL_ENTER_BACKGROUND.toInt() -> LifecycleSignal.WILL_ENTER_BACKGROUND
            SDL_EVENT_DID_ENTER_BACKGROUND.toInt() -> LifecycleSignal.DID_ENTER_BACKGROUND
            SDL_EVENT_WILL_ENTER_FOREGROUND.toInt() -> LifecycleSignal.WILL_ENTER_FOREGROUND
            SDL_EVENT_DID_ENTER_FOREGROUND.toInt() -> LifecycleSignal.DID_ENTER_FOREGROUND
            SDL_EVENT_LOW_MEMORY.toInt() -> LifecycleSignal.LOW_MEMORY
            SDL_EVENT_TERMINATING.toInt() -> LifecycleSignal.TERMINATING
            else -> null
        }
        if (signal != null) userdata.asStableRef<LifecycleRelay>().get().deliver(signal)
    }
    true
}
