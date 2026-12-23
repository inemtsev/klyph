package klyph.input

import klyph.app.HapticOutput
import klyph.app.Haptics
import klyph.app.HapticsStart
import klyph.app.PAD_TAP_STRENGTH
import klyph.app.tapOnPressesOf
import klyph.event.Events
import klyph.event.FingerMoved
import klyph.event.FingerPressed
import klyph.event.GamepadButtonPressed
import klyph.event.GamepadButtonReleased
import klyph.event.GamepadConnected
import klyph.event.GamepadDisconnected
import klyph.event.MouseButtonPressed
import klyph.math.Rect
import klyph.math.Vec2
import klyph.math.length
import klyph.platform.FingerId
import klyph.platform.GamepadAxis
import klyph.platform.GamepadButton
import klyph.platform.GamepadId
import klyph.platform.KeyCode
import klyph.platform.MouseButton
import klyph.platform.PlatformEvent
import klyph.platform.Scancode
import klyph.render.Camera
import klyph.render.ScreenMapping
import klyph.render.lookAt
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The touch gamepad fed by scripted fingers through the real [Input], as the frame loop feeds it:
 * its sticks and dead zone, its buttons' edges across fixed steps, two thumbs at once, a thumb that
 * slides off, cancels, and when it is shown. A window of 800 by 400 points, no insets, so the full
 * size layout puts the left stick's home at (88, 312), the right stick's at (532, 312), beside the
 * diamond whose SOUTH button is at (696, 346), and START at (756, 44).
 */
class TouchGamepadTest {
    private val events = Events()
    private val camera = Camera(zoom = 1f, viewportWidth = 800f, viewportHeight = 400f).apply { lookAt(400f, 200f) }
    private val screen = ScreenMapping().apply {
        update(pixelWidth = 800, pixelHeight = 400, pixelDensity = 1f, area = Rect(0f, 0f, 800f, 400f))
    }
    private var input = Input(events, touchSimulation = TouchSimulation.MOUSE, screen = screen)
    private val pad get() = input.touchGamepad

    private val twinSticks = touchGamepadSpecOf {
        leftStick()
        rightStick()
        button(GamepadButton.SOUTH, label = "JUMP")
        button(GamepadButton.START)
    }

    /** The top scene's declaration, handed to the pad at the start of every frame. */
    private var sceneSpec: TouchGamepadSpec? = null

    /** Runs one frame's input update with [platformEvents], as `FrameIntake` does. */
    private fun frame(vararg platformEvents: PlatformEvent) = frameOf(platformEvents)

    private fun frameOf(platformEvents: Array<out PlatformEvent>) {
        events.endFrame()
        input.beginFrame()
        pad.declare(sceneSpec, input.lastUsedDevice)
        for (event in platformEvents) input.handle(event)
        input.endFrame(camera)
    }

    /** Runs one fixed step and returns what [read] answers inside it. */
    private fun <T> step(read: () -> T): T {
        input.beginFixedStep()
        try {
            return read()
        } finally {
            input.endFixedStep()
        }
    }

    private fun down(id: Int, x: Float, y: Float) = PlatformEvent.FingerDown(FingerId(id.toULong()), x = x, y = y)

    private fun move(id: Int, x: Float, y: Float) = PlatformEvent.FingerMoved(FingerId(id.toULong()), x = x, y = y, dx = 0f, dy = 0f)

    private fun up(id: Int, x: Float, y: Float) = PlatformEvent.FingerUp(FingerId(id.toULong()), x = x, y = y)

    private fun cancel(id: Int, x: Float, y: Float) = PlatformEvent.FingerCancelled(FingerId(id.toULong()), x = x, y = y)

    private inline fun <reified T : Any> published(): List<T> {
        val list = mutableListOf<T>()
        events.forEach<T> { list += it }
        return list
    }

    /** Declares [spec] for the app and runs a frame, which shows it. Returns its gamepad. */
    private fun show(spec: TouchGamepadSpec = twinSticks): Gamepad {
        pad.appSpec = spec
        frame()
        return checkNotNull(pad.gamepadOrNull)
    }

