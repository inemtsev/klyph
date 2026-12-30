package klyph.input

import klyph.event.Events
import klyph.event.FingerMoved
import klyph.event.FingerPressed
import klyph.event.FingerReleased
import klyph.event.MouseButtonPressed
import klyph.event.MouseButtonReleased
import klyph.event.MouseMoved
import klyph.event.MouseWheelScrolled
import klyph.platform.EventPump
import klyph.platform.FingerId
import klyph.platform.GamepadAxis
import klyph.platform.GamepadButton
import klyph.platform.GamepadId
import klyph.platform.MouseButton
import klyph.platform.PlatformEvent
import klyph.platform.PlatformEventKind
import klyph.platform.Scancode
import klyph.render.Camera
import klyph.render.ScreenMapping
import kotlin.experimental.ExperimentalNativeApi
import kotlin.time.Duration

/**
 * Holds the state of the keyboard, the mouse, the fingers on a touch screen and every connected
 * gamepad as of this frame, so a system asks "is this key down?" instead of following key events.
 * Read it through `App.input`.
 *
 * The engine updates it at the start of each frame's `Phase.INPUT`, from the platform events that
 * arrived since the previous frame, before any system runs; it stays the same for the rest of the
 * frame. Inside `Phase.FIXED_UPDATE`, "just pressed" and "just released" follow fixed steps
 * instead of frames: a change is seen by the first step after it, once, as
 * [Keyboard.isJustPressed] describes. The matching `klyph.event` events are published in the same
 * step, for code that needs every event in order. When the window loses focus, every held key and
 * button is released and reads as just released that frame, every finger's touch is cancelled,
 * and every gamepad axis reads 0, so nothing stays stuck while the window is in the background.
 *
 * [toString] gives the number of keys, mouse buttons and fingers down and the number of gamepads,
 * for example `Input(keysDown=2, mouseButtonsDown=0, gamepads=1, fingersDown=0)`.
 *
 * Not thread-safe. Samples live in the sandbox because they need a display.
 */
