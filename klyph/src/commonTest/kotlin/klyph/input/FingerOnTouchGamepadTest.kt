package klyph.input

import klyph.math.Rect
import klyph.platform.FingerId
import klyph.platform.GamepadButton
import klyph.platform.KeyCode
import klyph.platform.PlatformEvent
import klyph.platform.Scancode
import klyph.render.Camera
import klyph.render.ScreenMapping
import klyph.render.lookAt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * [Finger.isOnTouchGamepad], read from fingers scripted through the real [Input] on a window of 800
 * by 400 points, as [TouchGamepadTest] has it: SOUTH is at (696, 346), and the left stick takes a
 * finger in the left half and the right stick one in the right half.
 */
class FingerOnTouchGamepadTest {
    private val camera = Camera(zoom = 1f, viewportWidth = 800f, viewportHeight = 400f).apply { lookAt(400f, 200f) }
    private val screen = ScreenMapping().apply {
        update(pixelWidth = 800, pixelHeight = 400, pixelDensity = 1f, area = Rect(0f, 0f, 800f, 400f))
    }
    private var input = Input(touchSimulation = TouchSimulation.MOUSE, screen = screen)
    private val pad get() = input.touchGamepad

    private val southOnly = touchGamepadSpecOf { button(GamepadButton.SOUTH) }
    private val sticksAndSouth = touchGamepadSpecOf {
        leftStick()
        rightStick()
        button(GamepadButton.SOUTH)
    }

    /** The top scene's declaration, handed to the pad at the start of every frame. */
    private var sceneSpec: TouchGamepadSpec? = null

    /** Runs one frame's input update with [platformEvents], as `FrameIntake` does. */
    private fun frame(vararg platformEvents: PlatformEvent) {
        input.beginFrame()
        pad.declare(sceneSpec, input.lastUsedDevice)
        for (event in platformEvents) input.handle(event)
        input.endFrame(camera)
    }

    /** Declares [spec] for the app and runs a frame, which shows it. */
    private fun show(spec: TouchGamepadSpec) {
        pad.appSpec = spec
        frame()
    }

    private fun down(id: Int, x: Float, y: Float) = PlatformEvent.FingerDown(FingerId(id.toULong()), x = x, y = y)

    private fun move(id: Int, x: Float, y: Float) = PlatformEvent.FingerMoved(FingerId(id.toULong()), x = x, y = y, dx = 0f, dy = 0f)

    private fun up(id: Int, x: Float, y: Float) = PlatformEvent.FingerUp(FingerId(id.toULong()), x = x, y = y)

    private fun pressKey() = PlatformEvent.KeyDown(KeyCode.A, isRepeat = false, scancode = Scancode.A)

    private fun onPad(): List<Boolean> = input.fingers.map { it.isOnTouchGamepad }

    @Test
    fun aFingerOnAButtonIsOnTheTouchGamepadFromTouchToAfterItsLift() {
        show(southOnly)
        frame(down(1, 696f, 346f))
        val finger = input.fingers.single()
        assertTrue(finger.isOnTouchGamepad)
        frame(move(1, 300f, 100f))
        assertTrue(finger.isOnTouchGamepad, "Slid off the button, it is still the pad's finger.")
        frame(up(1, 300f, 100f))
        assertSame(finger, input.fingers.single(), "No step has seen the lift, so it is still listed.")
        assertFalse(finger.isDown)
        assertTrue(finger.isOnTouchGamepad)
    }

    @Test
    fun aFingerThatTakesAStickIsOnTheTouchGamepad() {
        show(sticksAndSouth)
        frame(down(1, 150f, 250f), down(2, 500f, 150f))
        assertEquals(listOf(true, true), onPad())
    }

    @Test
    fun aFingerOutsideEveryControlIsNotOnTheTouchGamepadEvenAfterItSlidesOntoAButton() {
        show(southOnly)
        frame(down(1, 300f, 100f))
        frame(move(1, 696f, 346f))
        assertEquals(listOf(false), onPad())
        frame(down(2, 696f, 346f))
        assertEquals(listOf(false, true), onPad(), "One that lands on the button is.")
    }

    @Test
    fun ofTwoFingersAtOnceOnlyTheOneOnTheTouchGamepadIsOnIt() {
        show(southOnly)
        frame(down(1, 696f, 346f), down(2, 300f, 100f))
        assertEquals(listOf(true, false), onPad())
    }

    @Test
    fun aSecondFingerOnAHeldButtonIsOnTheTouchGamepad() {
        show(southOnly)
        frame(down(1, 696f, 346f), down(2, 700f, 350f))
        assertEquals(listOf(true, true), onPad())
    }

    @Test
    fun aFingerStaysOnTheTouchGamepadWhenThePadIsReplacedOrHidden() {
        show(southOnly)
        frame(down(1, 696f, 346f))
        sceneSpec = touchGamepadSpecOf { button(GamepadButton.START) }
        frame()
        assertEquals(listOf(true), onPad())
        frame(pressKey())
        assertFalse(pad.isShown)
        assertEquals(listOf(true), onPad())
    }

    @Test
    fun withNoPadDeclaredNoFingerIsOnTheTouchGamepad() {
        frame(down(1, 696f, 346f), down(2, 150f, 250f))
        assertEquals(listOf(false, false), onPad())
        show(sticksAndSouth)
        frame(down(3, 696f, 346f))
        assertEquals(listOf(false, false, true), onPad(), "Declaring a pad changes no finger down.")
    }

    @Test
    fun aFingerOnAPadNotShownIsNotOnTheTouchGamepad() {
        input = Input(screen = screen)
        pad.appSpec = sticksAndSouth
        // An iPhone or iPad starts on touch, so a key is pressed to leave it there too.
        frame(pressKey())
        assertFalse(pad.isShown, "Touch is not what the player last used.")
        // The finger that brings the pad up is the game's, though it lands where SOUTH will be.
        frame(down(1, 696f, 346f))
        assertTrue(pad.isShown)
        assertEquals(listOf(false), onPad())
        frame(down(2, 696f, 346f))
        assertEquals(listOf(false, true), onPad())
    }
}