    private fun assertNear(expected: Float, actual: Float, message: String? = null) =
        assertTrue(abs(expected - actual) < 1e-4f, "${message ?: ""} Expected $expected, was $actual.")

    @Test
    fun aDeclaredPadIsAGamepadInTheListWithItsOwnName() {
        assertTrue(input.gamepads.isEmpty())
        val gamepad = show()
        assertEquals(TouchGamepad.NAME, gamepad.name)
        assertTrue(gamepad.isConnected)
        assertSame(gamepad, input.gamepadOrNull(gamepad.id))
        val connections = published<GamepadConnected>().map { it.toString() }
        assertEquals(listOf(GamepadConnected(gamepad.id, TouchGamepad.NAME).toString()), connections)
        assertEquals(InputDevice.TOUCH, input.lastUsedDevice)
    }

    @Test
    fun theLayoutAtFullSizeSitsInTheCornersWithTheRightStickBesideTheDiamond() {
        show()
        val layout = pad.layout
        assertEquals(1f, layout.scale)
        assertFalse(layout.isStacked)
        assertEquals(88f, layout.leftStick.homeX)
        assertEquals(312f, layout.leftStick.homeY)
        assertEquals(64f, layout.leftStick.baseRadius)
        assertEquals(532f, layout.rightStick.homeX)
        assertEquals(312f, layout.rightStick.homeY)
        assertEquals(696f, layout.buttonX[0], "SOUTH is the bottom of the diamond.")
        assertEquals(346f, layout.buttonY[0])
        assertEquals(30f, layout.buttonRadius[0])
        assertEquals(38f, layout.buttonHitRadius[0])
        assertEquals(756f, layout.buttonX[1], "START is the small button at the top right.")
        assertEquals(44f, layout.buttonY[1])
        assertEquals(20f, layout.buttonRadius[1])
        assertEquals(30f, layout.buttonHitRadius[1])
    }

    @Test
    fun aThumbOnTheLeftHalfTakesTheLeftStickAndMovesItUpToItsTravel() {
        val gamepad = show()
        frame(down(1, 150f, 250f))
        val thumb = input.fingers.single()
        assertSame(thumb, pad.left.finger, "The stick jumps under the thumb.")
        assertEquals(150f, pad.left.baseX)
        assertEquals(250f, pad.left.baseY)
        assertEquals(Vec2.ZERO, gamepad.leftStick)
        assertNull(input.mouse.fingerOrNull, "A thumb on the stick does not drive the mouse.")
        assertFalse(input.mouse.isDown(MouseButton.LEFT))
        assertTrue(published<MouseButtonPressed>().isEmpty())
        assertEquals(1, published<FingerPressed>().size, "Its finger event is still published.")

        frame(move(1, 174f, 250f))
        assertNear(0.5f, gamepad.axis(GamepadAxis.LEFT_X), "Half the 48 point travel is half tilt.")
        assertNear(0f, gamepad.axis(GamepadAxis.LEFT_Y))
        assertNear((0.5f - 0.15f) / 0.85f, gamepad.leftStick.x, "The dead zone applies as for a controller.")
        assertEquals(1, published<FingerMoved>().size)

        frame(move(1, 300f, 330f))
        assertNear(150f / 170f, gamepad.axis(GamepadAxis.LEFT_X), "Past its travel the stick keeps the direction at full tilt.")
        assertNear(80f / 170f, gamepad.axis(GamepadAxis.LEFT_Y))
        assertNear(1f, gamepad.leftStick.length)
        assertNear(48f, Vec2(pad.left.knobX, pad.left.knobY).length, "The knob stops at the edge of its travel.")
        assertEquals(Vec2.ZERO, gamepad.rightStick)

        frame(up(1, 300f, 330f))
        assertNull(pad.left.finger, "The stick goes home.")
        assertEquals(0f, gamepad.axis(GamepadAxis.LEFT_X))
        assertEquals(Vec2.ZERO, gamepad.leftStick)
        assertEquals(InputDevice.TOUCH, input.lastUsedDevice, "Working the pad never switches the device to GAMEPAD.")
    }

