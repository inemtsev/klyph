package klyph.event

import klyph.input.Finger
import klyph.math.Rect
import klyph.platform.GamepadButton
import klyph.platform.GamepadId
import klyph.platform.KeyCode
import klyph.platform.MouseButton
import klyph.platform.Scancode

/**
 * Published when the user asks the application to quit: the window close button, the system quit
 * shortcut (Cmd+Q on macOS), or an interrupt signal.
 *
 * On an iPhone or iPad, a quit that arrives as the app goes to the background, or while it is
 * there, ends the loop with no further frame, so no system sees this event; the scenes still
 * leave and `Phase.SHUTDOWN` still runs.
 */
public object QuitRequested {
    override fun toString(): String = "QuitRequested"
}

/**
 * Published when the window's drawable area changes size. [pixelWidth] and [pixelHeight] are the
 * new size in physical pixels, which differ from window coordinates on high-density displays.
 */
public class WindowResized(
    /** The new drawable width in physical pixels. */
    public val pixelWidth: Int,
    /** The new drawable height in physical pixels. */
    public val pixelHeight: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is WindowResized && other.pixelWidth == pixelWidth && other.pixelHeight == pixelHeight

    override fun hashCode(): Int = 31 * pixelWidth + pixelHeight

    override fun toString(): String = "WindowResized(pixelWidth=$pixelWidth, pixelHeight=$pixelHeight)"
}

/**
 * Published when the window's pixel density changes, typically because it moved to a display
 * with a different density. [pixelDensity] is the new number of pixels per point, as in
 * [klyph.platform.Window.pixelDensity].
 *
 * `App.camera` works in screen units, points or design units, so the view keeps its framing
 * without a change to its zoom; the renderer draws the same units with the new number of pixels.
 */
public class WindowDensityChanged(
    /** The new number of pixels per point: 2 on a Retina display, 1 on a standard one. */
    public val pixelDensity: Float,
) {
    override fun equals(other: Any?): Boolean = other is WindowDensityChanged && other.pixelDensity == pixelDensity

    override fun hashCode(): Int = pixelDensity.hashCode()

    override fun toString(): String = "WindowDensityChanged(pixelDensity=$pixelDensity)"
}

/**
 * Published when the window's safe area changes: [safeArea] is the new `app.window.safeArea`, the
 * part of the window nothing covers, in points from the window's top-left corner, or in design
 * units with `AppConfig.designSize`, cut to `app.window.visibleArea`. With a design size it is
 * also published when a resize or a density change gives the same area another place in design
 * units, since that is the rectangle a game reads.
 *
 * The engine publishes it at most once a frame, after all of the frame's window events, with the
 * area `app.window.safeArea` returns then, and only when that differs from the area last published.
 * On an iPhone or iPad a turn publishes [WindowResized] and this event when the size or the area
 * changes, as between portrait and landscape, and may publish nothing between the
 * two landscapes. The first frame may publish it once as the system lays the window out. On a
 * desktop the safe area is the whole window, so every resize publishes it after [WindowResized].
 *
 * @sample samples.event.EventBus.windowSafeAreaChanged
 */
public class WindowSafeAreaChanged(
    /** The new safe area, in points from the window's top-left corner or in design units. */
    public val safeArea: Rect,
) {
    override fun equals(other: Any?): Boolean = other is WindowSafeAreaChanged && other.safeArea == safeArea

    override fun hashCode(): Int = safeArea.hashCode()

    override fun toString(): String = "WindowSafeAreaChanged(safeArea=$safeArea)"
}

/**
 * Published when a key goes down: [key] is its label under the current layout and [scancode] its
 * physical position. Holding the key publishes further events with [isRepeat] set to `true` at the
 * system's key repeat rate.
 *
 * For controls that only need to know whether a key is held, read `App.input.keyboard` instead.
 */
public class KeyPressed(
    /** The label of the key that went down, under the current keyboard layout. */
    public val key: KeyCode,
    /** `true` when the event comes from the system's key repeat rather than a new press. */
    public val isRepeat: Boolean,
    /** The physical position of the key that went down. */
    public val scancode: Scancode,
) {
    override fun equals(other: Any?): Boolean =
        other is KeyPressed && other.key == key && other.isRepeat == isRepeat && other.scancode == scancode

    override fun hashCode(): Int = 31 * (31 * key.hashCode() + isRepeat.hashCode()) + scancode.hashCode()

    override fun toString(): String = "KeyPressed(key=$key, isRepeat=$isRepeat, scancode=$scancode)"
}

