package klyph.input

import klyph.event.Events
import klyph.math.Rect
import klyph.platform.GamepadButton
import klyph.render.Camera
import klyph.render.DesignSize
import klyph.render.ScreenMapping
import kotlin.test.assertTrue

/** What [TouchGamepadLayoutTest] and `TouchGamepadLayoutAllocationTest` share: a declaration and a way to lay it out. */
open class TouchGamepadLayoutHarness {
    internal val full = touchGamepadSpecOf {
        leftStick()
        rightStick()
        button(GamepadButton.SOUTH, label = "A")
        button(GamepadButton.EAST, label = "B")
        button(GamepadButton.WEST, label = "X")
        button(GamepadButton.NORTH, label = "Y")
        button(GamepadButton.START)
        button(GamepadButton.BACK)
        button(GamepadButton.LEFT_SHOULDER, label = "L")
        button(GamepadButton.RIGHT_SHOULDER, label = "R")
    }

    /** The same phone turned, the camera housing on the left, so the safe area is uneven: 59 points left, 47 right, 21 at the bottom. */
    internal val landscapeArea = Rect(59f, 0f, 738f, 369f)

    internal fun mapping(width: Int, height: Int, area: Rect, design: DesignSize? = null, density: Float = 3f) =
        ScreenMapping(design).apply {
            update(pixelWidth = (width * density).toInt(), pixelHeight = (height * density).toInt(), pixelDensity = density, area = area)
        }

    /** Returns a touch gamepad over [screen] declaring [spec], shown and laid out as after a frame on a phone. */
    internal fun shown(screen: ScreenMapping, spec: TouchGamepadSpec = full): Input {
        val input = Input(Events(), touchSimulation = TouchSimulation.MOUSE, screen = screen)
        input.touchGamepad.appSpec = spec
        input.beginFrame()
        input.endFrame(Camera(viewportWidth = 100f, viewportHeight = 100f))
        assertTrue(input.touchGamepad.isShown)
        return input
    }
}