    @Test
    fun aSmallPushStaysInsideTheDeadZone() {
        val gamepad = show()
        input.deadZone = 0.2f
        frame(down(1, 150f, 250f), move(1, 159f, 250f))
        assertNear(9f / 48f, gamepad.axis(GamepadAxis.LEFT_X))
        assertEquals(Vec2.ZERO, gamepad.leftStick, "0.19 is inside a dead zone of 0.2.")
        frame(move(1, 160f, 250f))
        assertTrue(gamepad.leftStick.x > 0f)
        assertEquals(InputDevice.TOUCH, input.lastUsedDevice)
    }

    @Test
    fun aThumbOnTheRightHalfTakesTheRightStickOutsideTheButtons() {
        val gamepad = show()
        frame(down(1, 500f, 150f), move(1, 500f, 102f))
        assertSame(input.fingers.single(), pad.right.finger)
        assertNear(-1f, gamepad.axis(GamepadAxis.RIGHT_Y), "Up is negative.")
        assertNear(-1f, gamepad.rightStick.y)
        assertEquals(Vec2.ZERO, gamepad.leftStick)
    }

    @Test
    fun twoThumbsWorkAStickAndAButtonAtOnceAndTwoSticksAtOnce() {
        val gamepad = show()
        frame(down(1, 120f, 300f), down(2, 700f, 340f))
        assertTrue(gamepad.isDown(GamepadButton.SOUTH))
        assertTrue(gamepad.isJustPressed(GamepadButton.SOUTH))
        assertEquals(1, published<GamepadButtonPressed>().size)
        frame(move(1, 168f, 300f))
        assertNear(1f, gamepad.leftStick.x)
        assertTrue(gamepad.isDown(GamepadButton.SOUTH), "The button stays down while the stick moves.")
        frame(up(2, 700f, 340f), down(3, 550f, 200f), move(3, 550f, 248f))
        assertTrue(gamepad.isJustReleased(GamepadButton.SOUTH))
        assertNear(1f, gamepad.leftStick.x)
        assertNear(1f, gamepad.rightStick.y, "The third finger took the right stick.")
        assertNull(input.mouse.fingerOrNull, "No thumb on a control drives the mouse.")
        assertEquals(3, input.fingers.size)
    }

    @Test
    fun aSecondFingerInATakenHalfIsTheGames() {
        show()
        frame(down(1, 120f, 300f), down(2, 200f, 150f))
        assertSame(input.fingers[0], pad.left.finger)
        assertSame(input.fingers[1], input.mouse.fingerOrNull, "A finger on no free control drives the mouse as before.")
        assertTrue(input.mouse.isJustPressed(MouseButton.LEFT))
    }

    @Test
    fun aFingerOutsideEveryControlDrivesTheMouse() {
        show(touchGamepadSpecOf { button(GamepadButton.SOUTH) })
        frame(down(1, 300f, 100f))
        assertSame(input.fingers.single(), input.mouse.fingerOrNull, "With no stick, the halves are the game's.")
        assertTrue(input.mouse.isJustPressed(MouseButton.LEFT))
        assertEquals(1, published<MouseButtonPressed>().size)
    }

    @Test
    fun aButtonIsReleasedWhenItsThumbSlidesOffAndNoneIsPressedBySlidingOn() {
        val gamepad = show()
        frame(down(1, 696f, 346f))
        assertTrue(gamepad.isDown(GamepadButton.SOUTH))
        frame(move(1, 720f, 360f))
        assertTrue(gamepad.isDown(GamepadButton.SOUTH), "Inside the 38 point hit circle the button stays down.")
        frame(move(1, 760f, 380f))
        assertFalse(gamepad.isDown(GamepadButton.SOUTH))
        assertTrue(gamepad.isJustReleased(GamepadButton.SOUTH))
        assertEquals(1, published<GamepadButtonReleased>().size)
        frame(move(1, 696f, 346f))
        assertFalse(gamepad.isDown(GamepadButton.SOUTH), "Sliding back on does not press it again.")
        frame(move(1, 756f, 44f))
        assertFalse(gamepad.isDown(GamepadButton.START), "Nor does sliding onto another button.")
        assertNull(input.mouse.fingerOrNull, "The finger stays away from the mouse until it lifts.")
        frame(up(1, 756f, 44f))
        assertTrue(published<GamepadButtonPressed>().isEmpty())
    }

