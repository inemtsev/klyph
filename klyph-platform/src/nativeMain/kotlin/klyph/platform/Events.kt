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
import sdl3.SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED
import sdl3.SDL_EVENT_WINDOW_FOCUS_GAINED
import sdl3.SDL_EVENT_WINDOW_FOCUS_LOST
import sdl3.SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED
import sdl3.SDL_Event
import sdl3.SDL_EventAction
import sdl3.SDL_GetGamepadName
import sdl3.SDL_GetWindowFromID
import sdl3.SDL_GetWindowPixelDensity
import sdl3.SDL_HINT_MOUSE_TOUCH_EVENTS
import sdl3.SDL_HINT_TOUCH_MOUSE_EVENTS
import sdl3.SDL_MouseWheelDirection
import sdl3.SDL_OpenGamepad
import sdl3.SDL_PeepEvents
import sdl3.SDL_PollEvent
import sdl3.SDL_RemoveEventWatch
import sdl3.SDL_SetHint
import sdl3.SDL_WaitEventTimeout
import sdl3.klyph_event_type

/**
 * An event taken from the platform's event queue by [EventPump.pollOrNull].
 *
 * The set of events is closed, so a `when` over them is exhaustive. The pump skips platform
 * events that have no subclass here.
 *
 * Mouse and finger positions are in window points with (0, 0) at the top-left corner of the client
 * area, the unit of [Window.width]; multiply by [Window.pixelDensity] for pixels. Only fingers on a
 * screen are reported: the touches of a trackpad are skipped, as are the mouse events SDL could
 * make from fingers and the fingers it could make from the mouse or a pen, as [EventPump]
 * describes.
 *
 * Samples live in the sandbox because they need a display.
 */
@KlyphPlatformApi
public sealed class PlatformEvent {
    /** Asks the application to quit, for example because the user closed the last window. */
    public object Quit : PlatformEvent() {
        override fun toString(): String = "Quit"
    }

    /**
     * Reports that a key was pressed: [key] is its label under the current layout and [scancode]
     * its physical position. [isRepeat] is `true` when the key is being held down and the event
     * comes from key repeat rather than a new press.
     */
    public class KeyDown(
        /** The key's label under the current layout. */
        public val key: KeyCode,
        /** Whether the event comes from key repeat rather than a new press. */
        public val isRepeat: Boolean,
        /** The key's physical position. */
        public val scancode: Scancode,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean =
            other is KeyDown && key == other.key && isRepeat == other.isRepeat && scancode == other.scancode

        override fun hashCode(): Int = 31 * (31 * key.hashCode() + isRepeat.hashCode()) + scancode.hashCode()

        override fun toString(): String = "KeyDown(key=$key, isRepeat=$isRepeat, scancode=$scancode)"
    }

    /**
     * Reports that a key was released: [key] is its label under the current layout and [scancode]
     * its physical position.
     */
    public class KeyUp(public val key: KeyCode, public val scancode: Scancode) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is KeyUp && key == other.key && scancode == other.scancode

        override fun hashCode(): Int = 31 * key.hashCode() + scancode.hashCode()

