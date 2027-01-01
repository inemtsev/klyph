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
import klyph.platform.sdl.SDL_EVENT_QUIT
import klyph.platform.sdl.SDL_EVENT_WINDOW_FOCUS_GAINED
import klyph.platform.sdl.SDL_EVENT_WINDOW_FOCUS_LOST
import klyph.platform.sdl.SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.TimeSource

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

    /**
     * Reports that a window's safe area, the part of it nothing covers, changed to the rectangle
     * whose top-left corner is at ([x], [y]) and that is [width] by [height], all in window
     * points. See [Window.safeAreaX].
     *
     * A resize changes the safe area too, so a desktop window reports one with every resize; an
     * iPhone or iPad reports one as it turns.
     */
    public class WindowSafeAreaChanged(
        /** Left edge in points from the window's left edge. */
        public val x: Int,
        /** Top edge in points from the window's top edge. */
        public val y: Int,
        /** Width in points. */
        public val width: Int,
        /** Height in points. */
        public val height: Int,
    ) : PlatformEvent() {
        override fun equals(other: Any?): Boolean =
            other is WindowSafeAreaChanged && x == other.x && y == other.y && width == other.width && height == other.height

        override fun hashCode(): Int = 31 * (31 * (31 * x + y) + width) + height

        override fun toString(): String = "WindowSafeAreaChanged(x=$x, y=$y, width=$width, height=$height)"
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
    /** Window safe area changed, by a resize or as the device turned. */
    WINDOW_SAFE_AREA_CHANGED,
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
    touchScreens: TouchScreens = platformTouchScreens(),
    /** Everything the pump asks the platform. */
    internal val source: EventSource = platformEventSource(),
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

    /** The event [source] read last. */
    private val record = EventRecord()

    /**
     * The open gamepads and whether SDL says each has rumble motors, asked once as it opens, in
     * arrays so [rumbleGamepads] walks them by index without allocating. Empty after [close].
     */
    internal val gamepads = OpenGamepads()

    /** Hands the signals to the listener and keeps what it throws, or `null` without a watch. */
    private val relay: LifecycleRelay? = if (watchesLifecycle) lifecycleListener?.let { LifecycleRelay(it, source) } else null

    /** Reads the finger events, and tells the mouse events SDL made from touches. */
    private val fingers = FingerReader(touchScreens)

    /** Reads the window events whose values SDL leaves out: density and safe area. */
    private val windows = WindowReader()

    init {
        if (relay != null && !source.addLifecycleWatch(relay)) {
            // Read before the closes, so that nothing they call can replace SDL's error text.
            val message = sdlFailureMessage("SDL_AddEventWatch")
            source.close()
            fingers.close()
            throw SdlException(message)
        }
        source.turnOffTouchEmulation()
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
        while (pollSource()) {
            val isFinger = fingers.readOrNull(record)?.let { eventKind = it } != null
            if (isFinger || populateInputEvent() || populateDeviceOrWindowEvent()) {
                timestamp = record.timestamp.nanoseconds
                return true
            }
        }
        return false
    }

    /**
     * Takes the next event off SDL's queue into [record] and returns `true`, or returns `false`
     * when the queue is empty, then throws what the lifecycle listener threw meanwhile.
     */
    private fun pollSource(): Boolean {
        val polled = source.poll(record)
        relay?.throwFailure()
        return polled
    }

    private fun populateInputEvent(): Boolean {
        if (fingers.isMouseMadeFromTouch(record)) return false
        var matched = true
        when (record.type) {
            SDL_EVENT_QUIT -> eventKind = PlatformEventKind.QUIT
            SDL_EVENT_KEY_DOWN -> {
                eventKind = PlatformEventKind.KEY_DOWN
                keyCode = KeyCode(record.a.toUInt())
                isRepeat = record.flag
                scancode = Scancode(record.b.toUInt())
            }
            SDL_EVENT_KEY_UP -> {
                eventKind = PlatformEventKind.KEY_UP
                keyCode = KeyCode(record.a.toUInt())
                scancode = Scancode(record.b.toUInt())
            }
            SDL_EVENT_MOUSE_MOTION -> {
                eventKind = PlatformEventKind.MOUSE_MOVED
                mouseX = record.x
                mouseY = record.y
                mouseDx = record.dx
                mouseDy = record.dy
            }
            SDL_EVENT_MOUSE_BUTTON_DOWN -> {
                // The number is checked before the button is made: a nullable MouseButton would be an object.
                if (!isMouseButton(record.a)) {
                    matched = false
                } else {
                    eventKind = PlatformEventKind.MOUSE_BUTTON_DOWN
                    mouseButton = MouseButton(record.a - 1)
                    mouseX = record.x
                    mouseY = record.y
                    mouseClicks = record.b
                }
            }
            SDL_EVENT_MOUSE_BUTTON_UP -> {
                if (!isMouseButton(record.a)) {
                    matched = false
                } else {
                    eventKind = PlatformEventKind.MOUSE_BUTTON_UP
                    mouseButton = MouseButton(record.a - 1)
                    mouseX = record.x
                    mouseY = record.y
                }
            }
            SDL_EVENT_MOUSE_WHEEL -> {
                eventKind = PlatformEventKind.MOUSE_WHEEL
                val flipped = record.flag
                mouseDx = if (flipped) 0f - record.x else record.x
                mouseDy = if (flipped) 0f - record.y else record.y
            }
            else -> matched = false
        }
        return matched
    }

    private fun populateDeviceOrWindowEvent(): Boolean = when (record.type) {
        SDL_EVENT_GAMEPAD_ADDED -> openGamepad(record.which.toUInt())
        SDL_EVENT_GAMEPAD_REMOVED -> closeGamepad(record.which.toUInt())
        SDL_EVENT_GAMEPAD_BUTTON_DOWN -> {
            eventKind = PlatformEventKind.GAMEPAD_BUTTON_DOWN
            gamepadId = GamepadId(record.which.toUInt())
            gamepadButton = GamepadButton(record.a)
            true
        }
        SDL_EVENT_GAMEPAD_BUTTON_UP -> {
            eventKind = PlatformEventKind.GAMEPAD_BUTTON_UP
            gamepadId = GamepadId(record.which.toUInt())
            gamepadButton = GamepadButton(record.a)
            true
        }
        SDL_EVENT_GAMEPAD_AXIS_MOTION -> {
            eventKind = PlatformEventKind.GAMEPAD_AXIS_MOVED
            gamepadId = GamepadId(record.which.toUInt())
            gamepadAxis = GamepadAxis(record.a)
            gamepadAxisValue = normalizedAxisValue(record.b.toShort())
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
            pixelWidth = record.a
            pixelHeight = record.b
            true
        }
        else -> windows.readOrNull(record, source)?.let { eventKind = it } != null
    }

    private fun openGamepad(id: UInt): Boolean {
        val gamepad = if (gamepads.indexOf(id) >= 0) 0L else source.openGamepad(id)
        if (gamepad == 0L) return false
        gamepads.add(id, gamepad, hasRumble = source.gamepadRumbles(gamepad))
        eventKind = PlatformEventKind.GAMEPAD_CONNECTED
        gamepadId = GamepadId(id)
        gamepadName = source.gamepadName(gamepad)
        return true
    }

    private fun closeGamepad(id: UInt): Boolean {
        val index = gamepads.indexOf(id)
        if (index < 0) return false
        source.closeGamepad(gamepads.addressAt(index))
        gamepads.removeAt(index)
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
        while (pollSource()) {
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
            val received = source.wait(record, milliseconds)
            relay?.throwFailure()
            if (!received) return null
            translateOrNull()?.let { return it }
        }
    }

    /** Returns the [PlatformEvent] for [record], or `null` when it is not modeled. */
    private fun translateOrNull(): PlatformEvent? = if (fingers.isMouseMadeFromTouch(record)) null else when (record.type) {
        SDL_EVENT_QUIT -> PlatformEvent.Quit
        SDL_EVENT_KEY_DOWN ->
            PlatformEvent.KeyDown(KeyCode(record.a.toUInt()), isRepeat = record.flag, scancode = Scancode(record.b.toUInt()))
        SDL_EVENT_KEY_UP -> PlatformEvent.KeyUp(KeyCode(record.a.toUInt()), scancode = Scancode(record.b.toUInt()))
        SDL_EVENT_MOUSE_MOTION -> PlatformEvent.MouseMoved(x = record.x, y = record.y, dx = record.dx, dy = record.dy)
        SDL_EVENT_MOUSE_BUTTON_DOWN -> if (isMouseButton(record.a)) {
            PlatformEvent.MouseButtonDown(MouseButton(record.a - 1), x = record.x, y = record.y, clicks = record.b)
        } else {
            null
        }
        SDL_EVENT_MOUSE_BUTTON_UP -> if (isMouseButton(record.a)) {
            PlatformEvent.MouseButtonUp(MouseButton(record.a - 1), x = record.x, y = record.y)
        } else {
            null
        }
        SDL_EVENT_FINGER_DOWN, SDL_EVENT_FINGER_MOTION, SDL_EVENT_FINGER_UP, SDL_EVENT_FINGER_CANCELED ->
            fingers.readOrNull(record)?.let { fingers.eventOf(it) }
        SDL_EVENT_MOUSE_WHEEL -> if (record.flag) {
            // Subtracting from zero flips the sign without turning 0 into -0.
            PlatformEvent.MouseWheelScrolled(dx = 0f - record.x, dy = 0f - record.y)
        } else {
            PlatformEvent.MouseWheelScrolled(dx = record.x, dy = record.y)
        }
        SDL_EVENT_GAMEPAD_ADDED ->
            if (openGamepad(record.which.toUInt())) PlatformEvent.GamepadConnected(gamepadId, gamepadName) else null
        SDL_EVENT_GAMEPAD_REMOVED ->
            if (closeGamepad(record.which.toUInt())) PlatformEvent.GamepadDisconnected(gamepadId) else null
        SDL_EVENT_GAMEPAD_BUTTON_DOWN ->
            PlatformEvent.GamepadButtonDown(GamepadId(record.which.toUInt()), GamepadButton(record.a))
        SDL_EVENT_GAMEPAD_BUTTON_UP ->
            PlatformEvent.GamepadButtonUp(GamepadId(record.which.toUInt()), GamepadButton(record.a))
        SDL_EVENT_GAMEPAD_AXIS_MOTION -> PlatformEvent.GamepadAxisMoved(
            GamepadId(record.which.toUInt()),
            GamepadAxis(record.a),
            normalizedAxisValue(record.b.toShort()),
        )
        SDL_EVENT_WINDOW_FOCUS_GAINED -> PlatformEvent.WindowFocusGained
        SDL_EVENT_WINDOW_FOCUS_LOST -> PlatformEvent.WindowFocusLost
        SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED ->
            PlatformEvent.WindowResized(pixelWidth = record.a, pixelHeight = record.b)
        // A density or safe area change carries no value: WindowReader reads it from the window.
        else -> windows.readOrNull(record, source)?.let { windows.eventOf(it) }
    }

    private var isClosed = false

    /** Removes the lifecycle watch, closes every open gamepad and frees the event record. Calling it again does nothing. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        fingers.close()
        if (relay != null) source.removeLifecycleWatch()
        for (index in 0 until gamepads.size) source.closeGamepad(gamepads.addressAt(index))
        gamepads.clear()
        source.close()
    }

    override fun toString(): String = "EventPump(gamepads=${gamepads.size})"
}