    @Test
    fun aSecondFingerOnAHeldButtonPressesNothingAndStaysFromTheMouse() {
        val gamepad = show()
        frame(down(1, 696f, 346f))
        frame(down(2, 700f, 350f))
        assertTrue(published<GamepadButtonPressed>().isEmpty())
        assertNull(input.mouse.fingerOrNull)
        frame(up(2, 700f, 350f))
        assertTrue(gamepad.isDown(GamepadButton.SOUTH), "Only the finger that pressed it releases it.")
    }

    @Test
    fun aButtonPressReachesTheButtonsPressCallbackOnce() {
        show()
        var ticks = 0
        pad.onButtonPressed = { ticks++ }
        frame(down(1, 696f, 346f), down(2, 756f, 44f))
        frame(move(1, 700f, 346f))
        frame(down(3, 697f, 347f))
        assertEquals(2, ticks, "SOUTH and START went down once each.")
    }

    /** Wires the pad to haptics as the app does and returns them with every tap that reaches a motor. */
    private fun wireHaptics(): Pair<Haptics, List<String>> {
        val taps = mutableListOf<String>()
        val output = object : HapticOutput {
            override fun tapPhone(strength: Float) {
                taps += "phone $strength"
            }

            override fun rumbleGamepads(strength: Float) {
                taps += "pads $strength"
            }
        }
        val haptics = Haptics(output, HapticsStart.ENABLED) { input.lastUsedDevice }
        haptics.tapOnPressesOf(pad)
        return haptics to taps
    }

    @Test
    fun eachButtonPressTapsThePhoneLightlyAndSticksAndReleasesDoNot() {
        show()
        val (_, taps) = wireHaptics()
        frame(down(1, 150f, 250f), down(2, 550f, 150f))
        frame(move(1, 198f, 250f), move(2, 550f, 198f))
        assertEquals(emptyList(), taps, "Sticks give no tap.")
        frame(down(3, 696f, 346f))
        assertEquals(listOf("phone $PAD_TAP_STRENGTH"), taps)
        frame(down(4, 756f, 44f))
        assertEquals(List(2) { "phone $PAD_TAP_STRENGTH" }, taps)
        frame(up(1, 198f, 250f), up(2, 550f, 198f), up(3, 696f, 346f), up(4, 756f, 44f))
        assertEquals(2, taps.size, "A release gives no tap.")
    }

    @Test
    fun aButtonPressFollowsTheHapticsSwitchAsItIsAtThatMoment() {
        show()
        val (haptics, taps) = wireHaptics()
        haptics.isEnabled = false
        frame(down(1, 696f, 346f))
        frame(up(1, 696f, 346f))
        assertEquals(emptyList(), taps)
        haptics.isEnabled = true
        frame(down(2, 696f, 346f))
        assertEquals(listOf("phone $PAD_TAP_STRENGTH"), taps)
    }

    @Test
    fun aButtonPressAfterAKeyInTheSameFrameTapsThePhone() {
        show()
        val (_, taps) = wireHaptics()
        frame(PlatformEvent.KeyDown(KeyCode(0u), isRepeat = false, scancode = Scancode.A), down(1, 696f, 346f))
        assertEquals(listOf("phone $PAD_TAP_STRENGTH"), taps)
    }