        override fun toString(): String = "KeyUp(key=$key, scancode=$scancode)"
    }

    /**
     * Reports that the mouse moved to ([x], [y]) in window points, by [dx] and [dy] points since
     * the previous [MouseMoved].
     *
     * Positive [dx] is to the right and positive [dy] is down, like the window's coordinates.
     */
    public class MouseMoved(
        /** Horizontal position in window points. */
        public val x: Float,
        /** Vertical position in window points. */
        public val y: Float,
        /** Horizontal movement in points since the previous event. */
        public val dx: Float,
        /** Vertical movement in points since the previous event. */
        public val dy: Float,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean =
            other is MouseMoved && x.equals(other.x) && y.equals(other.y) && dx.equals(other.dx) && dy.equals(other.dy)

        override fun hashCode(): Int = 31 * (31 * (31 * x.hashCode() + y.hashCode()) + dx.hashCode()) + dy.hashCode()

        override fun toString(): String = "MouseMoved(x=$x, y=$y, dx=$dx, dy=$dy)"
    }

    /**
     * Reports that [button] was pressed with the mouse at ([x], [y]) in window points.
     *
     * [clicks] counts presses in quick succession: 1 for a single click, 2 for a double click, and
     * so on. Buttons past [MouseButton.X2] are not reported.
     */
    public class MouseButtonDown(
        /** The button that was pressed. */
        public val button: MouseButton,
        /** Horizontal position in window points. */
        public val x: Float,
        /** Vertical position in window points. */
        public val y: Float,
        /** Number of presses in quick succession. */
        public val clicks: Int,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean =
            other is MouseButtonDown && button == other.button && x.equals(other.x) && y.equals(other.y) &&
                clicks == other.clicks

        override fun hashCode(): Int = 31 * (31 * (31 * button.hashCode() + x.hashCode()) + y.hashCode()) + clicks

        override fun toString(): String = "MouseButtonDown(button=$button, x=$x, y=$y, clicks=$clicks)"
    }

    /**
     * Reports that [button] was released with the mouse at ([x], [y]) in window points. Buttons
     * past [MouseButton.X2] are not reported.
     */
    public class MouseButtonUp(public val button: MouseButton, public val x: Float, public val y: Float) : PlatformEvent() {
        override fun equals(other: Any?): Boolean =
            other is MouseButtonUp && button == other.button && x.equals(other.x) && y.equals(other.y)

        override fun hashCode(): Int = 31 * (31 * button.hashCode() + x.hashCode()) + y.hashCode()

        override fun toString(): String = "MouseButtonUp(button=$button, x=$x, y=$y)"
    }

    /**
     * Reports that the mouse wheel or a touchpad scrolled by [dx] and [dy].
     *
     * Positive [dx] scrolls right and positive [dy] scrolls up, the wheel rolled away from the
     * user. SDL reports the opposite signs when the system uses "natural" scrolling; the pump flips
     * them back, so the sign means the same on every system. One notch of a wheel is usually 1;
     * touchpads report fractions.
     */
    public class MouseWheelScrolled(public val dx: Float, public val dy: Float) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is MouseWheelScrolled && dx.equals(other.dx) && dy.equals(other.dy)

        override fun hashCode(): Int = 31 * dx.hashCode() + dy.hashCode()

        override fun toString(): String = "MouseWheelScrolled(dx=$dx, dy=$dy)"
    }

    /**
     * Reports that a gamepad named [name] was connected and is now known as [id].
     *
     * Gamepads that are already plugged in when [Subsystem.GAMEPAD] starts are reported this way
     * too, by the first polls after [Sdl.init], so no separate enumeration is needed. Some systems
     * (macOS, Windows with Windows.Gaming.Input) announce them a little later, after event
     * processing has begun. [name] is empty when SDL knows no name for the device.
     */
    public class GamepadConnected(public val id: GamepadId, public val name: String) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is GamepadConnected && id == other.id && name == other.name

        override fun hashCode(): Int = 31 * id.hashCode() + name.hashCode()

        override fun toString(): String = "GamepadConnected(id=$id, name=$name)"
    }

    /** Reports that the gamepad [id] was disconnected. The id is not used again. */
    public class GamepadDisconnected(public val id: GamepadId) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is GamepadDisconnected && id == other.id

        override fun hashCode(): Int = id.hashCode()

        override fun toString(): String = "GamepadDisconnected(id=$id)"
    }

    /** Reports that [button] was pressed on the gamepad [id]. */
    public class GamepadButtonDown(public val id: GamepadId, public val button: GamepadButton) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is GamepadButtonDown && id == other.id && button == other.button

        override fun hashCode(): Int = 31 * id.hashCode() + button.hashCode()

        override fun toString(): String = "GamepadButtonDown(id=$id, button=$button)"
    }

    /** Reports that [button] was released on the gamepad [id]. */
    public class GamepadButtonUp(public val id: GamepadId, public val button: GamepadButton) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is GamepadButtonUp && id == other.id && button == other.button

        override fun hashCode(): Int = 31 * id.hashCode() + button.hashCode()

        override fun toString(): String = "GamepadButtonUp(id=$id, button=$button)"
    }

    /**
     * Reports that [axis] on the gamepad [id] moved to [value].
     *
     * Stick values run from -1 to 1, negative being left or up; trigger values run from 0
     * (released) to 1 (fully pressed). Sticks rarely rest at exactly 0, so apply a dead zone.
     */
    public class GamepadAxisMoved(
        /** The gamepad that reported the movement. */
        public val id: GamepadId,
        /** The axis that moved. */
        public val axis: GamepadAxis,
        /** The new axis value. */
        public val value: Float,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean =
            other is GamepadAxisMoved && id == other.id && axis == other.axis && value.equals(other.value)

        override fun hashCode(): Int = 31 * (31 * id.hashCode() + axis.hashCode()) + value.hashCode()

        override fun toString(): String = "GamepadAxisMoved(id=$id, axis=$axis, value=$value)"
    }

    /**
     * Reports that a window's drawable size changed to [pixelWidth] by [pixelHeight] pixels.
     *
     * The size is in pixels, not window coordinates, so it also changes when the window moves to a
     * display with a different pixel density.
     */
    public class WindowResized(public val pixelWidth: Int, public val pixelHeight: Int) : PlatformEvent() {
        override fun equals(other: Any?): Boolean =
            other is WindowResized && pixelWidth == other.pixelWidth && pixelHeight == other.pixelHeight

        override fun hashCode(): Int = 31 * pixelWidth + pixelHeight

        override fun toString(): String = "WindowResized(pixelWidth=$pixelWidth, pixelHeight=$pixelHeight)"
    }

    /**
     * Reports that a window's display scale changed, typically because it moved to a display with
     * a different pixel density. [pixelDensity] is the window's [Window.pixelDensity] now.
     *
     * The display scale also covers the system's content scale, so the density can equal the one
     * reported before; compare it with the last known value before acting on it.
     */
    public class WindowDensityChanged(public val pixelDensity: Float) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is WindowDensityChanged && pixelDensity == other.pixelDensity

        override fun hashCode(): Int = pixelDensity.hashCode()

        override fun toString(): String = "WindowDensityChanged(pixelDensity=$pixelDensity)"
    }

    /** Reports that the finger [id] touched the screen at ([x], [y]) in window points. */
    public class FingerDown(
        /** The finger, identified until it lifts or the touch is cancelled. */
        public val id: FingerId,
        /** Horizontal position in window points. */
        public val x: Float,
        /** Vertical position in window points. */
        public val y: Float,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is FingerDown && id == other.id && x.equals(other.x) && y.equals(other.y)

        override fun hashCode(): Int = 31 * (31 * id.hashCode() + x.hashCode()) + y.hashCode()

        override fun toString(): String = "FingerDown(id=$id, x=$x, y=$y)"
    }

    /**
     * Reports that the finger [id] moved on the screen to ([x], [y]) in window points, by [dx] and
     * [dy] points since its previous event. Positive [dx] is to the right and positive [dy] is down.
     */
    public class FingerMoved(
        /** The finger that moved. */
        public val id: FingerId,
        /** Horizontal position in window points. */
        public val x: Float,
        /** Vertical position in window points. */
        public val y: Float,
        /** Horizontal movement in points since the previous event. */
        public val dx: Float,
        /** Vertical movement in points since the previous event. */
        public val dy: Float,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean =
            other is FingerMoved && id == other.id && x.equals(other.x) && y.equals(other.y) && dx.equals(other.dx) && dy.equals(other.dy)

        override fun hashCode(): Int =
            31 * (31 * (31 * (31 * id.hashCode() + x.hashCode()) + y.hashCode()) + dx.hashCode()) + dy.hashCode()

        override fun toString(): String = "FingerMoved(id=$id, x=$x, y=$y, dx=$dx, dy=$dy)"
    }

    /** Reports that the finger [id] lifted off the screen at ([x], [y]) in window points. */
    public class FingerUp(
        /** The finger that lifted. Its id may be given to a later touch. */
        public val id: FingerId,
        /** Horizontal position in window points, or NaN when the size of the window the finger touched cannot be read. */
        public val x: Float,
        /** Vertical position in window points, or NaN when [x] is. */
        public val y: Float,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is FingerUp && id == other.id && x.equals(other.x) && y.equals(other.y)

        override fun hashCode(): Int = 31 * (31 * id.hashCode() + x.hashCode()) + y.hashCode()

        override fun toString(): String = "FingerUp(id=$id, x=$x, y=$y)"
    }

    /**
     * Reports that the system took the touch of the finger [id] away, at ([x], [y]) in window
     * points, as an iPhone does when Control Center opens or a call comes in. The finger did not
     * lift on purpose; treat it as lifted, without acting on the lift.
     */
    public class FingerCancelled(
        /** The finger whose touch was cancelled. Its id may be given to a later touch. */
        public val id: FingerId,
        /** Horizontal position in window points, or NaN when the size of the window the finger touched cannot be read. */
        public val x: Float,
        /** Vertical position in window points, or NaN when [x] is. */
        public val y: Float,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean = other is FingerCancelled && id == other.id && x.equals(other.x) && y.equals(other.y)

        override fun hashCode(): Int = 31 * (31 * id.hashCode() + x.hashCode()) + y.hashCode()

        override fun toString(): String = "FingerCancelled(id=$id, x=$x, y=$y)"
    }

    /** Reports that a window gained keyboard focus, so key events go to it. */
    public object WindowFocusGained : PlatformEvent() {
        override fun toString(): String = "WindowFocusGained"
    }

    /** Reports that a window lost keyboard focus, so key events stop going to it. */
    public object WindowFocusLost : PlatformEvent() {
        override fun toString(): String = "WindowFocusLost"
    }
}

