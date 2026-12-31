package klyph.platform

import cnames.structs.SDL_Gamepad
import kotlin.experimental.ExperimentalNativeApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.TimeSource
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
import kotlinx.cinterop.toKString
import sdl3.SDL_AddEventWatch
import sdl3.SDL_CloseGamepad
import sdl3.SDL_EVENT_DID_ENTER_BACKGROUND
import sdl3.SDL_EVENT_DID_ENTER_FOREGROUND
import sdl3.SDL_EVENT_FINGER_CANCELED
import sdl3.SDL_EVENT_FINGER_DOWN
import sdl3.SDL_EVENT_FINGER_MOTION
import sdl3.SDL_EVENT_FINGER_UP
import sdl3.SDL_EVENT_GAMEPAD_ADDED
import sdl3.SDL_EVENT_GAMEPAD_AXIS_MOTION
import sdl3.SDL_EVENT_GAMEPAD_BUTTON_DOWN
import sdl3.SDL_EVENT_GAMEPAD_BUTTON_UP
import sdl3.SDL_EVENT_GAMEPAD_REMOVED
import sdl3.SDL_EVENT_KEY_DOWN
import sdl3.SDL_EVENT_KEY_UP
import sdl3.SDL_EVENT_LOW_MEMORY
import sdl3.SDL_EVENT_MOUSE_BUTTON_DOWN
import sdl3.SDL_EVENT_MOUSE_BUTTON_UP
import sdl3.SDL_EVENT_MOUSE_MOTION
import sdl3.SDL_EVENT_MOUSE_WHEEL
import sdl3.SDL_EVENT_QUIT
import sdl3.SDL_EVENT_TERMINATING
import sdl3.SDL_EVENT_USER
import sdl3.SDL_EVENT_WILL_ENTER_BACKGROUND
import sdl3.SDL_EVENT_WILL_ENTER_FOREGROUND
import sdl3.SDL_EVENT_WINDOW_FOCUS_GAINED
import sdl3.SDL_EVENT_WINDOW_FOCUS_LOST
import sdl3.SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED
import sdl3.SDL_Event
import sdl3.SDL_EventAction
import sdl3.SDL_GetBooleanProperty
import sdl3.SDL_GetGamepadName
import sdl3.SDL_GetGamepadProperties
import sdl3.SDL_HINT_MOUSE_TOUCH_EVENTS
import sdl3.SDL_HINT_PEN_TOUCH_EVENTS
import sdl3.SDL_HINT_TOUCH_MOUSE_EVENTS
import sdl3.SDL_MouseWheelDirection
import sdl3.SDL_OpenGamepad
import sdl3.SDL_PROP_GAMEPAD_CAP_RUMBLE_BOOLEAN
import sdl3.SDL_PeepEvents
import sdl3.SDL_PollEvent
import sdl3.SDL_RemoveEventWatch
import sdl3.SDL_SetHint
import sdl3.SDL_WaitEventTimeout
import sdl3.klyph_event_type

/** Whether the system this program was built for sends [LifecycleSignal]s, which only iOS does here. */
@OptIn(ExperimentalNativeApi::class)
internal val platformSendsLifecycleSignals: Boolean = Platform.osFamily == OsFamily.IOS