    @Test
    fun theButtonsEdgesFollowFixedStepsExactlyAsARealPadsDo() {
        // Each frame: the change it brings, then how many fixed steps it runs.
        val script = listOf(
            "press" to 0, "" to 1, "" to 2, "release" to 0, "tap" to 0, "" to 1,
            "" to 1, "press" to 1, "release" to 0, "" to 0, "" to 1,
        )
        fun readings(drive: (String) -> Unit, gamepad: () -> Gamepad): List<String> {
            val lines = mutableListOf<String>()
            for ((change, steps) in script) {
                drive(change)
                val pad = gamepad()
                val button = GamepadButton.SOUTH
                lines += "frame ${pad.isDown(button)} ${pad.isJustPressed(button)} ${pad.isJustReleased(button)}"
                repeat(steps) { lines += step { "step ${pad.isDown(button)} ${pad.isJustPressed(button)} ${pad.isJustReleased(button)}" } }
            }
            return lines
        }
        show()
        var finger = 0
        val touch = readings(
            drive = { change ->
                when (change) {
                    "press" -> frame(down(++finger, 696f, 346f))
                    "release" -> frame(up(finger, 696f, 346f))
                    "tap" -> frame(down(++finger, 696f, 346f), up(finger, 696f, 346f))
                    else -> frame()
                }
            },
            gamepad = { input.gamepads.single() },
        )

        input = Input(events, screen = screen)
        val id = GamepadId(7u)
        frame(PlatformEvent.GamepadConnected(id, "Controller"))
        val real = readings(
            drive = { change ->
                when (change) {
                    "press" -> frame(PlatformEvent.GamepadButtonDown(id, GamepadButton.SOUTH))
                    "release" -> frame(PlatformEvent.GamepadButtonUp(id, GamepadButton.SOUTH))
                    "tap" -> frame(
                        PlatformEvent.GamepadButtonDown(id, GamepadButton.SOUTH),
                        PlatformEvent.GamepadButtonUp(id, GamepadButton.SOUTH),
                    )
                    else -> frame()
                }
            },
            gamepad = { input.gamepads.single() },
        )
        assertEquals(real, touch)
        // The press of the first frame, which ran no step, is seen by the next frame's step and no other.
        assertEquals(listOf("frame true true false", "frame true false false", "step true true false"), touch.take(3))
    }

    @Test
    fun aCancelledThumbReleasesWhatItHeldAndTheStickGoesHome() {
        val gamepad = show()
        frame(down(1, 150f, 250f), move(1, 198f, 250f), down(2, 696f, 346f))
        assertNear(1f, gamepad.leftStick.x)
        frame(cancel(1, 198f, 250f), cancel(2, 696f, 346f))
        assertNull(pad.left.finger)
        assertEquals(Vec2.ZERO, gamepad.leftStick)
        assertFalse(gamepad.isDown(GamepadButton.SOUTH))
        assertTrue(gamepad.isJustReleased(GamepadButton.SOUTH))
        assertEquals(1, published<GamepadButtonReleased>().size)
    }

    @Test
    fun aFocusLossReleasesEverythingAsForARealPad() {
        val gamepad = show()
        frame(down(1, 150f, 250f), move(1, 198f, 250f), down(2, 696f, 346f))
        frame(PlatformEvent.WindowFocusLost)
        assertTrue(input.fingers.all { it.isCancelled })
        assertEquals(Vec2.ZERO, gamepad.leftStick)
        assertFalse(gamepad.isDown(GamepadButton.SOUTH))
        assertTrue(gamepad.isJustReleased(GamepadButton.SOUTH))
        assertNull(pad.left.finger)
        assertFalse(pad.isHeld(0))
        assertTrue(input.gamepads.contains(gamepad), "Losing focus hides nothing.")
    }