/** Whether the system this program was built for sends [LifecycleSignal]s, which only iOS does here. */
@OptIn(ExperimentalNativeApi::class)
internal val platformSendsLifecycleSignals: Boolean = Platform.osFamily == OsFamily.IOS

/**
 * Kind of the current event populated by [EventPump.pollNext].
 */
@KlyphPlatformApi
public enum class PlatformEventKind {
    /** Application quit request. */
    QUIT,
    /** Key pressed or repeated. */
    KEY_DOWN,
    /** Key released. */
    KEY_UP,
    /** Mouse pointer moved. */
    MOUSE_MOVED,
    /** Mouse button pressed. */
    MOUSE_BUTTON_DOWN,
    /** Mouse button released. */
    MOUSE_BUTTON_UP,
    /** Mouse wheel or touchpad scrolled. */
    MOUSE_WHEEL,
    /** Finger touched a screen. */
    FINGER_DOWN,
    /** Finger moved on a screen. */
    FINGER_MOVED,
    /** Finger lifted off a screen. */
    FINGER_UP,
    /** The system took a finger's touch away. */
    FINGER_CANCELLED,
    /** Gamepad connected. */
    GAMEPAD_CONNECTED,
    /** Gamepad disconnected. */
    GAMEPAD_DISCONNECTED,
    /** Gamepad button pressed. */
    GAMEPAD_BUTTON_DOWN,
    /** Gamepad button released. */
    GAMEPAD_BUTTON_UP,
    /** Gamepad stick or trigger axis moved. */
    GAMEPAD_AXIS_MOVED,
    /** Window gained keyboard focus. */
    WINDOW_FOCUS_GAINED,
    /** Window lost keyboard focus. */
    WINDOW_FOCUS_LOST,
    /** Window drawable pixel size changed. */
    WINDOW_RESIZED,
    /** Window display scale or pixel density changed. */
    WINDOW_DENSITY_CHANGED,
}