/**
 * Drains SDL's event queue. Owns one native event record, so [pollNext] allocates nothing per
 * event and [pollOrNull] allocates nothing beyond the returned [PlatformEvent]. [close] it when
 * the pump is no longer needed, before [Sdl.quit].
 *
 * The pump opens every gamepad SDL announces, because SDL only delivers button and axis events for
 * open gamepads, and closes each one when it is disconnected or the pump is closed. Start
 * [Subsystem.GAMEPAD] to get gamepad events at all. A gamepad is opened as the poll that reads its
 * connection handles it, so one plugged in before the pump existed is open from the first poll on.
 * [rumbleGamepads] runs the rumble motors of the open ones.
 *
 * The pump reports fingers on a screen, such as a phone's, as [PlatformEventKind.FINGER_DOWN] and
 * the other finger kinds, at most one event per finger and change, with positions in window
 * points. It skips the touches of indirect devices, such as a Mac's trackpad, whose fingers are on
 * no screen. Creating a pump turns off SDL's own emulation both ways (the hints
 * `SDL_TOUCH_MOUSE_EVENTS` and `SDL_MOUSE_TOUCH_EVENTS`), for the whole process, so a finger is
 * never also reported as the mouse and the mouse never as a finger; klyph's input layer does its
 * own emulation. It also turns off the fingers SDL makes from a pen's strokes (the hint
 * `SDL_PEN_TOUCH_EVENTS`) and leaves the pen as the mouse. The pump skips the mouse events and the
 * touches SDL makes from each other all the same, and the touches SDL makes from a pen, which come
 * from strokes before the pump existed, while it keeps the pen's mouse events. A finger in a
 * window whose size cannot be read has no position in points: its press and moves are skipped,
 * and its lift is reported at NaN.
 *
 * With a lifecycle listener, the pump also watches for the [LifecycleSignal]s an iPhone or iPad
 * sends. SDL never queues them, so no poll returns them: the pump calls the listener with each one
 * as SDL reports it, on the main thread, from inside the poll call that is running. The listener
 * runs inside a UIKit notification while SDL holds the lock of its event watches, so an event
 * pushed from another thread meanwhile waits until the listener returns. If the listener throws,
 * the pump keeps the exception and throws it from that poll call once SDL has returned, so it
 * never passes through SDL's own code; a signal that arrives outside a poll throws from the next
 * one. The pump also queues an event of its own, which no poll returns, so a [waitOrNull] that is
 * running returns at once to throw it instead of waiting for an unrelated event. Create the pump
 * after [Sdl.init], so the watch is added to a running event queue. The watch
 * sees every event SDL adds, so it does nothing for the others and allocates nothing. On a desktop,
 * which sends no lifecycle signal, no watch is added and the listener is never called.
 *
 * Samples live in the sandbox because they need a display.
 */