    @Test
    fun aKeyPressHidesThePadAndReleasesItsControlsAndAFingerBringsItBack() {
        val first = show()
        frame(down(1, 150f, 250f), move(1, 198f, 250f), down(2, 696f, 346f))
        frame(PlatformEvent.KeyDown(KeyCode.A, isRepeat = false, scancode = Scancode.A))
        assertEquals(InputDevice.KEYBOARD_MOUSE, input.lastUsedDevice)
        assertTrue(input.gamepads.isEmpty())
        assertFalse(first.isConnected)
        assertFalse(pad.isShown)
        assertEquals(listOf("GamepadDisconnected(id=${first.id})"), published<GamepadDisconnected>().map { it.toString() })
        assertEquals(1, published<GamepadButtonReleased>().size, "The held button is released first.")
        assertNull(pad.left.finger)

        // The finger that brings the pad back is the game's: the player could not see the pad.
        frame(down(3, 150f, 250f))
        val second = input.gamepads.single()
        assertNotEquals(first.id, second.id, "Shown again, the pad is a new gamepad with a new id.")
        assertNull(pad.left.finger)
        assertSame(input.fingers.last(), input.mouse.fingerOrNull)
        assertEquals(1, published<GamepadConnected>().size)
        frame(down(4, 160f, 250f))
        assertSame(input.fingers.last(), pad.left.finger, "The next finger works the pad.")
    }

    @Test
    fun theShownPadIsFirstInTheListAheadOfAController() {
        val id = GamepadId(3u)
        frame(PlatformEvent.GamepadConnected(id, "Controller"))
        val gamepad = show()
        assertEquals(listOf(TouchGamepad.NAME, "Controller"), input.gamepads.map { it.name })
        assertSame(gamepad, input.gamepads.first(), "Code that reads the first pad reads the one in use.")
        frame(down(1, 150f, 250f), move(1, 198f, 250f))
        frame()
        assertNear(1f, input.gamepads.firstOrNull()!!.leftStick.x)
    }

    @Test
    fun aControllerThatConnectsLeavesThePadAndOneThatIsUsedHidesItUntilTheNextTouch() {
        val first = show()
        frame(down(1, 150f, 250f), move(1, 198f, 250f))
        val id = GamepadId(3u)
        frame(PlatformEvent.GamepadConnected(id, "Controller"))
        assertEquals(InputDevice.TOUCH, input.lastUsedDevice, "A connection is no input.")
        assertTrue(first.isConnected, "A controller switched on mid-play takes nothing from under the thumbs.")
        assertNear(1f, first.leftStick.x)

        frame(PlatformEvent.GamepadButtonDown(id, GamepadButton.SOUTH))
        assertEquals(InputDevice.GAMEPAD, input.lastUsedDevice)
        assertEquals(listOf(id), input.gamepads.map { it.id }, "Used, the controller hides the pad.")
        assertFalse(first.isConnected)

        // The finger that brings the pad back is the game's.
        frame(down(2, 150f, 250f))
        val second = input.gamepads.first()
        assertEquals(TouchGamepad.NAME, second.name)
        assertNull(pad.left.finger)
        assertSame(input.fingers.last(), input.mouse.fingerOrNull)
    }

    @Test
    fun aThumbThatLandsOnAButtonAsAnotherLiftsFromItInOneFramePressesIt() {
        val gamepad = show()
        frame(down(1, 696f, 346f))
        frame()
        assertTrue(step { gamepad.isJustPressed(GamepadButton.SOUTH) })
        frame(up(1, 696f, 346f), down(2, 700f, 350f))
        assertTrue(gamepad.isDown(GamepadButton.SOUTH), "The new thumb holds it.")
        assertTrue(gamepad.isJustReleased(GamepadButton.SOUTH), "The frame sees the release.")
        assertTrue(gamepad.isJustPressed(GamepadButton.SOUTH), "And the press.")
        val isSeenByStep = step { gamepad.isJustPressed(GamepadButton.SOUTH) && gamepad.isJustReleased(GamepadButton.SOUTH) }
        assertTrue(isSeenByStep, "So does the next step.")
        assertEquals(1, published<GamepadButtonPressed>().size)
        assertEquals(1, published<GamepadButtonReleased>().size)
        assertNull(input.mouse.fingerOrNull, "Neither thumb drives the mouse.")
        frame(up(2, 700f, 350f))
        assertFalse(gamepad.isDown(GamepadButton.SOUTH))
    }