/** Published when a key goes up: [key] is its label under the current layout and [scancode] its physical position. */
public class KeyReleased(
    /** The label of the key that went up, under the current keyboard layout. */
    public val key: KeyCode,
    /** The physical position of the key that went up. */
    public val scancode: Scancode,
) {
    override fun equals(other: Any?): Boolean = other is KeyReleased && other.key == key && other.scancode == scancode

    override fun hashCode(): Int = 31 * key.hashCode() + scancode.hashCode()

    override fun toString(): String = "KeyReleased(key=$key, scancode=$scancode)"
}

/**
 * Published when the mouse moves to ([x], [y]) in screen units, by [dx] and [dy] screen units since
 * the previous move. Positive [dx] is to the right and positive [dy] is down.
 *
 * Several moves can arrive in one frame; `App.input.mouse` holds the last position and the summed
 * movement. On a touch screen the engine also publishes it for the finger that drives the mouse,
 * as `App.input.mouseEmulation` describes: as the finger touches, with [dx] and [dy] 0, to place
 * the mouse there unless it is there already, and as it moves.
 */
public class MouseMoved(
    /** The new horizontal position in screen units. */
    public val x: Float,
    /** The new vertical position in screen units. */
    public val y: Float,
    /** The horizontal movement since the previous move, in screen units. */
    public val dx: Float,
    /** The vertical movement since the previous move, in screen units. */
    public val dy: Float,
) {
    override fun equals(other: Any?): Boolean =
        other is MouseMoved && x.equals(other.x) && y.equals(other.y) && dx.equals(other.dx) && dy.equals(other.dy)

    override fun hashCode(): Int = 31 * (31 * (31 * x.hashCode() + y.hashCode()) + dx.hashCode()) + dy.hashCode()

    override fun toString(): String = "MouseMoved(x=$x, y=$y, dx=$dx, dy=$dy)"
}

/**
 * Published when [button] goes down with the mouse at ([x], [y]) in screen units. [clicks]
 * counts presses in quick succession: 1 for a single click, 2 for a double click, and so on.
 *
 * On a touch screen it is also published, for [MouseButton.LEFT], when the finger that drives the
 * mouse touches, as `App.input.mouseEmulation` describes, after the [MouseMoved] that places the
 * mouse; [clicks] counts quick taps as it counts clicks, and [FingerPressed] reports the same
 * touch.
 */
public class MouseButtonPressed(
    /** The button that went down. */
    public val button: MouseButton,
    /** The horizontal position in screen units. */
    public val x: Float,
    /** The vertical position in screen units. */
    public val y: Float,
    /** The number of presses in quick succession, 1 for a single click. */
    public val clicks: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is MouseButtonPressed && button == other.button && x.equals(other.x) && y.equals(other.y) &&
            clicks == other.clicks

    override fun hashCode(): Int = 31 * (31 * (31 * button.hashCode() + x.hashCode()) + y.hashCode()) + clicks

    override fun toString(): String = "MouseButtonPressed(button=$button, x=$x, y=$y, clicks=$clicks)"
}

/**
 * Published when [button] goes up with the mouse at ([x], [y]) in screen units, and on a touch
 * screen when the finger that drives the mouse lifts or its touch is cancelled. Then ([x], [y]) is
 * where the mouse is, kept inside the window, which can differ from the point of the lift.
 */
public class MouseButtonReleased(
    /** The button that went up. */
    public val button: MouseButton,
    /** The horizontal position in screen units. */
    public val x: Float,
    /** The vertical position in screen units. */
    public val y: Float,
) {
    override fun equals(other: Any?): Boolean =
        other is MouseButtonReleased && button == other.button && x.equals(other.x) && y.equals(other.y)

    override fun hashCode(): Int = 31 * (31 * button.hashCode() + x.hashCode()) + y.hashCode()

    override fun toString(): String = "MouseButtonReleased(button=$button, x=$x, y=$y)"
}

/**
 * Published when the mouse wheel or a touchpad scrolls by [dx] and [dy]. Positive [dx] scrolls
 * right and positive [dy] scrolls up, the wheel rolled away from the user, on every system. One
 * notch of a wheel is usually 1; touchpads report fractions.
 */