@KlyphPlatformApi
public class EventPump internal constructor(
    lifecycleListener: ((LifecycleSignal) -> Unit)?,
    watchesLifecycle: Boolean,
    touchScreens: TouchScreens = SdlTouchScreens(),
) : AutoCloseable {
    /**
     * Creates a pump that hands the [LifecycleSignal]s of an iPhone or iPad to [lifecycleListener],
     * as the class describes, or watches for none when it is `null` or on a desktop.
     *
     * Throws [SdlException] when SDL cannot add the event watch the listener needs, which can only
     * happen on an iPhone or iPad with a [lifecycleListener].
     *
     * @throws SdlException if SDL cannot add the watch the [lifecycleListener] needs.
     */
    public constructor(lifecycleListener: ((LifecycleSignal) -> Unit)? = null) :
        this(lifecycleListener, watchesLifecycle = platformSendsLifecycleSignals)

    private val event = nativeHeap.alloc<SDL_Event>()
    private val gamepads = HashMap<UInt, CPointer<SDL_Gamepad>>()

    /**
     * The open gamepads SDL says have rumble motors, asked once as each opens, in a list of their
     * own so [rumbleGamepads] walks it by index without allocating. Empty after [close].
     */
    internal val rumblingGamepads = ArrayList<CPointer<SDL_Gamepad>>()

    /** Hands the signals to the listener and keeps what it throws, or `null` without a watch. */
    private val relay: LifecycleRelay? = if (watchesLifecycle) lifecycleListener?.let(::LifecycleRelay) else null

    /** [relay] as the watch's `userdata`, or `null` without a listener. */
    private val watchRef: StableRef<LifecycleRelay>? = relay?.let { StableRef.create(it) }

    /** Reads the finger events, and tells the mouse events SDL made from touches. */
    private val fingers = FingerReader(touchScreens)

    /** Reads the window events whose values SDL leaves out: density and safe area. */
    private val windows = WindowReader()

    init {
        if (watchRef != null && !SDL_AddEventWatch(lifecycleWatch, watchRef.asCPointer())) {
            watchRef.dispose()
            nativeHeap.free(event)
            fingers.close()
            windows.close()
            sdlFailure("SDL_AddEventWatch")
        }
        // klyph turns fingers into the mouse itself, so SDL must not do it as well, either way, and
        // a pen stays the mouse, with no fingers made from its strokes.
        SDL_SetHint(SDL_HINT_TOUCH_MOUSE_EVENTS, "0")
        SDL_SetHint(SDL_HINT_MOUSE_TOUCH_EVENTS, "0")
        SDL_SetHint(SDL_HINT_PEN_TOUCH_EVENTS, "0")
    }

    /** Kind of the event read by the last `true` [pollNext] call. */
    public var eventKind: PlatformEventKind = PlatformEventKind.QUIT
        private set

    /**
     * When the event read by the last `true` [pollNext] call happened, as SDL stamps it: the time
     * since SDL started, to the nanosecond.
     */
    public var timestamp: Duration = Duration.ZERO
        private set

    /** Key code for [PlatformEventKind.KEY_DOWN] and [PlatformEventKind.KEY_UP]. */
    public var keyCode: KeyCode = KeyCode(0u)
        private set

    /** Physical scancode for [PlatformEventKind.KEY_DOWN] and [PlatformEventKind.KEY_UP]. */
    public var scancode: Scancode = Scancode(0u)
        private set

    /** Whether a [PlatformEventKind.KEY_DOWN] event is a key repeat. */
    public var isRepeat: Boolean = false
        private set

    /** Pointer X coordinate in window points for mouse events. */
    public var mouseX: Float = 0f
        private set

    /** Pointer Y coordinate in window points for mouse events. */
    public var mouseY: Float = 0f
        private set

    /** Horizontal motion or wheel delta for mouse motion and wheel events. */
    public var mouseDx: Float = 0f
        private set

    /** Vertical motion or wheel delta for mouse motion and wheel events. */
    public var mouseDy: Float = 0f
        private set

    /** Button for [PlatformEventKind.MOUSE_BUTTON_DOWN] and [PlatformEventKind.MOUSE_BUTTON_UP]. */
    public var mouseButton: MouseButton = MouseButton.LEFT
        private set

    /** Click count for [PlatformEventKind.MOUSE_BUTTON_DOWN]. */
    public var mouseClicks: Int = 0
        private set

    /** Finger for the finger kinds, from [PlatformEventKind.FINGER_DOWN] to [PlatformEventKind.FINGER_CANCELLED]. */
    public val fingerId: FingerId get() = fingers.id

    /**
     * Finger X coordinate in window points for the finger kinds. It is NaN for a lift or a
     * cancelled touch in a window whose size cannot be read; a press or a move there is skipped.
     */
    public val fingerX: Float get() = fingers.x

    /** Finger Y coordinate in window points for the finger kinds, NaN when [fingerX] is. */
    public val fingerY: Float get() = fingers.y

    /** Horizontal finger movement in points since its previous event, for [PlatformEventKind.FINGER_MOVED]. */
    public val fingerDx: Float get() = fingers.dx

    /** Vertical finger movement in points since its previous event, for [PlatformEventKind.FINGER_MOVED]. */
    public val fingerDy: Float get() = fingers.dy

    /** Gamepad identifier for gamepad events. */
    public var gamepadId: GamepadId = GamepadId(0u)
        private set

    /** Gamepad name for [PlatformEventKind.GAMEPAD_CONNECTED]. */
    public var gamepadName: String = ""
        private set

    /** Button for [PlatformEventKind.GAMEPAD_BUTTON_DOWN] and [PlatformEventKind.GAMEPAD_BUTTON_UP]. */
    public var gamepadButton: GamepadButton = GamepadButton(0)
        private set

    /** Axis for [PlatformEventKind.GAMEPAD_AXIS_MOVED]. */
    public var gamepadAxis: GamepadAxis = GamepadAxis(0)
        private set

    /** Normalized axis value for [PlatformEventKind.GAMEPAD_AXIS_MOVED]. */
    public var gamepadAxisValue: Float = 0f
        private set

    /** New drawable width in pixels for [PlatformEventKind.WINDOW_RESIZED]. */
    public var pixelWidth: Int = 0
        private set

    /** New drawable height in pixels for [PlatformEventKind.WINDOW_RESIZED]. */
    public var pixelHeight: Int = 0
        private set

    /** New pixel density for [PlatformEventKind.WINDOW_DENSITY_CHANGED]. */
    public val pixelDensity: Float get() = windows.pixelDensity

    /** Left edge of the new safe area in window points for [PlatformEventKind.WINDOW_SAFE_AREA_CHANGED]; see [Window.safeAreaX]. */
    public val safeAreaX: Int get() = windows.safeAreaX

    /** Top edge of the new safe area in window points for [PlatformEventKind.WINDOW_SAFE_AREA_CHANGED]. */
    public val safeAreaY: Int get() = windows.safeAreaY

    /** Width of the new safe area in points for [PlatformEventKind.WINDOW_SAFE_AREA_CHANGED]. */
    public val safeAreaWidth: Int get() = windows.safeAreaWidth

    /** Height of the new safe area in points for [PlatformEventKind.WINDOW_SAFE_AREA_CHANGED]. */
    public val safeAreaHeight: Int get() = windows.safeAreaHeight

    /**
     * Advances to the next modeled event in the queue without allocating a [PlatformEvent],
     * populating the cursor properties and returning `true`, or returns `false` when the queue is
     * empty.
     *
     * Throws the exception the lifecycle listener threw during the call, or outside a poll since
     * the last one, as the class describes.
     *
     * @throws Throwable the exception the lifecycle listener threw during this call, or outside a
     *   poll since the last one.
     */
    public fun pollNext(): Boolean {
        while (pollSdl()) {
            val isFinger = fingers.readOrNull(event)?.let { eventKind = it } != null
            if (isFinger || populateInputEvent() || populateDeviceOrWindowEvent()) {
                timestamp = event.common.timestamp.toLong().nanoseconds
                return true
            }
        }
        return false
    }

    /**
     * Takes the next event off SDL's queue into the native record and returns `true`, or returns
     * `false` when the queue is empty, then throws what the lifecycle listener threw meanwhile.
     */
    private fun pollSdl(): Boolean {
        val polled = SDL_PollEvent(event.ptr)
        relay?.throwFailure()
        return polled
    }

    private fun populateInputEvent(): Boolean {
        if (fingers.isMouseMadeFromTouch(event)) return false
        var matched = true
        when (event.type) {
            SDL_EVENT_QUIT -> eventKind = PlatformEventKind.QUIT
            SDL_EVENT_KEY_DOWN -> {
                eventKind = PlatformEventKind.KEY_DOWN
                keyCode = KeyCode(event.key.key)
                isRepeat = event.key.repeat
                scancode = Scancode(event.key.scancode)
            }
            SDL_EVENT_KEY_UP -> {
                eventKind = PlatformEventKind.KEY_UP
                keyCode = KeyCode(event.key.key)
                scancode = Scancode(event.key.scancode)
            }
            SDL_EVENT_MOUSE_MOTION -> {
                eventKind = PlatformEventKind.MOUSE_MOVED
                mouseX = event.motion.x
                mouseY = event.motion.y
                mouseDx = event.motion.xrel
                mouseDy = event.motion.yrel
            }
            SDL_EVENT_MOUSE_BUTTON_DOWN -> {
                val button = mouseButtonOrNull(event.button.button.toInt())
                if (button == null) {
                    matched = false
                } else {
                    eventKind = PlatformEventKind.MOUSE_BUTTON_DOWN
                    mouseButton = button
                    mouseX = event.button.x
                    mouseY = event.button.y
                    mouseClicks = event.button.clicks.toInt()
                }
            }
            SDL_EVENT_MOUSE_BUTTON_UP -> {
                val button = mouseButtonOrNull(event.button.button.toInt())
                if (button == null) {
                    matched = false
                } else {
                    eventKind = PlatformEventKind.MOUSE_BUTTON_UP
                    mouseButton = button
                    mouseX = event.button.x
                    mouseY = event.button.y
                }
            }
            SDL_EVENT_MOUSE_WHEEL -> {
                val wheel = event.wheel
                eventKind = PlatformEventKind.MOUSE_WHEEL
                val flipped = wheel.direction == SDL_MouseWheelDirection.SDL_MOUSEWHEEL_FLIPPED
                mouseDx = if (flipped) 0f - wheel.x else wheel.x
                mouseDy = if (flipped) 0f - wheel.y else wheel.y
            }
            else -> matched = false
        }
        return matched
    }

    private fun populateDeviceOrWindowEvent(): Boolean = when (event.type) {
        SDL_EVENT_GAMEPAD_ADDED -> openGamepad(event.gdevice.which)
        SDL_EVENT_GAMEPAD_REMOVED -> closeGamepad(event.gdevice.which)
        SDL_EVENT_GAMEPAD_BUTTON_DOWN -> {
            eventKind = PlatformEventKind.GAMEPAD_BUTTON_DOWN
            gamepadId = GamepadId(event.gbutton.which)
            gamepadButton = GamepadButton(event.gbutton.button.toInt())
            true
        }
        SDL_EVENT_GAMEPAD_BUTTON_UP -> {
            eventKind = PlatformEventKind.GAMEPAD_BUTTON_UP
            gamepadId = GamepadId(event.gbutton.which)
            gamepadButton = GamepadButton(event.gbutton.button.toInt())
            true
        }
        SDL_EVENT_GAMEPAD_AXIS_MOTION -> {
            eventKind = PlatformEventKind.GAMEPAD_AXIS_MOVED
            gamepadId = GamepadId(event.gaxis.which)
            gamepadAxis = GamepadAxis(event.gaxis.axis.toInt())
            gamepadAxisValue = normalizedAxisValue(event.gaxis.value)
            true
        }
        SDL_EVENT_WINDOW_FOCUS_GAINED -> {
            eventKind = PlatformEventKind.WINDOW_FOCUS_GAINED
            true
        }
        SDL_EVENT_WINDOW_FOCUS_LOST -> {
            eventKind = PlatformEventKind.WINDOW_FOCUS_LOST
            true
        }
        SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED -> {
            eventKind = PlatformEventKind.WINDOW_RESIZED
            pixelWidth = event.window.data1
            pixelHeight = event.window.data2
            true
        }
        else -> windows.readOrNull(event)?.let { eventKind = it } != null
    }

    private fun openGamepad(id: UInt): Boolean {
        val gamepad = if (id in gamepads) null else SDL_OpenGamepad(id)
        if (gamepad == null) return false
        gamepads[id] = gamepad
        if (SDL_GetBooleanProperty(SDL_GetGamepadProperties(gamepad), SDL_PROP_GAMEPAD_CAP_RUMBLE_BOOLEAN, false)) {
            rumblingGamepads += gamepad
        }
        eventKind = PlatformEventKind.GAMEPAD_CONNECTED
        gamepadId = GamepadId(id)
        gamepadName = SDL_GetGamepadName(gamepad)?.toKString().orEmpty()
        return true
    }

    private fun closeGamepad(id: UInt): Boolean {
        val gamepad = gamepads.remove(id) ?: return false
        rumblingGamepads.remove(gamepad)
        SDL_CloseGamepad(gamepad)
        eventKind = PlatformEventKind.GAMEPAD_DISCONNECTED
        gamepadId = GamepadId(id)
        return true
    }

    /**
     * Returns the next event from the queue, or `null` when the queue is empty.
     *
     * Events that [PlatformEvent] does not model are discarded, so `null` means no event of
     * interest is waiting. Call it in a loop until it returns `null`, once per frame. It throws
     * the exception the lifecycle listener threw during the call, or outside a poll since the last
     * one, as the class describes.
     *
     * @throws Throwable the exception the lifecycle listener threw during this call, or outside a
     *   poll since the last one.
     */
    public fun pollOrNull(): PlatformEvent? {
        while (pollSdl()) {
            translateOrNull()?.let { return it }
        }
        return null
    }

    /**
     * Returns the next event from the queue, waiting up to [timeout] for one to arrive, or `null`
     * when none arrives in time. [Duration.INFINITE] waits until an event arrives.
     *
     * Use it instead of [pollOrNull] in a loop that has nothing to do between events. The wait can
     * run past [timeout] by the system's scheduling delay. [timeout] must not be negative. It
     * throws the exception the lifecycle listener threw outside a poll since the last one before it
     * waits, and one the listener throws during the wait as soon as it is thrown, as the class
     * describes.
     *
     * @throws IllegalArgumentException if [timeout] is negative.
     * @throws Throwable the exception the lifecycle listener threw during this call, or outside a
     *   poll since the last one.
     */
    public fun waitOrNull(timeout: Duration): PlatformEvent? {
        require(!timeout.isNegative()) { "Timeout $timeout is negative." }
        pollOrNull()?.let { return it }
        val deadline = TimeSource.Monotonic.markNow() + timeout
        while (true) {
            val remaining = -deadline.elapsedNow()
            if (remaining <= Duration.ZERO) return null
            // SDL waits forever on -1; a finite wait of less than a millisecond still waits one.
            val milliseconds = if (timeout.isInfinite()) -1 else remaining.inWholeMilliseconds.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
            val received = SDL_WaitEventTimeout(event.ptr, milliseconds)
            relay?.throwFailure()
            if (!received) return null
            translateOrNull()?.let { return it }
        }
    }

    /** Returns the [PlatformEvent] for the native event record, or `null` when it is not modeled. */
    private fun translateOrNull(): PlatformEvent? = if (fingers.isMouseMadeFromTouch(event)) null else when (event.type) {
        SDL_EVENT_QUIT -> PlatformEvent.Quit
        SDL_EVENT_KEY_DOWN ->
            PlatformEvent.KeyDown(KeyCode(event.key.key), isRepeat = event.key.repeat, scancode = Scancode(event.key.scancode))
        SDL_EVENT_KEY_UP -> PlatformEvent.KeyUp(KeyCode(event.key.key), scancode = Scancode(event.key.scancode))
        SDL_EVENT_MOUSE_MOTION -> PlatformEvent.MouseMoved(
            x = event.motion.x,
            y = event.motion.y,
            dx = event.motion.xrel,
            dy = event.motion.yrel,
        )
        SDL_EVENT_MOUSE_BUTTON_DOWN -> mouseButtonOrNull(event.button.button.toInt())?.let {
            PlatformEvent.MouseButtonDown(it, x = event.button.x, y = event.button.y, clicks = event.button.clicks.toInt())
        }
        SDL_EVENT_MOUSE_BUTTON_UP -> mouseButtonOrNull(event.button.button.toInt())?.let {
            PlatformEvent.MouseButtonUp(it, x = event.button.x, y = event.button.y)
        }
        SDL_EVENT_FINGER_DOWN, SDL_EVENT_FINGER_MOTION, SDL_EVENT_FINGER_UP, SDL_EVENT_FINGER_CANCELED ->
            fingers.readOrNull(event)?.let { fingers.eventOf(it) }
        SDL_EVENT_MOUSE_WHEEL -> {
            val wheel = event.wheel
            if (wheel.direction == SDL_MouseWheelDirection.SDL_MOUSEWHEEL_FLIPPED) {
                // Subtracting from zero flips the sign without turning 0 into -0.
                PlatformEvent.MouseWheelScrolled(dx = 0f - wheel.x, dy = 0f - wheel.y)
            } else {
                PlatformEvent.MouseWheelScrolled(dx = wheel.x, dy = wheel.y)
            }
        }
        SDL_EVENT_GAMEPAD_ADDED ->
            if (openGamepad(event.gdevice.which)) PlatformEvent.GamepadConnected(gamepadId, gamepadName) else null
        SDL_EVENT_GAMEPAD_REMOVED ->
            if (closeGamepad(event.gdevice.which)) PlatformEvent.GamepadDisconnected(gamepadId) else null
        SDL_EVENT_GAMEPAD_BUTTON_DOWN ->
            PlatformEvent.GamepadButtonDown(GamepadId(event.gbutton.which), GamepadButton(event.gbutton.button.toInt()))
        SDL_EVENT_GAMEPAD_BUTTON_UP ->
            PlatformEvent.GamepadButtonUp(GamepadId(event.gbutton.which), GamepadButton(event.gbutton.button.toInt()))
        SDL_EVENT_GAMEPAD_AXIS_MOTION -> PlatformEvent.GamepadAxisMoved(
            GamepadId(event.gaxis.which),
            GamepadAxis(event.gaxis.axis.toInt()),
            normalizedAxisValue(event.gaxis.value),
        )
        SDL_EVENT_WINDOW_FOCUS_GAINED -> PlatformEvent.WindowFocusGained
        SDL_EVENT_WINDOW_FOCUS_LOST -> PlatformEvent.WindowFocusLost
        SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED ->
            PlatformEvent.WindowResized(pixelWidth = event.window.data1, pixelHeight = event.window.data2)
        // A density or safe area change carries no value: WindowReader reads it from the window.
        else -> windows.readOrNull(event)?.let { windows.eventOf(it) }
    }

    private var isClosed = false

    /** Removes the lifecycle watch, closes every open gamepad and frees the event record. Calling it again does nothing. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        fingers.close()
        windows.close()
        if (watchRef != null) {
            SDL_RemoveEventWatch(lifecycleWatch, watchRef.asCPointer())
            watchRef.dispose()
        }
        for (gamepad in gamepads.values) SDL_CloseGamepad(gamepad)
        gamepads.clear()
        rumblingGamepads.clear()
        nativeHeap.free(event)
    }

    override fun toString(): String = "EventPump(gamepads=${gamepads.size})"

    /** Hands lifecycle signals to [listener] from the watch and keeps what it throws for the poll to throw. */
    private class LifecycleRelay(private val listener: (LifecycleSignal) -> Unit) {
        /** The first exception the listener threw since the last [throwFailure]. */
        private var failure: Throwable? = null

        /** Hands [signal] to the listener, keeping what it throws and waking a wait that is running. */
        fun deliver(signal: LifecycleSignal) {
            try {
                listener(signal)
            } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
                // A Kotlin exception must not unwind through SDL's C frames; the poll throws it instead.
                if (failure == null) {
                    failure = e
                    queueWakeUp()
                }
            }
        }

        /**
         * Adds an event no poll models to SDL's queue, so a wait running in SDL returns and throws
         * the failure instead of sleeping until an unrelated event. SDL never queues the lifecycle
         * event itself. `SDL_PeepEvents` adds it without calling the watches again.
         */
        private fun queueWakeUp() {
            memScoped {
                val wakeUp = alloc<SDL_Event>()
                wakeUp.type = SDL_EVENT_USER
                wakeUp.common.timestamp = 0u
                SDL_PeepEvents(wakeUp.ptr, 1, SDL_EventAction.SDL_ADDEVENT, SDL_EVENT_USER, SDL_EVENT_USER)
            }
        }

        /** Throws, once, the exception the listener threw since the last call. */
        fun throwFailure() {
            val thrown = failure ?: return
            failure = null
            throw thrown
        }

        override fun toString(): String = "LifecycleRelay(failed=${failure != null})"
    }

    private companion object {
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
        val lifecycleWatch = staticCFunction { userdata: COpaquePointer?, event: CPointer<SDL_Event>? ->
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
    }
}