    @Test
    fun aThumbThatLandsOnAButtonAsAnotherSlidesOffItInOneFramePressesIt() {
        val gamepad = show()
        frame(down(1, 696f, 346f))
        frame(move(1, 760f, 380f), down(2, 700f, 350f))
        val (first, second) = input.fingers
        assertTrue(first.isDown, "The first thumb is off the button but still down.")
        assertTrue(second.isDown)
        assertTrue(gamepad.isDown(GamepadButton.SOUTH), "The new thumb holds it.")
        assertTrue(gamepad.isJustReleased(GamepadButton.SOUTH), "The frame sees the release.")
        assertTrue(gamepad.isJustPressed(GamepadButton.SOUTH), "And the press.")
        assertEquals(1, published<GamepadButtonReleased>().size)
        assertEquals(1, published<GamepadButtonPressed>().size)
        assertNull(input.mouse.fingerOrNull, "Neither thumb drives the mouse.")
        frame(up(1, 760f, 380f))
        assertTrue(gamepad.isDown(GamepadButton.SOUTH), "The first thumb's lift is none of the button's.")
        frame(up(2, 700f, 350f))
        assertFalse(gamepad.isDown(GamepadButton.SOUTH))
        assertEquals(1, published<GamepadButtonReleased>().size)
    }

    @Test
    fun aThumbThatLandsOnAStickAsAnotherLiftsFromItInOneFrameTakesIt() {
        val gamepad = show()
        frame(down(1, 150f, 250f), move(1, 198f, 250f))
        assertNear(1f, gamepad.leftStick.x)
        frame(up(1, 198f, 250f), down(2, 200f, 200f))
        val second = input.fingers.last()
        assertSame(second, pad.left.finger)
        assertNull(input.mouse.fingerOrNull, "The new thumb never drives the mouse.")
        assertEquals(Vec2.ZERO, gamepad.leftStick, "The stick starts again under the new thumb.")
        frame(move(2, 200f, 152f))
        assertNear(-1f, gamepad.leftStick.y)
    }

    @Test
    fun aStickThatLandsAtTheEdgeKeepsItsWholeRingOnScreen() {
        val gamepad = show()
        frame(down(1, 5f, 395f))
        assertEquals(64f, pad.left.baseX, "Moved in until the 64 point ring is on screen.")
        assertEquals(400f - 64f, pad.left.baseY)
        assertTrue(gamepad.leftStick.x < -0.6f && gamepad.leftStick.y > 0.6f, "The thumb tilts it toward the corner: ${gamepad.leftStick}.")
        frame(move(1, 64f + 48f, 336f))
        assertNear(1f, gamepad.leftStick.x, "Full tilt the other way is in reach.")
    }

    @Test
    fun aDesktopRunNeverShowsThePad() {
        input = Input(events, screen = screen)
        pad.appSpec = twinSticks
        repeat(3) {
            frame(
                PlatformEvent.MouseButtonDown(MouseButton.LEFT, 100f, 300f, clicks = 1),
                PlatformEvent.MouseButtonUp(MouseButton.LEFT, 100f, 300f),
            )
        }
        assertTrue(input.gamepads.isEmpty())
        assertFalse(pad.isShown)
    }

    @Test
    fun noDeclarationNoPad() {
        frame(down(1, 150f, 250f))
        assertTrue(input.gamepads.isEmpty())
        assertSame(input.fingers.single(), input.mouse.fingerOrNull)
    }

