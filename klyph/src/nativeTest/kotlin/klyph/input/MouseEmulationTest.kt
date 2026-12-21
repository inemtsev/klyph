package klyph.input

import klyph.event.Events
import klyph.event.FingerMoved
import klyph.event.FingerPressed
import klyph.event.FingerReleased
import klyph.event.MouseButtonPressed
import klyph.event.MouseButtonReleased
import klyph.event.MouseMoved
import klyph.event.MouseWheelScrolled
import klyph.math.Vec2
import klyph.platform.FingerId
import klyph.platform.MouseButton
import klyph.platform.PlatformEvent
import klyph.render.Camera
import klyph.render.ScreenMapping
import klyph.render.update
import klyph.render.lookAt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * The mouse a finger drives, as SDL drove it before klyph did, and the mouse acting as a finger,
 * driven as the frame loop drives [Input].
 */
class MouseEmulationTest {
    private val events = Events()
    private val camera = Camera(zoom = 1f, viewportWidth = 800f, viewportHeight = 600f).apply { lookAt(400f, 300f) }
    /** The window, 800 by 600 points at density 1, mapped onto screen units that are points. */
    private val screen = ScreenMapping().apply { update(pixelWidth = 800, pixelHeight = 600, pixelDensity = 1f) }
    private var input = Input(events, screen = screen)

    /** The platform's clock for the events of the next [frame], which counts the clicks of the mouse a finger drives. */
    private var now = Duration.ZERO

    /** Runs one frame's input update with [platformEvents], dropping the last frame's events first, as `FrameIntake` does. */
    private fun frame(vararg platformEvents: PlatformEvent) = frameOf(platformEvents)