/**
 * A change in the app's standing with the system, which an iPhone or iPad reports as the player
 * leaves and returns to the app. [EventPump] hands each one to its lifecycle listener at the
 * moment the system reports it, in the middle of a poll, because the system may stop the process
 * before the next poll.
 *
 * A desktop sends none of them. iOS sends each one twice in a row, so a listener must treat a
 * repeat as nothing new.
 */
@KlyphPlatformApi
public enum class LifecycleSignal {
    /**
     * The app stopped being active: the player opened Control Center or the app switcher, pulled
     * down a notification, got a call, locked the screen or pressed home. It keeps running and
     * may come back with [DID_ENTER_FOREGROUND] without going to the background.
     */
    WILL_ENTER_BACKGROUND,

    /** The app is in the background. The system suspends it about a second later. */
    DID_ENTER_BACKGROUND,

    /** The app is about to leave the background. [DID_ENTER_FOREGROUND] follows. */
    WILL_ENTER_FOREGROUND,

    /** The app is active again, after [DID_ENTER_BACKGROUND] or [WILL_ENTER_BACKGROUND] alone. */
    DID_ENTER_FOREGROUND,

    /** The system is low on memory and may end the app unless it frees some. */
    LOW_MEMORY,

    /**
     * The system is ending the app while it runs, as iOS does when the player closes it from the
     * app switcher. Nothing runs after the listener returns; the engine ends the process from the
     * listener with [Sdl.exitTerminated].
     */
    TERMINATING,
}