public class MouseWheelScrolled(
    /** The horizontal scroll amount. */
    public val dx: Float,
    /** The vertical scroll amount. */
    public val dy: Float,
) {
    override fun equals(other: Any?): Boolean = other is MouseWheelScrolled && dx.equals(other.dx) && dy.equals(other.dy)

    override fun hashCode(): Int = 31 * dx.hashCode() + dy.hashCode()

    override fun toString(): String = "MouseWheelScrolled(dx=$dx, dy=$dy)"
}

/**
 * Published when [finger] touches the screen at ([x], [y]) in screen units. The finger is in
 * `App.input.fingers` by the time the event is read; it moves on, while the event keeps the
 * position of the touch.
 *
 * When the finger drives the mouse, as `App.input.mouseEmulation` describes, a [MouseMoved] that
 * places the mouse, unless the mouse is there already, and a [MouseButtonPressed] for
 * [MouseButton.LEFT] are published after it.
 */
public class FingerPressed(
    /** The finger that touched the screen. */
    public val finger: Finger,
    /** The horizontal position of the touch in screen units. */
    public val x: Float,
    /** The vertical position of the touch in screen units. */
    public val y: Float,
) {
    override fun equals(other: Any?): Boolean = other is FingerPressed && finger === other.finger && x.equals(other.x) && y.equals(other.y)

    override fun hashCode(): Int = 31 * (31 * finger.hashCode() + x.hashCode()) + y.hashCode()

    override fun toString(): String = "FingerPressed(finger=$finger, x=$x, y=$y)"
}

/**
 * Published when [finger] moves on the screen to ([x], [y]) in screen units, by [dx] and [dy]
 * screen units since its previous event. Positive [dx] is to the right and positive [dy] is down.
 *
 * Several moves can arrive in one frame; the finger holds the last position and the summed
 * movement. When the finger drives the mouse, a [MouseMoved] is published too.
 */
public class FingerMoved(
    /** The finger that moved. */
    public val finger: Finger,
    /** The new horizontal position in screen units. */
    public val x: Float,
    /** The new vertical position in screen units. */
    public val y: Float,
    /** The horizontal movement since the previous event, in screen units. */
    public val dx: Float,
    /** The vertical movement since the previous event, in screen units. */
    public val dy: Float,
) {
    override fun equals(other: Any?): Boolean =
        other is FingerMoved && finger === other.finger && x.equals(other.x) && y.equals(other.y) && dx.equals(other.dx) &&
            dy.equals(other.dy)

    override fun hashCode(): Int =
        31 * (31 * (31 * (31 * finger.hashCode() + x.hashCode()) + y.hashCode()) + dx.hashCode()) + dy.hashCode()

    override fun toString(): String = "FingerMoved(finger=$finger, x=$x, y=$y, dx=$dx, dy=$dy)"
}

/**
 * Published when [finger] lifts off the screen at ([x], [y]) in screen units, or when the system
 * takes its touch away, as an iPhone does when Control Center opens or a call comes in, and as the
 * window loses focus. Then [isCancelled] is `true`: the player did not lift the finger on purpose,
 * so a game should not act on the lift.
 *
 * When the finger drives the mouse, a [MouseButtonReleased] for [MouseButton.LEFT] is published
 * too, cancelled or not.
 */
public class FingerReleased(
    /** The finger that lifted. */
    public val finger: Finger,
    /** The horizontal position of the lift in screen units. */
    public val x: Float,
    /** The vertical position of the lift in screen units. */
    public val y: Float,
    /** `true` when the system took the touch away instead of the player lifting the finger. */
    public val isCancelled: Boolean,
) {
    override fun equals(other: Any?): Boolean =
        other is FingerReleased && finger === other.finger && x.equals(other.x) && y.equals(other.y) && isCancelled == other.isCancelled

    override fun hashCode(): Int = 31 * (31 * (31 * finger.hashCode() + x.hashCode()) + y.hashCode()) + isCancelled.hashCode()

    override fun toString(): String = "FingerReleased(finger=$finger, x=$x, y=$y, isCancelled=$isCancelled)"
}

/**
 * Published when a gamepad named [name] is connected as [id]. Gamepads plugged in before the app
 * started are announced this way during the first frames. The pad is in `App.input.gamepads` by
 * the time the event is read.
 */