    /** Runs one frame as [frame] does, with an array made beforehand, so the call makes no object. */
    private fun frameOf(platformEvents: Array<out PlatformEvent>) {
        events.endFrame()
        input.beginFrame()
        for (event in platformEvents) input.handle(event, now)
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

    private fun move(id: Int, x: Float, y: Float, dx: Float, dy: Float) =
        PlatformEvent.FingerMoved(FingerId(id.toULong()), x = x, y = y, dx = dx, dy = dy)

    private fun up(id: Int, x: Float, y: Float) = PlatformEvent.FingerUp(FingerId(id.toULong()), x = x, y = y)

    private fun cancel(id: Int, x: Float, y: Float) = PlatformEvent.FingerCancelled(FingerId(id.toULong()), x = x, y = y)

    private inline fun <reified T : Any> published(): List<T> {
        val list = mutableListOf<T>()
        events.forEach<T> { list += it }
        return list
    }

    @Test
    fun theFirstFingerDrivesTheMouseAndNoneTakesOver() {
        val mouse = input.mouse
        frame(down(1, 100f, 100f))
        val first = input.fingers.single()
        assertSame(first, mouse.fingerOrNull)
        assertTrue(mouse.isDown(MouseButton.LEFT))
        assertTrue(mouse.isJustPressed(MouseButton.LEFT))
        assertEquals(Vec2(100f, 100f), mouse.position)
        assertEquals(Vec2.ZERO, mouse.delta, "The touch places the mouse without moving it.")
        assertEquals(listOf(MouseMoved(x = 100f, y = 100f, dx = 0f, dy = 0f)), published<MouseMoved>())
        assertEquals(listOf(MouseButtonPressed(MouseButton.LEFT, x = 100f, y = 100f, clicks = 1)), published<MouseButtonPressed>())

        frame(move(1, 110f, 100f, 10f, 0f), down(2, 400f, 400f), move(2, 410f, 400f, 10f, 0f))
        assertEquals(Vec2(110f, 100f), mouse.position, "Only the first finger moves the mouse.")
        assertEquals(Vec2(10f, 0f), mouse.delta)
        assertEquals(listOf(MouseMoved(x = 110f, y = 100f, dx = 10f, dy = 0f)), published<MouseMoved>())
        assertTrue(published<MouseButtonPressed>().isEmpty())

        frame(up(1, 110f, 100f))
        assertFalse(mouse.isDown(MouseButton.LEFT))
        assertTrue(mouse.isJustReleased(MouseButton.LEFT))
        assertSame(first, mouse.fingerOrNull, "The release frame still names the finger.")
        assertEquals(listOf(MouseButtonReleased(MouseButton.LEFT, x = 110f, y = 100f)), published<MouseButtonReleased>())
        step { }

        frame(move(2, 420f, 400f, 10f, 0f))
        assertEquals(Vec2(110f, 100f), mouse.position, "The finger still down does not take over; the mouse keeps its last position.")
        assertFalse(mouse.isDown(MouseButton.LEFT))
        assertNull(mouse.fingerOrNull)

        frame(down(3, 600f, 50f))
        val third = input.fingers.last()
        assertSame(third, mouse.fingerOrNull, "The next finger that touches drives the mouse.")
        assertEquals(Vec2(600f, 50f), mouse.position)
        assertTrue(mouse.isJustPressed(MouseButton.LEFT))
    }

    @Test
    fun noEmulationLeavesTheMouseAlone() {
        input = Input(events, mouseEmulation = MouseEmulation.NONE, screen = screen)
        frame(down(1, 100f, 100f), move(1, 120f, 100f, 20f, 0f))
        assertEquals(1, input.fingers.size)
        assertNull(input.mouse.fingerOrNull)
        assertFalse(input.mouse.isDown(MouseButton.LEFT))
        assertEquals(Vec2.ZERO, input.mouse.position)
        assertTrue(published<MouseButtonPressed>().isEmpty())
        assertTrue(published<MouseMoved>().isEmpty())
    }

    @Test
    fun aChangeOfEmulationAppliesFromTheNextTouch() {
        frame(down(1, 100f, 100f))
        input.mouseEmulation = MouseEmulation.NONE
        frame(move(1, 120f, 100f, 20f, 0f))
        assertEquals(Vec2(120f, 100f), input.mouse.position, "The finger that drives the mouse keeps driving it until it lifts.")
        val first = input.fingers.first()
        frame(up(1, 120f, 100f), down(2, 300f, 300f))
        assertSame(first, input.mouse.fingerOrNull, "The lifted finger is still named; the new one does not drive the mouse.")
        assertFalse(input.mouse.isDown(MouseButton.LEFT))
        input.mouseEmulation = MouseEmulation.FIRST_FINGER
        frame(down(3, 500f, 500f))
        assertSame(input.fingers.last(), input.mouse.fingerOrNull)
    }

    @Test
    fun aFingerKeptFromTheMouseNeverDrivesItAndTheNextFreeFingerDoes() {
        val asked = mutableListOf<Finger>()
        // As an on-screen gamepad would: fingers that land in the left quarter are its own.
        input.keepsFromMouse = { finger ->
            asked += finger
            finger.position.x < 200f
        }
        frame(down(1, 50f, 500f))
        val kept = input.fingers.single()
        assertSame(kept, asked.single(), "The seam sees the finger as it touches, with its position.")
        assertNull(input.mouse.fingerOrNull)
        assertFalse(input.mouse.isDown(MouseButton.LEFT))
        frame(move(1, 80f, 480f, 30f, -20f))
        assertEquals(Vec2.ZERO, input.mouse.position, "A kept finger never moves the mouse.")
        assertTrue(published<MouseMoved>().isEmpty())

        frame(down(2, 600f, 300f))
        val free = input.fingers.last()
        assertSame(free, input.mouse.fingerOrNull)
        assertTrue(input.mouse.isJustPressed(MouseButton.LEFT))
        frame(up(1, 80f, 480f))
        assertTrue(input.mouse.isDown(MouseButton.LEFT), "The kept finger's lift does not release the mouse.")
        assertTrue(published<MouseButtonReleased>().isEmpty())
        assertTrue(kept.isJustReleased)
    }

    @Test
    fun aTouchThatTakesTheMouseMovesItAndPressesAndTheLiftReleasesWhereItIs() {
        // The bus keeps order within one event class only, so a game cannot see the order across them.
        frame(down(1, 100f, 50f))
        val finger = input.fingers.single()
        assertEquals(listOf(FingerPressed(finger, x = 100f, y = 50f)), published<FingerPressed>())
        assertEquals(listOf(MouseMoved(x = 100f, y = 50f, dx = 0f, dy = 0f)), published<MouseMoved>())
        assertEquals(listOf(MouseButtonPressed(MouseButton.LEFT, x = 100f, y = 50f, clicks = 1)), published<MouseButtonPressed>())
        frame(move(1, 110f, 50f, 10f, 0f), up(1, 120f, 60f))
        assertEquals(listOf(FingerMoved(finger, x = 110f, y = 50f, dx = 10f, dy = 0f)), published<FingerMoved>())
        assertEquals(listOf(MouseMoved(x = 110f, y = 50f, dx = 10f, dy = 0f)), published<MouseMoved>())
        assertEquals(listOf(FingerReleased(finger, x = 120f, y = 60f, isCancelled = false)), published<FingerReleased>())
        assertEquals(listOf(MouseButtonReleased(MouseButton.LEFT, x = 110f, y = 50f)), published<MouseButtonReleased>())
        assertEquals(Vec2(110f, 50f), input.mouse.position)
        assertEquals(Vec2(120f, 60f), finger.position)
    }

    @Test
    fun aTouchAtTheMousesPlaceSendsNoMove() {
        frame(down(1, 100f, 50f), up(1, 100f, 50f))
        step { }
        frame(down(2, 100f, 50f))
        assertTrue(published<MouseMoved>().isEmpty(), "SDL drops a motion that moves nothing.")
        assertEquals(1, published<MouseButtonPressed>().size)
    }

    @Test
    fun theMouseAFingerDrivesStaysInsideTheWindow() {
        val mouse = input.mouse
        // The window is the camera's viewport, 800 by 600 points.
        frame(down(1, -5f, 700f))
        val finger = input.fingers.single()
        assertEquals(Vec2(-5f, 700f), finger.position, "The finger keeps the position the platform reports.")
        assertEquals(Vec2(0f, 599f), mouse.position)
        assertEquals(listOf(MouseMoved(x = 0f, y = 599f, dx = 0f, dy = 0f)), published<MouseMoved>())
        frame(move(1, 900f, 650f, 905f, -50f))
        assertEquals(Vec2(799f, 599f), mouse.position)
        assertEquals(Vec2(799f, 0f), mouse.delta, "The mouse moves by the change of its own position.")
        assertEquals(listOf(MouseMoved(x = 799f, y = 599f, dx = 799f, dy = 0f)), published<MouseMoved>())
        frame(move(1, 950f, 700f, 50f, 50f))
        assertTrue(published<MouseMoved>().isEmpty(), "A move that leaves the mouse at the edge sends no motion.")
        assertEquals(Vec2(950f, 700f), finger.position)
    }

    /** Taps the finger [id] at ([x], [y]) at [time] in one frame and returns the clicks of the press. */
    private fun clicksOfTap(id: Int, x: Float, y: Float, time: Duration): Int {
        now = time
        frame(down(id, x, y), up(id, x, y))
        step { }
        return published<MouseButtonPressed>().single().clicks
    }

    @Test
    fun aDoubleTapAndATripleTapCountClicks() {
        assertEquals(1, clicksOfTap(1, 100f, 100f, 1000.milliseconds))
        assertEquals(2, clicksOfTap(2, 110f, 90f, 1200.milliseconds))
        // Within 500 ms and 32 points of the previous tap, not of the first.
        assertEquals(3, clicksOfTap(3, 142f, 100f, 1650.milliseconds))
        assertEquals(1, clicksOfTap(4, 142f, 100f, 2400.milliseconds))
    }

    @Test
    fun aSlowSecondTapStartsTheCountAgain() {
        assertEquals(1, clicksOfTap(1, 100f, 100f, 1000.milliseconds))
        assertEquals(2, clicksOfTap(2, 100f, 100f, 1499.milliseconds))
        assertEquals(1, clicksOfTap(3, 100f, 100f, 1999.milliseconds), "500 ms after the previous tap is too late.")
    }

    @Test
    fun aFarSecondTapStartsTheCountAgain() {
        assertEquals(1, clicksOfTap(1, 100f, 100f, 1000.milliseconds))
        assertEquals(2, clicksOfTap(2, 132f, 68f, 1100.milliseconds), "32 points on each axis is near enough.")
        assertEquals(1, clicksOfTap(3, 132f, 101f, 1200.milliseconds), "33 points down is too far.")
        assertEquals(1, clicksOfTap(4, 99f, 101f, 1300.milliseconds), "33 points left is too far.")
    }

    @Test
    fun aTapBeforeAnEarlierOneIsAFirstClick() {
        assertEquals(1, clicksOfTap(1, 100f, 100f, 1000.milliseconds))
        assertEquals(1, clicksOfTap(2, 100f, 100f, 900.milliseconds), "A tap timed before the previous one does not continue the count.")
    }

    @Test
    fun aCancelledTouchStartsTheCountAgain() {
        assertEquals(1, clicksOfTap(1, 100f, 100f, 1000.milliseconds))
        now = 1100.milliseconds
        frame(down(2, 100f, 100f))
        assertEquals(2, published<MouseButtonPressed>().single().clicks)
        frame(cancel(2, 100f, 100f))
        step { }
        assertEquals(1, clicksOfTap(3, 100f, 100f, 1200.milliseconds), "Unlike SDL's, the count does not carry over a cancelled touch.")
    }

    @Test
    fun aFocusLossStartsTheCountAgain() {
        assertEquals(1, clicksOfTap(1, 100f, 100f, 1000.milliseconds))
        frame(PlatformEvent.WindowFocusLost)
        assertEquals(1, clicksOfTap(2, 100f, 100f, 1100.milliseconds), "Unlike SDL's, the count does not carry over a focus loss.")
    }

    @Test
    fun aRealLeftPressAfterATapIsNotTheFingers() {
        val mouse = input.mouse
        frame(down(1, 10f, 10f), up(1, 10f, 10f))
        val finger = input.fingers.single()
        assertSame(finger, mouse.fingerOrNull)
        // A real mouse, or an Apple Pencil, which SDL makes the mouse, clicks before a step has seen the tap.
        frame(PlatformEvent.MouseButtonDown(MouseButton.LEFT, 50f, 50f, clicks = 1))
        assertTrue(mouse.isJustPressed(MouseButton.LEFT))
        assertNull(mouse.fingerOrNull, "The real click is attributed to no finger.")
        assertNull(step { mouse.fingerOrNull })
    }

    @Test
    fun aRealRightPressLeavesTheLiftedFingerNamed() {
        frame(down(1, 10f, 10f), up(1, 10f, 10f))
        val finger = input.fingers.single()
        frame(PlatformEvent.MouseButtonDown(MouseButton.RIGHT, 50f, 50f, clicks = 1))
        assertSame(finger, input.mouse.fingerOrNull, "The finger drove the left button, and its release is still to be seen.")
    }

    @Test
    fun aRealLeftReleaseBeforeTheLiftLeavesTheLiftNothingToRelease() {
        val mouse = input.mouse
        frame(down(1, 10f, 10f))
        frame(PlatformEvent.MouseButtonUp(MouseButton.LEFT, 10f, 10f))
        assertFalse(mouse.isDown(MouseButton.LEFT))
        assertEquals(1, published<MouseButtonReleased>().size)
        frame(up(1, 12f, 10f))
        assertEquals(1, published<FingerReleased>().size)
        assertTrue(published<MouseButtonReleased>().isEmpty(), "The button is up already, so the lift releases nothing.")
        assertFalse(mouse.isJustReleased(MouseButton.LEFT))
        frame(down(2, 300f, 300f))
        assertSame(input.fingers.last(), mouse.fingerOrNull, "The next touch takes the mouse.")
    }

    @Test
    fun aTapInsideOneFrameNamesItsFingerWhileTheClickIsSeen() {
        val mouse = input.mouse
        frame(down(1, 10f, 10f), up(1, 12f, 10f))
        val finger = input.fingers.single()
        assertTrue(mouse.isJustPressed(MouseButton.LEFT))
        assertTrue(mouse.isJustReleased(MouseButton.LEFT))
        assertSame(finger, mouse.fingerOrNull)
        // The frame ran no step, so the next frame still names the finger for the step that sees the click.
        frame()
        assertSame(finger, mouse.fingerOrNull)
        assertEquals(
            Triple(true, true, finger),
            step { Triple(mouse.isJustPressed(MouseButton.LEFT), mouse.isJustReleased(MouseButton.LEFT), mouse.fingerOrNull) },
        )
        frame()
        assertNull(mouse.fingerOrNull)
    }

    @Test
    fun aClickSeenFirstInsideFixedUpdateNamesItsFingerThere() {
        val mouse = input.mouse
        frame(down(1, 10f, 10f))
        val finger = input.fingers.single()
        frame(up(1, 10f, 10f))
        assertEquals(
            Triple(true, true, finger),
            step { Triple(mouse.isJustPressed(MouseButton.LEFT), mouse.isJustReleased(MouseButton.LEFT), mouse.fingerOrNull) },
            "Pressed in a frame with no step and lifted before the next step, the click reaches that step with its finger.",
        )
        assertSame(finger, step { mouse.fingerOrNull }, "A second step of the same frame still names it.")
        frame()
        assertNull(mouse.fingerOrNull)
    }

    @Test
    fun anOrdinaryLiftNamesItsFingerInTheReleaseFrame() {
        val mouse = input.mouse
        frame(down(1, 10f, 10f))
        step { }
        frame(move(1, 30f, 10f, 20f, 0f))
        step { }
        frame(up(1, 30f, 10f))
        val finger = input.fingers.single()
        assertTrue(mouse.isJustReleased(MouseButton.LEFT))
        assertSame(finger, mouse.fingerOrNull)
        assertTrue(mouse.fingerOrNull?.isCancelled == false)
        assertSame(finger, step { if (mouse.isJustReleased(MouseButton.LEFT)) mouse.fingerOrNull else null })
        frame()
        assertNull(mouse.fingerOrNull)
    }

    @Test
    fun aNewFingerTakesTheMouseWhileTheLiftedOneIsStillNamed() {
        val mouse = input.mouse
        frame(down(1, 10f, 10f), up(1, 10f, 10f))
        val first = input.fingers.single()
        frame(down(2, 300f, 300f))
        val second = input.fingers.last()
        assertEquals(listOf(first, second), input.fingers, "No step has seen the first lift yet.")
        assertSame(second, mouse.fingerOrNull)
        assertTrue(mouse.isDown(MouseButton.LEFT))
        assertTrue(mouse.isJustPressed(MouseButton.LEFT))
        step { }
        frame()
        assertSame(second, mouse.fingerOrNull, "Dropping the first finger from the list leaves the mouse to the second.")
    }

    @Test
    fun losingFocusCancelsTheSimulatedFinger() {
        input = Input(events, touchSimulation = TouchSimulation.MOUSE, screen = screen)
        frame(PlatformEvent.MouseButtonDown(MouseButton.LEFT, 50f, 50f, clicks = 1))
        val finger = input.fingers.single()
        frame(PlatformEvent.WindowFocusLost)
        assertFalse(finger.isDown)
        assertTrue(finger.isCancelled)
        assertEquals(listOf(FingerReleased(finger, x = 50f, y = 50f, isCancelled = true)), published<FingerReleased>())
        assertFalse(input.mouse.isDown(MouseButton.LEFT))
        assertEquals(listOf(MouseButtonReleased(MouseButton.LEFT, x = 50f, y = 50f)), published<MouseButtonReleased>())
        // The real button's release after the focus came back belongs to no finger.
        frame(PlatformEvent.MouseButtonUp(MouseButton.LEFT, 60f, 60f))
        assertTrue(published<FingerReleased>().isEmpty())
        assertTrue(published<MouseButtonReleased>().isEmpty())
        step { }
        frame(PlatformEvent.MouseButtonDown(MouseButton.LEFT, 70f, 70f, clicks = 1))
        assertEquals(Vec2(70f, 70f), input.fingers.single().position, "The next press is a new finger.")
    }

    @Test
    fun underTouchSimulationTheMouseIsOneFinger() {
        input = Input(events, touchSimulation = TouchSimulation.MOUSE, screen = screen)
        val mouse = input.mouse
        frame(PlatformEvent.MouseMoved(50f, 50f, 50f, 50f))
        assertTrue(input.fingers.isEmpty())
        assertEquals(Vec2.ZERO, mouse.position, "A hovering pointer does not move the mouse, as on a phone.")
        assertTrue(published<MouseMoved>().isEmpty())

        frame(PlatformEvent.MouseButtonDown(MouseButton.LEFT, 50f, 50f, clicks = 1))
        val finger = input.fingers.single()
        assertTrue(finger.isJustPressed)
        assertEquals(Vec2(50f, 50f), finger.position)
        assertSame(finger, mouse.fingerOrNull)
        assertTrue(mouse.isJustPressed(MouseButton.LEFT))
        assertEquals(InputDevice.TOUCH, input.lastUsedDevice)
        assertEquals(1, published<FingerPressed>().size)
        assertEquals(1, published<MouseButtonPressed>().size)

        frame(
            PlatformEvent.MouseMoved(70f, 60f, 20f, 10f),
            PlatformEvent.MouseButtonDown(MouseButton.RIGHT, 70f, 60f, clicks = 1),
            PlatformEvent.MouseButtonDown(MouseButton.LEFT, 70f, 60f, clicks = 2),
            PlatformEvent.MouseWheelScrolled(0f, 1f),
        )
        assertEquals(Vec2(70f, 60f), finger.position)
        assertEquals(Vec2(20f, 10f), finger.delta)
        assertEquals(Vec2(70f, 60f), mouse.position)
        assertEquals(1, input.fingers.size, "There is no second pretend finger.")
        assertFalse(mouse.isDown(MouseButton.RIGHT))
        assertEquals(Vec2.ZERO, mouse.wheel)
        assertTrue(published<MouseWheelScrolled>().isEmpty())
        assertEquals(InputDevice.TOUCH, input.lastUsedDevice)

        frame(PlatformEvent.MouseButtonUp(MouseButton.LEFT, 72f, 60f))
        assertFalse(finger.isDown)
        assertFalse(finger.isCancelled)
        assertTrue(finger.isJustReleased)
        assertFalse(mouse.isDown(MouseButton.LEFT))
        assertSame(finger, mouse.fingerOrNull)
        step { }
        frame(PlatformEvent.MouseMoved(90f, 90f, 18f, 30f))
        assertNull(mouse.fingerOrNull)
        assertEquals(Vec2(70f, 60f), mouse.position, "The lift releases the button where the mouse was and moves nothing.")
    }

    @Test
    fun aCancelledTouchReadsAsLiftedAndReleasesTheMouse() {
        frame(down(1, 40f, 40f))
        val finger = input.fingers.single()
        frame(cancel(1, 42f, 40f))
        assertFalse(finger.isDown)
        assertTrue(finger.isCancelled)
        assertTrue(finger.isJustReleased)
        assertEquals(listOf(FingerReleased(finger, x = 42f, y = 40f, isCancelled = true)), published<FingerReleased>())
        assertFalse(input.mouse.isDown(MouseButton.LEFT))
        assertTrue(input.mouse.isJustReleased(MouseButton.LEFT))
        // The release stays where the mouse is, with no move to the point of the lift, as SDL's.
        assertEquals(listOf(MouseButtonReleased(MouseButton.LEFT, x = 40f, y = 40f)), published<MouseButtonReleased>())
        assertTrue(published<MouseMoved>().isEmpty())
        assertSame(finger, input.mouse.fingerOrNull)
        assertTrue(input.mouse.fingerOrNull?.isCancelled == true, "A game reading the release can tell the touch was cancelled.")
        step { }
        frame()
        assertNull(input.mouse.fingerOrNull)
    }
}