/**
 * Drains SDL's event queue. Owns one native event record, so [pollNext] allocates nothing per
 * event and [pollOrNull] allocates nothing beyond the returned [PlatformEvent]. [close] it when
 * the pump is no longer needed, before [Sdl.quit].
 *
 * The pump opens every gamepad SDL announces, because SDL only delivers button and axis events for
 * open gamepads, and closes each one when it is disconnected or the pump is closed. Start
 * [Subsystem.GAMEPAD] to get gamepad events at all.
 *
 * The pump reports fingers on a screen, such as a phone's, as [PlatformEventKind.FINGER_DOWN] and
 * the other finger kinds, at most one event per finger and change, with positions in window
 * points. It skips the touches of indirect devices, such as a Mac's trackpad, whose fingers are on
 * no screen. Creating a pump turns off SDL's own emulation both ways (the hints
 * `SDL_TOUCH_MOUSE_EVENTS` and `SDL_MOUSE_TOUCH_EVENTS`), for the whole process, so a finger is
 * never also reported as the mouse and the mouse never as a finger; klyph's input layer does its
 * own emulation. The pump also skips the mouse events and the touches SDL makes from each other
 * all the same, and the touches SDL makes from a pen, whose mouse events it keeps. A finger in a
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
    private val touchScreens: TouchScreens = SdlTouchScreens(),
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

    /** Hands the signals to the listener and keeps what it throws, or `null` without a watch. */
    private val relay: LifecycleRelay? = if (watchesLifecycle) lifecycleListener?.let(::LifecycleRelay) else null

    /** [relay] as the watch's `userdata`, or `null` without a listener. */
    private val watchRef: StableRef<LifecycleRelay>? = relay?.let { StableRef.create(it) }

    /** The touch device the last finger event came from, so a run of events asks [touchScreens] once. */
    private var lastTouchId: ULong = 0u

    /** Whether [lastTouchId] holds a device already asked about. */
    private var hasLastTouch = false

    /** Whether [lastTouchId] is a screen. */
    private var lastTouchIsScreen = false

    init {
        if (watchRef != null && !SDL_AddEventWatch(lifecycleWatch, watchRef.asCPointer())) {
            watchRef.dispose()
            nativeHeap.free(event)
            (touchScreens as? AutoCloseable)?.close()
            sdlFailure("SDL_AddEventWatch")
        }
        // klyph turns fingers into the mouse itself, so SDL must not do it as well, either way.
        SDL_SetHint(SDL_HINT_TOUCH_MOUSE_EVENTS, "0")
        SDL_SetHint(SDL_HINT_MOUSE_TOUCH_EVENTS, "0")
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
    public var fingerId: FingerId = FingerId(0u)
        private set

    /**
     * Finger X coordinate in window points for the finger kinds. It is NaN for a lift or a
     * cancelled touch in a window whose size cannot be read; a press or a move there is skipped.
     */
    public var fingerX: Float = 0f
        private set

    /** Finger Y coordinate in window points for the finger kinds, NaN when [fingerX] is. */
    public var fingerY: Float = 0f
        private set

    /** Horizontal finger movement in points since its previous event, for [PlatformEventKind.FINGER_MOVED]. */
    public var fingerDx: Float = 0f
        private set

    /** Vertical finger movement in points since its previous event, for [PlatformEventKind.FINGER_MOVED]. */
    public var fingerDy: Float = 0f
        private set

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
    public var pixelDensity: Float = 0f
        private set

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
            if (populateInputEvent() || populateFingerEvent() || populateDeviceOrWindowEvent()) {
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
        if (isMouseMadeFromTouch()) return false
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

    /**
     * Returns `true` for a mouse event SDL made from a touch, which the pump skips. The pump turns
     * that emulation off as it is created, so such events come from touches that arrived before
     * the pump existed, which SDL still turned into mouse events, or from an app that turned the
     * emulation on again.
     */
    private fun isMouseMadeFromTouch(): Boolean = when (event.type) {
        SDL_EVENT_MOUSE_MOTION -> event.motion.which == TOUCH_MOUSE_ID
        SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP -> event.button.which == TOUCH_MOUSE_ID
        SDL_EVENT_MOUSE_WHEEL -> event.wheel.which == TOUCH_MOUSE_ID
        else -> false
    }

    /**
     * Fills the finger fields from a finger event on a screen and returns `true`, or returns
     * `false` for any other event, for a finger on no screen, and for a press or a move in a window
     * whose size cannot be read, whose lift then comes with [fingerX] and [fingerY] at NaN.
     */
    private fun populateFingerEvent(): Boolean {
        val kind = fingerKindOrNull(event.type)
        val finger = event.tfinger
        if (kind == null || !isScreen(finger.touchID)) return false
        val hasSize = touchScreens.readSizeOf(finger.windowID)
        val isLift = kind == PlatformEventKind.FINGER_UP || kind == PlatformEventKind.FINGER_CANCELLED
        // Without the window's size the finger has no position: a press is skipped, and so is a
        // move, which leaves the finger where it was; a lift is kept, at no position.
        if (hasSize || isLift) {
            eventKind = kind
            fingerId = FingerId(finger.fingerID)
            // SDL gives the position as a fraction of the window and the movement as a fraction of its size.
            fingerX = if (hasSize) finger.x * touchScreens.width else Float.NaN
            fingerY = if (hasSize) finger.y * touchScreens.height else Float.NaN
            fingerDx = if (kind == PlatformEventKind.FINGER_MOVED) finger.dx * touchScreens.width else 0f
            fingerDy = if (kind == PlatformEventKind.FINGER_MOVED) finger.dy * touchScreens.height else 0f
        }
        return hasSize || isLift
    }

    /**
     * Returns `true` when the touch device [touchId] is a screen. The touches SDL makes from the
     * mouse or a pen are on none. The answer for the last device asked about is kept.
     */
    private fun isScreen(touchId: ULong): Boolean {
        if (touchId == MOUSE_TOUCH_ID || touchId == PEN_TOUCH_ID) return false
        if (!hasLastTouch || touchId != lastTouchId) {
            lastTouchId = touchId
            lastTouchIsScreen = touchScreens.isScreen(touchId)
            hasLastTouch = true
        }
        return lastTouchIsScreen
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
        SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED -> {
            val window = SDL_GetWindowFromID(event.window.windowID)
            val density = if (window == null) 0f else SDL_GetWindowPixelDensity(window)
            if (density > 0f) {
                eventKind = PlatformEventKind.WINDOW_DENSITY_CHANGED
                pixelDensity = density
                true
            } else {
                false
            }
        }
        else -> false
    }

    private fun openGamepad(id: UInt): Boolean {
        val gamepad = if (id in gamepads) null else SDL_OpenGamepad(id)
        if (gamepad == null) return false
        gamepads[id] = gamepad
        eventKind = PlatformEventKind.GAMEPAD_CONNECTED
        gamepadId = GamepadId(id)
        gamepadName = SDL_GetGamepadName(gamepad)?.toKString().orEmpty()
        return true
    }

    private fun closeGamepad(id: UInt): Boolean {
        val gamepad = gamepads.remove(id) ?: return false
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
    private fun translateOrNull(): PlatformEvent? = if (isMouseMadeFromTouch()) null else when (event.type) {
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
            if (populateFingerEvent()) fingerEventOf(eventKind) else null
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
        SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED -> {
            // The event carries no value; a window destroyed since it was queued is skipped.
            val window = SDL_GetWindowFromID(event.window.windowID)
            val density = if (window == null) 0f else SDL_GetWindowPixelDensity(window)
            if (density > 0f) PlatformEvent.WindowDensityChanged(density) else null
        }
        else -> null
    }

    /** Returns the [PlatformEvent] of the finger fields [populateFingerEvent] filled last, for the finger [kind]. */
    private fun fingerEventOf(kind: PlatformEventKind): PlatformEvent = when (kind) {
        PlatformEventKind.FINGER_DOWN -> PlatformEvent.FingerDown(fingerId, x = fingerX, y = fingerY)
        PlatformEventKind.FINGER_MOVED -> PlatformEvent.FingerMoved(fingerId, x = fingerX, y = fingerY, dx = fingerDx, dy = fingerDy)
        PlatformEventKind.FINGER_UP -> PlatformEvent.FingerUp(fingerId, x = fingerX, y = fingerY)
        else -> PlatformEvent.FingerCancelled(fingerId, x = fingerX, y = fingerY)
    }

    private var isClosed = false

    /** Removes the lifecycle watch, closes every open gamepad and frees the event record. Calling it again does nothing. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        (touchScreens as? AutoCloseable)?.close()
        if (watchRef != null) {
            SDL_RemoveEventWatch(lifecycleWatch, watchRef.asCPointer())
            watchRef.dispose()
        }
        for (gamepad in gamepads.values) SDL_CloseGamepad(gamepad)
        gamepads.clear()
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

/** Returns the finger kind of the SDL event [type], or `null` when it is no finger event. */
private fun fingerKindOrNull(type: UInt): PlatformEventKind? = when (type) {
    SDL_EVENT_FINGER_DOWN -> PlatformEventKind.FINGER_DOWN
    SDL_EVENT_FINGER_MOTION -> PlatformEventKind.FINGER_MOVED
    SDL_EVENT_FINGER_UP -> PlatformEventKind.FINGER_UP
    SDL_EVENT_FINGER_CANCELED -> PlatformEventKind.FINGER_CANCELLED
    else -> null
}