public class Input internal constructor(
    /** The bus the engine publishes the mouse and finger events into, `App.events` in an app. */
    private val events: Events = Events(),
    mouseEmulation: MouseEmulation = MouseEmulation.FIRST_FINGER,
    /** Whether the mouse acts as a finger, from `AppConfig.touchSimulation`. */
    private val touchSimulation: TouchSimulation = TouchSimulation.NONE,
    /**
     * Maps the window points the platform reports onto screen units, design units with a design
     * size, as each event comes in, and gives the window's edges the mouse a finger drives is kept
     * inside, as SDL keeps its own. The default is the identity with no right or bottom edge.
     */
    private val screen: ScreenMapping = ScreenMapping(),
) {
    private val connected = ArrayList<Gamepad>()
    private val clock = StepClock()
    private val touches = Fingers(clock)

    /** The keyboard's keys. */
    public val keyboard: Keyboard = Keyboard(clock)

    /** The mouse's position, movement, wheel and buttons. */
    public val mouse: Mouse = Mouse(clock)

    /** The mouse as a finger drives it. */
    private val emulated = EmulatedMouse(mouse, events, screen)

    /**
     * The on-screen gamepad that `App.addTouchGamepad` and `SceneBuilder.addTouchGamepad` declare,
     * fed from the fingers in [handle] and once a frame in [endFrame]; while it is shown its
     * [Gamepad] is first in [gamepads].
     */
    internal val touchGamepad = TouchGamepad(clock, events, connected, screen).apply { deadZone = DEFAULT_DEAD_ZONE }

    // The mapping the positions held were converted with, so [followScreen] can convert them again
    // when the window changes size.
    private var screenVersion = screen.version
    private var screenScaleX = screen.scaleX
    private var screenScaleY = screen.scaleY
    private var screenOffsetX = screen.offsetX
    private var screenOffsetY = screen.offsetY

    /**
     * The connected gamepads: the controllers in the order they were connected, after the touch
     * gamepad while it is shown. The list is a read-only view that
     * the engine updates at the start of a frame as pads come and go, so a reference to it stays
     * current. While a touch gamepad that `addTouchGamepad` declares is shown on the screen, it is
     * first in the list, named `klyph touch gamepad`, and reads as any other pad: it is shown only
     * while touch is what the player uses, so code that reads `gamepads.firstOrNull()` reads it even
     * with a controller connected. Each time it is shown it is a new [Gamepad], as a controller
     * unplugged and plugged in again is, so read the list each frame instead of keeping a pad.
     */
    public val gamepads: List<Gamepad> = connected

    /**
     * The fingers on the screen this frame, oldest touch first: every finger down, and every finger
     * that lifted and whose release both a frame and a fixed step have not yet seen, so a tap that
     * begins and ends inside one frame is in the list once, reading [Finger.isJustPressed] and
     * [Finger.isJustReleased] with [Finger.isDown] already `false`. A lifted finger leaves the list
     * at the start of the first frame after a frame and a fixed step have both seen its release.
     * When frames run no fixed step, as when the frame rate is higher than the fixed rate, that can
     * be several frames after the lift, in which the finger reads as up and, outside
     * `Phase.FIXED_UPDATE`, as not just released.
     *
     * At most ten fingers are down at once; one that touches while ten are down is ignored until it
     * lifts. Only fingers on a screen count: the touches of a trackpad are none. The list is a
     * read-only view the engine updates at the start of a frame, so a reference to it stays
     * current. It is empty on a computer without a touch screen, unless [TouchSimulation.MOUSE]
     * makes the mouse a finger.
     *
     * @sample samples.guide.InputGuide.fingers
     */
    public val fingers: List<Finger> = touches.list

    /**
     * Whether the first finger on the screen also drives [mouse], starting as
     * `AppConfig.mouseEmulation`. With [MouseEmulation.FIRST_FINGER], the default, the first
     * finger down holds [MouseButton.LEFT] and moves the mouse until it lifts, so code written for
     * the mouse works on a phone; [Mouse.fingerOrNull] tells which finger that is. A change applies
     * from the next finger that touches: a finger that drives the mouse when it is set to
     * [MouseEmulation.NONE] keeps driving it until it lifts.
     *
     * @sample samples.guide.InputGuide.fingersAlone
     */
    public var mouseEmulation: MouseEmulation = mouseEmulation

    /**
     * The kind of device the player used last, so a game can show "tap to start" in place of
     * "press Space". It changes when a key goes down, when a button of a real mouse goes down or
     * its wheel scrolls, when a gamepad button goes down or a stick is pushed past [deadZone], and
     * when a finger touches the screen; moving the mouse alone changes nothing, and neither do key
     * repeat and the triggers. A click of the mouse a finger drives counts as
     * [InputDevice.TOUCH], and so does a touch gamepad's stick or button, which a finger works. It
     * starts as [InputDevice.TOUCH] on an iPhone or iPad and under
     * [TouchSimulation.MOUSE], and as [InputDevice.KEYBOARD_MOUSE] elsewhere. No event reports a
     * change; read it where the game draws its prompt.
     *
     * @sample samples.guide.InputGuide.prompt
     */
    public var lastUsedDevice: InputDevice = startDeviceOf(touchSimulation)
        private set

    /**
     * Decides, for a finger at the moment it touches the screen and before the mouse emulation sees
     * it, whether to keep it away from [mouse]: when it returns `true` the finger never drives the
     * mouse, and the next finger that touches may. It is asked only for a finger the mouse
     * emulation would take and that [touchGamepad] did not, which keeps the fingers on its own
     * controls away itself; an engine control of another kind sets it. `null`, the default, keeps
     * none away.
     */
    internal var keepsFromMouse: ((Finger) -> Boolean)? = null

    /**
     * The radial dead zone [Gamepad.leftStick] and [Gamepad.rightStick] apply to every gamepad, as
     * a distance from the stick's center from 0 (none) up to but excluding 1. Starts at 0.15, which
     * hides the drift of most worn sticks.
     *
     * Setting it outside that range throws.
     *
     * @throws IllegalArgumentException if set to a value below 0 or not below 1.
     */
    public var deadZone: Float = DEFAULT_DEAD_ZONE
        set(value) {
            require(value >= 0f && value < 1f) { "Dead zone $value is outside 0 until 1." }
            field = value
            for (i in 0 until connected.size) connected[i].deadZone = value
            touchGamepad.deadZone = value
        }

    /** Returns the connected gamepad [id], or `null` when no gamepad with that id is connected. */
    public fun gamepadOrNull(id: GamepadId): Gamepad? {
        for (i in 0 until connected.size) {
            val gamepad = connected[i]
            if (gamepad.id == id) return gamepad
        }
        return null
    }

    /**
     * Forgets the previous frame's just-pressed and just-released edges, mouse and finger movement
     * and scrolling, and drops the lifted fingers a frame and a fixed step have seen.
     */
    internal fun beginFrame() {
        keyboard.clearEdges()
        mouse.beginFrame()
        touches.beginFrame()
        emulated.beginFrame()
        for (i in 0 until connected.size) connected[i].beginFrame()
    }

    /**
     * Applies the current event on [pump] to the input state without allocating a [PlatformEvent],
     * publishing the mouse and finger events it makes. Positions and movements arrive in window
     * points and are turned into screen units first; the wheel is not a position and stays as it is.
     */
    internal fun handle(pump: EventPump) {
        followScreen()
        when (pump.eventKind) {
            PlatformEventKind.KEY_DOWN -> pressKey(pump.scancode, pump.isRepeat)
            PlatformEventKind.KEY_UP -> keyboard.release(pump.scancode)
            PlatformEventKind.MOUSE_MOVED ->
                moveMouse(screen.xOf(pump.mouseX), screen.yOf(pump.mouseY), pump.mouseDx * screen.scaleX, pump.mouseDy * screen.scaleY)
            PlatformEventKind.MOUSE_BUTTON_DOWN ->
                pressMouse(pump.mouseButton, screen.xOf(pump.mouseX), screen.yOf(pump.mouseY), pump.mouseClicks, pump.timestamp)
            PlatformEventKind.MOUSE_BUTTON_UP -> releaseMouse(pump.mouseButton, screen.xOf(pump.mouseX), screen.yOf(pump.mouseY))
            PlatformEventKind.MOUSE_WHEEL -> scrollMouse(pump.mouseDx, pump.mouseDy)
            PlatformEventKind.FINGER_DOWN -> touch(pump.fingerId, screen.xOf(pump.fingerX), screen.yOf(pump.fingerY), pump.timestamp)
            PlatformEventKind.FINGER_MOVED -> moveFinger(
                pump.fingerId, screen.xOf(pump.fingerX), screen.yOf(pump.fingerY),
                pump.fingerDx * screen.scaleX, pump.fingerDy * screen.scaleY,
            )
            PlatformEventKind.FINGER_UP -> liftFinger(pump.fingerId, screen.xOf(pump.fingerX), screen.yOf(pump.fingerY), cancelled = false)
            PlatformEventKind.FINGER_CANCELLED ->
                liftFinger(pump.fingerId, screen.xOf(pump.fingerX), screen.yOf(pump.fingerY), cancelled = true)
            PlatformEventKind.WINDOW_FOCUS_LOST -> releaseAll()
            else -> handleGamepad(pump)
        }
    }

    private fun handleGamepad(pump: EventPump) {
        when (pump.eventKind) {
            PlatformEventKind.GAMEPAD_CONNECTED -> connect(pump.gamepadId, pump.gamepadName)
            PlatformEventKind.GAMEPAD_DISCONNECTED -> disconnect(pump.gamepadId)
            PlatformEventKind.GAMEPAD_BUTTON_DOWN -> pressGamepad(pump.gamepadId, pump.gamepadButton)
            PlatformEventKind.GAMEPAD_BUTTON_UP -> gamepadOrNull(pump.gamepadId)?.release(pump.gamepadButton)
            PlatformEventKind.GAMEPAD_AXIS_MOVED -> moveAxis(pump.gamepadId, pump.gamepadAxis, pump.gamepadAxisValue)
            else -> Unit
        }
    }

    /**
     * Applies [event] to the state, publishing the mouse and finger events it makes, as if it
     * happened at [timestamp] by the platform's clock, which counts the clicks of the mouse a finger
     * drives. Events that carry no input state are ignored.
     */
    internal fun handle(event: PlatformEvent, timestamp: Duration = Duration.ZERO) {
        followScreen()
        when (event) {
            is PlatformEvent.KeyDown -> pressKey(event.scancode, event.isRepeat)
            is PlatformEvent.KeyUp -> keyboard.release(event.scancode)
            is PlatformEvent.MouseMoved ->
                moveMouse(screen.xOf(event.x), screen.yOf(event.y), event.dx * screen.scaleX, event.dy * screen.scaleY)
            is PlatformEvent.MouseButtonDown -> pressMouse(event.button, screen.xOf(event.x), screen.yOf(event.y), event.clicks, timestamp)
            is PlatformEvent.MouseButtonUp -> releaseMouse(event.button, screen.xOf(event.x), screen.yOf(event.y))
            is PlatformEvent.MouseWheelScrolled -> scrollMouse(event.dx, event.dy)
            is PlatformEvent.FingerDown -> touch(event.id, screen.xOf(event.x), screen.yOf(event.y), timestamp)
            is PlatformEvent.FingerMoved ->
                moveFinger(event.id, screen.xOf(event.x), screen.yOf(event.y), event.dx * screen.scaleX, event.dy * screen.scaleY)
            is PlatformEvent.FingerUp -> liftFinger(event.id, screen.xOf(event.x), screen.yOf(event.y), cancelled = false)
            is PlatformEvent.FingerCancelled -> liftFinger(event.id, screen.xOf(event.x), screen.yOf(event.y), cancelled = true)
            is PlatformEvent.GamepadConnected -> connect(event.id, event.name)
            is PlatformEvent.GamepadDisconnected -> disconnect(event.id)
            is PlatformEvent.GamepadButtonDown -> pressGamepad(event.id, event.button)
            is PlatformEvent.GamepadButtonUp -> gamepadOrNull(event.id)?.release(event.button)
            is PlatformEvent.GamepadAxisMoved -> moveAxis(event.id, event.axis, event.value)
            PlatformEvent.WindowFocusLost -> releaseAll()
            PlatformEvent.Quit,
            PlatformEvent.WindowFocusGained,
            is PlatformEvent.WindowResized,
            is PlatformEvent.WindowDensityChanged,
            is PlatformEvent.WindowSafeAreaChanged -> {}
        }
    }

    private fun pressKey(scancode: Scancode, isRepeat: Boolean) {
        if (isRepeat) return
        keyboard.press(scancode)
        lastUsedDevice = InputDevice.KEYBOARD_MOUSE
    }

    private fun moveMouse(x: Float, y: Float, dx: Float, dy: Float) {
        if (touchSimulation == TouchSimulation.MOUSE) {
            // A pointer that hovers is no finger; one dragged with the button held is.
            moveFinger(SIMULATED_FINGER, x, y, dx, dy)
            return
        }
        mouse.move(x, y, dx, dy)
        events.publish(MouseMoved(x = x, y = y, dx = dx, dy = dy))
    }

    private fun pressMouse(button: MouseButton, x: Float, y: Float, clicks: Int, timestamp: Duration) {
        if (touchSimulation == TouchSimulation.MOUSE) {
            if (button == MouseButton.LEFT) touch(SIMULATED_FINGER, x, y, timestamp)
            return
        }
        emulated.notePress(button)
        mouse.moveTo(x, y)
        mouse.press(button)
        lastUsedDevice = InputDevice.KEYBOARD_MOUSE
        events.publish(MouseButtonPressed(button, x = x, y = y, clicks = clicks))
    }

    private fun releaseMouse(button: MouseButton, x: Float, y: Float) {
        if (touchSimulation == TouchSimulation.MOUSE) {
            if (button == MouseButton.LEFT) liftFinger(SIMULATED_FINGER, x, y, cancelled = false)
            return
        }
        mouse.moveTo(x, y)
        mouse.release(button)
        events.publish(MouseButtonReleased(button, x = x, y = y))
    }

    private fun scrollMouse(dx: Float, dy: Float) {
        // A phone has no wheel.
        if (touchSimulation == TouchSimulation.MOUSE) return
        mouse.scroll(dx, dy)
        lastUsedDevice = InputDevice.KEYBOARD_MOUSE
        events.publish(MouseWheelScrolled(dx = dx, dy = dy))
    }

    /**
     * Adds the finger [id] down at ([x], [y]), publishes [FingerPressed] and, when the emulation
     * takes it, makes it drive the mouse. The touch is ignored when it has no position, ten fingers
     * are down or [id] is down already.
     */
    private fun touch(id: FingerId, x: Float, y: Float, timestamp: Duration) {
        val finger = (if (x.isNaN() || y.isNaN()) null else touches.pressOrNull(id, x, y)) ?: return
        lastUsedDevice = InputDevice.TOUCH
        events.publish(FingerPressed(finger, x = x, y = y))
        // A finger the touch gamepad takes is on one of its controls, and never drives the mouse.
        finger.isOnTouchGamepad = touchGamepad.take(finger)
        val isMouseFree = mouseEmulation == MouseEmulation.FIRST_FINGER && emulated.driverOrNull == null
        if (isMouseFree && !finger.isOnTouchGamepad && keepsFromMouse?.invoke(finger) != true) {
            emulated.take(finger, timestamp)
        }
    }

    /**
     * Moves the finger [id], when it is down, to ([x], [y]), publishes [FingerMoved] and moves the
     * mouse with it when it drives the mouse.
     */
    private fun moveFinger(id: FingerId, x: Float, y: Float, dx: Float, dy: Float) {
        if (x.isNaN() || y.isNaN()) return
        val finger = touches.downOrNull(id) ?: return
        finger.move(x, y, dx, dy)
        events.publish(FingerMoved(finger, x = x, y = y, dx = dx, dy = dy))
        emulated.follow(finger, x, y)
    }

    private fun liftFinger(id: FingerId, x: Float, y: Float, cancelled: Boolean) {
        touches.downOrNull(id)?.let {
            // A lift with no position, from a window whose size is unknown, lifts the finger where it was.
            if (x.isNaN() || y.isNaN()) lift(it, it.x, it.y, cancelled) else lift(it, x, y, cancelled)
        }
    }

    /** Lifts [finger] at ([x], [y]), publishes [FingerReleased] and lets go of the mouse when the finger drives it. */
    private fun lift(finger: Finger, x: Float, y: Float, cancelled: Boolean) {
        touches.lift(finger, x, y, cancelled)
        events.publish(FingerReleased(finger, x = x, y = y, isCancelled = cancelled))
        emulated.release(finger, cancelled)
    }

    /** Releases every key and button, cancels every finger's touch and centers every gamepad axis, as the window loses focus. */
    private fun releaseAll() {
        keyboard.releaseAll()
        val fingers = touches.list
        for (i in 0 until fingers.size) {
            val finger = fingers[i]
            if (finger.isDown) lift(finger, finger.x, finger.y, cancelled = true)
        }
        emulated.resetClicks()
        mouse.releaseAll()
        for (i in 0 until connected.size) connected[i].releaseAll()
    }

    private fun connect(id: GamepadId, name: String) {
        if (gamepadOrNull(id) != null) return
        connected.add(Gamepad(id, name, deadZone, clock))
    }

    private fun disconnect(id: GamepadId) {
        val gamepad = gamepadOrNull(id) ?: return
        connected.remove(gamepad)
        gamepad.disconnect()
    }

    private fun pressGamepad(id: GamepadId, button: GamepadButton) {
        val gamepad = gamepadOrNull(id) ?: return
        gamepad.press(button)
        lastUsedDevice = InputDevice.GAMEPAD
    }

    private fun moveAxis(id: GamepadId, axis: GamepadAxis, value: Float) {
        val gamepad = gamepadOrNull(id) ?: return
        val wasPast = gamepad.isStickPastDeadZone(axis)
        gamepad.moveAxis(axis, value)
        if (!wasPast && gamepad.isStickPastDeadZone(axis)) lastUsedDevice = InputDevice.GAMEPAD
    }

    /**
     * Starts a fixed step: until [endFixedStep], "just pressed" and "just released" answer for the
     * changes made since the previous step instead of this frame's. The frame loop calls it before
     * each `Phase.FIXED_UPDATE` step's systems run.
     */
    internal fun beginFixedStep() = clock.beginFixedStep()

    /** Ends the fixed step [beginFixedStep] started, so the frame's edges answer again. */
    internal fun endFixedStep() = clock.endFixedStep()

    /**
     * Finishes the frame's update: publishes the mouse's vectors and computes its world position
     * and the fingers' through [camera], whose screen coordinates are the screen units the
     * positions are in.
     */
    internal fun endFrame(camera: Camera) {
        followScreen()
        touchGamepad.update(lastUsedDevice)
        mouse.endFrame(camera)
        touches.endFrame(camera)
    }

    /**
     * Converts the mouse's position and the position of every finger that is down or lifted in this
     * frame again when the screen mapping changed since the positions were converted, as a resize
     * does with a design size, so they keep pointing at the same place in the window without
     * waiting for the next motion. A finger that lifted in an earlier frame and is only listed until
     * a fixed step has seen the lift keeps the position and world position it lifted at, which
     * [Finger.endFrame] no longer computes for it either. Publishes no event and allocates nothing.
     */
    private fun followScreen() {
        if (screen.version == screenVersion) return
        screenVersion = screen.version
        val scaleX = screenScaleX
        val scaleY = screenScaleY
        val offsetX = screenOffsetX
        val offsetY = screenOffsetY
        screenScaleX = screen.scaleX
        screenScaleY = screen.scaleY
        screenOffsetX = screen.offsetX
        screenOffsetY = screen.offsetY
        // Converting there and back would round, so positions stay as they are when nothing moved.
        val isSameScale = scaleX == screenScaleX && scaleY == screenScaleY
        val isSameOffset = offsetX == screenOffsetX && offsetY == screenOffsetY
        if (isSameScale && isSameOffset) return
        if (mouse.hasPosition) {
            mouse.moveTo(screen.xOf((mouse.x - offsetX) / scaleX), screen.yOf((mouse.y - offsetY) / scaleY))
        }
        emulated.followScreen(scaleX, scaleY, offsetX, offsetY)
        val fingers = touches.list
        for (i in 0 until fingers.size) {
            val finger = fingers[i]
            // A finger that lifted in an earlier frame keeps the position and world position it lifted at.
            if (!finger.isLive) continue
            finger.moveTo(screen.xOf((finger.x - offsetX) / scaleX), screen.yOf((finger.y - offsetY) / scaleY))
        }
    }

    override fun toString(): String =
        "Input(keysDown=${keyboard.downCount}, mouseButtonsDown=${mouse.downCount}, gamepads=${connected.size}, " +
            "fingersDown=${touches.downCount})"

    private companion object {
        const val DEFAULT_DEAD_ZONE = 0.15f

        /** The id of the finger the mouse acts as; SDL never gives a finger id 0. */
        val SIMULATED_FINGER = FingerId(0u)
    }
}

/**
 * Names the kind of device the player used last, read through [Input.lastUsedDevice].
 */
public enum class InputDevice {
    /** The keyboard or a real mouse. */
    KEYBOARD_MOUSE,

    /** A gamepad. */
    GAMEPAD,

    /** A finger on a touch screen, or the mouse acting as one under [TouchSimulation.MOUSE]. */
    TOUCH,
}

/**
 * Returns the device [Input.lastUsedDevice] starts as: [InputDevice.TOUCH] on an iPhone or iPad,
 * whose player has a touch screen in hand, and when [touchSimulation] makes the mouse a finger, and
 * [InputDevice.KEYBOARD_MOUSE] elsewhere.
 */
@OptIn(ExperimentalNativeApi::class)
private fun startDeviceOf(touchSimulation: TouchSimulation): InputDevice =
    if (Platform.osFamily == OsFamily.IOS || touchSimulation == TouchSimulation.MOUSE) InputDevice.TOUCH else InputDevice.KEYBOARD_MOUSE
