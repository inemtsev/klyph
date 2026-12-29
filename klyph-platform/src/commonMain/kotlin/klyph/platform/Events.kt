package klyph.platform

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