public class GamepadConnected(
    /** The id of the new gamepad, valid until it is disconnected. */
    public val id: GamepadId,
    /** The name SDL reports for the device, or an empty string when it knows none. */
    public val name: String,
) {
    override fun equals(other: Any?): Boolean = other is GamepadConnected && id == other.id && name == other.name

    override fun hashCode(): Int = 31 * id.hashCode() + name.hashCode()

    override fun toString(): String = "GamepadConnected(id=$id, name=$name)"
}

/** Published when the gamepad [id] is disconnected. The id is not used again. */
public class GamepadDisconnected(
    /** The id of the gamepad that was disconnected. */
    public val id: GamepadId,
) {
    override fun equals(other: Any?): Boolean = other is GamepadDisconnected && id == other.id

    override fun hashCode(): Int = id.hashCode()

    override fun toString(): String = "GamepadDisconnected(id=$id)"
}

/** Published when [button] goes down on the gamepad [id]. */
public class GamepadButtonPressed(
    /** The gamepad the button belongs to. */
    public val id: GamepadId,
    /** The button that went down. */
    public val button: GamepadButton,
) {
    override fun equals(other: Any?): Boolean = other is GamepadButtonPressed && id == other.id && button == other.button

    override fun hashCode(): Int = 31 * id.hashCode() + button.hashCode()

    override fun toString(): String = "GamepadButtonPressed(id=$id, button=$button)"
}

/** Published when [button] goes up on the gamepad [id]. */
public class GamepadButtonReleased(
    /** The gamepad the button belongs to. */
    public val id: GamepadId,
    /** The button that went up. */
    public val button: GamepadButton,
) {
    override fun equals(other: Any?): Boolean = other is GamepadButtonReleased && id == other.id && button == other.button

    override fun hashCode(): Int = 31 * id.hashCode() + button.hashCode()

    override fun toString(): String = "GamepadButtonReleased(id=$id, button=$button)"
}

/**
 * Published when the window gains keyboard focus, for example because the user switched back to
 * the game.
 *
 * On an iPhone or iPad it is published when the app is active again after [WindowFocusLost],
 * whether or not it went to the background in between. A game that paused on [WindowFocusLost]
 * can keep its pause screen up until the player taps, and should not resume from this event, or
 * from `App.isActive` turning `true`, alone: when the player locks the screen, the system makes
 * the app active again for a frame or two about a second after [WindowFocusLost], then sends it to
 * the background, so the game gets [WindowFocusLost], this event and [WindowFocusLost] once more
 * (seen on iOS 27.2).
 *
 * The event is the same whether the app comes back from the background or only from Control
 * Center, the app switcher or a notification. To tell them apart, set a flag in an
 * `App.onSuspend` action, which runs as the app goes to the background, and read and clear it
 * when this event arrives.
 */
public object WindowFocusGained {
    override fun toString(): String = "WindowFocusGained"
}

/**
 * Published when the window loses keyboard focus, for example because the user switched to another
 * application. By then `App.input` has released every held key and button; a game typically
 * pauses here.
 *
 * On an iPhone or iPad it is published when the app stops being active: the player opens Control
 * Center or the app switcher, pulls down a notification, gets a call, locks the screen or goes to
 * the home screen. The game keeps running and drawing until the app goes to the background, which
 * may not happen at all, so this is a place to pause and show a pause screen; [WindowFocusGained]
 * follows when the app is active again. `App.isActive` reads `false` over the same stretch and can
 * be read in any frame, so a scene that starts while the app is inactive can pause too. When the
 * app goes to the background at once, the event reaches the systems in the first frame after the
 * return, which is when the player sees the pause screen anyway. To save what must survive, use
 * `App.onSave`, which runs before the app is suspended.
 */
public object WindowFocusLost {
    override fun toString(): String = "WindowFocusLost"
}

/**
 * Published when the system warns that the device is running out of memory, in the next frame
 * that runs after the warning. Only an iPhone or iPad sends it; a desktop never does.
 *
 * The engine frees nothing by itself. A game that keeps something it can make again, such as a
 * cache of generated levels, can drop it here. If memory stays short the system may end the app
 * without another word, so a game saves through `App.onSave` and as it goes, not here. A
 * warning that arrives while the app is in the background is published in the first frame after
 * the return. Several warnings before a frame make one event.
 */
public object MemoryWarningReceived {
    override fun toString(): String = "MemoryWarningReceived"
}