    @Test
    fun theTopScenesDeclarationWinsAndAChangeReleasesWhatWasHeld() {
        val app = touchGamepadSpecOf { button(GamepadButton.START) }
        val scene = touchGamepadSpecOf {
            leftStick()
            button(GamepadButton.SOUTH)
        }
        pad.appSpec = app
        sceneSpec = scene
        frame()
        val gamepad = input.gamepads.single()
        assertSame(scene, pad.spec)
        frame(down(1, 150f, 250f), move(1, 198f, 250f), down(2, 696f, 346f))
        assertNear(1f, gamepad.leftStick.x)
        assertTrue(gamepad.isDown(GamepadButton.SOUTH))

        // A scene without a declaration is pushed: the app's applies, and what the scene's held is released.
        sceneSpec = null
        frame()
        assertSame(app, pad.spec)
        assertSame(gamepad, input.gamepads.single(), "The pad stays connected across the change.")
        assertEquals(Vec2.ZERO, gamepad.leftStick)
        assertTrue(gamepad.isJustReleased(GamepadButton.SOUTH))
        frame(move(1, 150f, 250f), up(2, 696f, 346f))
        assertTrue(published<GamepadButtonReleased>().isEmpty(), "The fingers that held the old controls hold nothing.")
        frame(down(3, 756f, 44f))
        assertTrue(gamepad.isJustPressed(GamepadButton.START))
        frame(down(4, 696f, 346f))
        assertFalse(gamepad.isDown(GamepadButton.SOUTH), "The app's pad has no SOUTH.")
    }

    @Test
    fun aSceneDeclarationLeftForASceneWithNoneAndAnAppWithNoneShowsNoPad() {
        sceneSpec = twinSticks
        frame()
        val gamepad = input.gamepads.single()
        frame(down(1, 696f, 346f))
        sceneSpec = null
        frame()
        assertTrue(input.gamepads.isEmpty())
        assertFalse(gamepad.isConnected)
        assertEquals(1, published<GamepadButtonReleased>().size)
    }

    @Test
    fun theDeclarationRejectsWhatHasNoPlace() {
        val error = assertFailsWith<IllegalArgumentException> { touchGamepadSpecOf { button(GamepadButton.DPAD_UP) } }
        assertEquals(
            "Button DPAD_UP has no place on a touch gamepad; use SOUTH, EAST, WEST, NORTH, START, BACK, LEFT_SHOULDER or RIGHT_SHOULDER.",
            error.message,
        )
        assertFailsWith<IllegalArgumentException> { touchGamepadSpecOf { } }
        assertFailsWith<IllegalArgumentException> {
            touchGamepadSpecOf {
                leftStick()
                leftStick()
            }
        }
        assertFailsWith<IllegalArgumentException> {
            touchGamepadSpecOf {
                button(GamepadButton.SOUTH)
                button(GamepadButton.SOUTH, label = "A")
            }
        }
        assertFailsWith<IllegalArgumentException> { touchGamepadSpecOf { button(GamepadButton.SOUTH, label = " ") } }
    }

    @Test
    fun aShownPadWithMovingThumbsAllocatesNothing() {
        input = Input(events, touchSimulation = TouchSimulation.MOUSE, mouseEmulation = MouseEmulation.NONE, screen = screen)
        val gamepad = show()
        frame(down(1, 150f, 250f), down(2, 550f, 150f), down(3, 696f, 346f))
        val frames = 2_000
        val there = arrayOf<PlatformEvent>(move(1, 170f, 260f), move(2, 530f, 170f), move(3, 700f, 350f))
        val back = arrayOf<PlatformEvent>(move(1, 150f, 250f), move(2, 550f, 150f), move(3, 696f, 346f))
        var sum = 0f
        fun moving() {
            repeat(frames) { index ->
                frameOf(if (index % 2 == 0) there else back)
                sum += gamepad.axis(GamepadAxis.LEFT_X) + gamepad.axis(GamepadAxis.RIGHT_Y)
                if (gamepad.isDown(GamepadButton.SOUTH)) sum += 1f
            }
        }
        val finger = input.fingers[0]
        fun publishing() {
            repeat(frames) {
                events.endFrame()
                repeat(3) { events.publish(klyph.event.FingerMoved(finger, x = 1f, y = 1f, dx = 0f, dy = 0f)) }
            }
        }
        moving()
        publishing()
        val eventCount = allocationsOf { publishing() }
        val count = allocationsOf { moving() } - eventCount
        assertEquals(0L, count, "$frames frames with three thumbs moving made $count objects beyond their finger events.")
        assertNotNull(sum)
    }
}
