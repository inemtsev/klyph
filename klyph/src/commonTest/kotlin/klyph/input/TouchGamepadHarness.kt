package klyph.input

import klyph.event.Events
import klyph.math.Rect
import klyph.platform.FingerId
import klyph.platform.GamepadButton
import klyph.platform.PlatformEvent
import klyph.render.Camera
import klyph.render.ScreenMapping
import klyph.render.lookAt

/** What [TouchGamepadTest] and `TouchGamepadAllocationTest` share: the input they feed and the calls that feed it. */
open class TouchGamepadHarness {
    internal val events = Events()
    internal val camera = Camera(zoom = 1f, viewportWidth = 800f, viewportHeight = 400f).apply { lookAt(400f, 200f) }
    internal val screen = ScreenMapping().apply {
        update(pixelWidth = 800, pixelHeight = 400, pixelDensity = 1f, area = Rect(0f, 0f, 800f, 400f))
    }
    internal var input = Input(events, touchSimulation = TouchSimulation.MOUSE, screen = screen)
    internal val pad get() = input.touchGamepad

    internal val twinSticks = touchGamepadSpecOf {
        leftStick()
        rightStick()
        button(GamepadButton.SOUTH, label = "JUMP")
        button(GamepadButton.START)
    }

    /** The top scene's declaration, handed to the pad at the start of every frame. */
    internal var sceneSpec: TouchGamepadSpec? = null

    /** Runs one frame's input update with [platformEvents], as `FrameIntake` does. */
    internal fun frame(vararg platformEvents: PlatformEvent) = frameOf(platformEvents)

    internal fun frameOf(platformEvents: Array<out PlatformEvent>) {
        events.endFrame()
        input.beginFrame()
        pad.declare(sceneSpec, input.lastUsedDevice)
        for (event in platformEvents) input.handle(event)
        input.endFrame(camera)
    }

    internal fun down(id: Int, x: Float, y: Float) = PlatformEvent.FingerDown(FingerId(id.toULong()), x = x, y = y)

    internal fun move(id: Int, x: Float, y: Float) = PlatformEvent.FingerMoved(FingerId(id.toULong()), x = x, y = y, dx = 0f, dy = 0f)

    /** Declares [spec] for the app and runs a frame, which shows it. Returns its gamepad. */
    internal fun show(spec: TouchGamepadSpec = twinSticks): Gamepad {
        pad.appSpec = spec
        frame()
        return checkNotNull(pad.gamepadOrNull)
    }
}
