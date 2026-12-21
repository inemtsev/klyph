package klyph.input

import klyph.event.Events
import klyph.event.FingerPressed
import klyph.event.MouseButtonPressed
import klyph.event.MouseMoved
import klyph.math.Vec2
import klyph.platform.FingerId
import klyph.platform.MouseButton
import klyph.platform.PlatformEvent
import klyph.render.Camera
import klyph.render.DesignSize
import klyph.render.ScaleMode
import klyph.render.ScreenMapping
import klyph.render.update
import klyph.render.lookAt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * The mouse and the fingers with a design size: the platform reports window points, and every
 * position, movement and event reads in design units, as drawn.
 */
class DesignInputTest {
    private val events = Events()

    /** A 320 by 180 design in FIT, in a window of 640 by 400 points at density 2: 2 points per unit, a 20 point bar above and below. */
    private val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.FIT)).apply {
        update(pixelWidth = 1280, pixelHeight = 800, pixelDensity = 2f)
    }
    private val camera = Camera().also {
        screen.applyTo(it)
        it.lookAt(160f, 90f)
    }
    private val input = Input(events, screen = screen)
    private var now = Duration.ZERO

    private fun frame(vararg platformEvents: PlatformEvent) {
        events.endFrame()
        input.beginFrame()
        for (event in platformEvents) input.handle(event, now)
        input.endFrame(camera)
    }

    private inline fun <reified T : Any> published(): List<T> {
        val list = mutableListOf<T>()
        events.forEach<T> { list += it }
        return list
    }

    @Test
    fun theMouseReadsDesignUnitsAtTheCornersAndTheCenter() {
        val corners = listOf(
            Vec2(0f, 20f) to Vec2(0f, 0f),
            Vec2(640f, 20f) to Vec2(320f, 0f),
            Vec2(0f, 380f) to Vec2(0f, 180f),
            Vec2(640f, 380f) to Vec2(320f, 180f),
            Vec2(320f, 200f) to Vec2(160f, 90f),
        )
        for ((window, design) in corners) {
            frame(PlatformEvent.MouseMoved(window.x, window.y, dx = 4f, dy = -2f))
            assertEquals(design, input.mouse.position, "Window point $window.")
            assertEquals(design, input.mouse.worldPosition, "The camera at zoom 1 shows world units as design units.")
            assertEquals(Vec2(2f, -1f), input.mouse.delta, "A move of 4 by 2 points is 2 by 1 design units.")
            assertEquals(listOf(MouseMoved(x = design.x, y = design.y, dx = 2f, dy = -1f)), published<MouseMoved>())
        }
        // A point in the bar above the design rectangle lies above it.
        frame(PlatformEvent.MouseButtonDown(MouseButton.LEFT, 100f, 10f, clicks = 1))
        assertEquals(Vec2(50f, -5f), input.mouse.position)
        assertEquals(listOf(MouseButtonPressed(MouseButton.LEFT, x = 50f, y = -5f, clicks = 1)), published<MouseButtonPressed>())
    }

    @Test
    fun fingersAndTheMouseTheyDriveReadDesignUnits() {
        frame(PlatformEvent.FingerDown(FingerId(1u), x = 320f, y = 200f))
        val finger = input.fingers.single()
        assertEquals(Vec2(160f, 90f), finger.position)
        assertEquals(Vec2(160f, 90f), finger.worldPosition)
        assertEquals(Vec2(160f, 90f), published<FingerPressed>().single().let { Vec2(it.x, it.y) })
        assertEquals(Vec2(160f, 90f), input.mouse.position)
        frame(PlatformEvent.FingerMoved(FingerId(1u), x = 330f, y = 200f, dx = 10f, dy = 0f))
        assertEquals(Vec2(5f, 0f), finger.delta)
        assertEquals(Vec2(165f, 90f), input.mouse.position)
    }

    @Test
    fun theMouseAFingerDrivesStaysInsideTheWindowInDesignUnits() {
        // The window's left and top edges are design (0, -10); one point short of the bottom right is (319.5, 189.5).
        frame(PlatformEvent.FingerDown(FingerId(1u), x = 900f, y = 900f))
        assertEquals(Vec2(319.5f, 189.5f), input.mouse.position)
        frame(PlatformEvent.FingerMoved(FingerId(1u), x = -50f, y = -50f, dx = -950f, dy = -950f))
        assertEquals(Vec2(0f, -10f), input.mouse.position)
    }

    @Test
    fun aDoubleTapCountsItsDistanceInPoints() {
        // 32 points is 16 design units here, so taps 15 units apart continue the count and 17 apart do not.
        frame(PlatformEvent.FingerDown(FingerId(1u), x = 100f, y = 100f))
        frame(PlatformEvent.FingerUp(FingerId(1u), x = 100f, y = 100f))
        now += 100.milliseconds
        frame(PlatformEvent.FingerDown(FingerId(2u), x = 130f, y = 100f))
        assertEquals(2, published<MouseButtonPressed>().single().clicks)
        frame(PlatformEvent.FingerUp(FingerId(2u), x = 130f, y = 100f))
        now += 100.milliseconds
        frame(PlatformEvent.FingerDown(FingerId(3u), x = 164f, y = 100f))
        assertEquals(1, published<MouseButtonPressed>().single().clicks)
    }

    @Test
    fun aDoubleTapAcrossAResizeComparesTheSameUnits() {
        frame(PlatformEvent.FingerDown(FingerId(1u), x = 320f, y = 200f))
        frame(PlatformEvent.FingerUp(FingerId(1u), x = 320f, y = 200f))
        // The window doubles to 1280 by 800 points: 4 points per unit, so window point (320, 200) is design (80, 40).
        screen.update(pixelWidth = 2560, pixelHeight = 1600, pixelDensity = 2f)
        screen.applyTo(camera)
        now += 100.milliseconds
        frame(PlatformEvent.FingerDown(FingerId(2u), x = 320f, y = 200f))
        val press = published<MouseButtonPressed>().single()
        assertEquals(Vec2(80f, 40f), Vec2(press.x, press.y))
        assertEquals(2, press.clicks, "The second tap lands where the first did, in the window.")
    }

    @Test
    fun aFingerThatLiftedBeforeAResizeKeepsItsPositionAndWorldPosition() {
        frame(PlatformEvent.FingerDown(FingerId(1u), x = 320f, y = 200f))
        frame(PlatformEvent.FingerUp(FingerId(1u), x = 320f, y = 200f))
        val finger = input.fingers.single()
        assertEquals(Vec2(160f, 90f), finger.position)
        assertEquals(Vec2(160f, 90f), finger.worldPosition)
        // A frame passes with no fixed step, so the lifted finger is still listed; then the window changes, as in
        // the test above: window point (320, 200) would now be design (160, 100).
        frame()
        screen.update(pixelWidth = 1280, pixelHeight = 720, pixelDensity = 2f)
        screen.applyTo(camera)
        frame()
        assertEquals(1, input.fingers.size, "The lift has not been seen by a fixed step yet.")
        assertFalse(finger.isDown)
        assertEquals(Vec2(160f, 90f), finger.position, "It stays where it lifted.")
        assertEquals(Vec2(160f, 90f), finger.worldPosition, "Its position and world position still agree.")
    }

    @Test
    fun aFingerThatLiftsInTheFrameOfAResizeFollowsItWithItsWorldPosition() {
        frame(PlatformEvent.FingerDown(FingerId(1u), x = 320f, y = 200f))
        events.endFrame()
        input.beginFrame()
        input.handle(PlatformEvent.FingerUp(FingerId(1u), x = 320f, y = 200f), now)
        // The window changes later in the same frame, after the lift.
        screen.update(pixelWidth = 1280, pixelHeight = 720, pixelDensity = 2f)
        screen.applyTo(camera)
        input.endFrame(camera)
        val finger = input.fingers.single()
        assertEquals(Vec2(160f, 100f), finger.position)
        assertEquals(Vec2(160f, 100f), finger.worldPosition)
    }

    /** Returns an input that converts through [screen], and a camera centered on the design rectangle of [width] by [height]. */
    private fun inputOver(screen: ScreenMapping, width: Float, height: Float): Pair<Input, Camera> {
        val camera = Camera().also {
            screen.applyTo(it)
            it.lookAt(width * 0.5f, height * 0.5f)
        }
        return Input(Events(), screen = screen) to camera
    }

    @Test
    fun theWheelIsNotScaled() {
        frame(PlatformEvent.MouseWheelScrolled(1f, -2f))
        assertEquals(Vec2(1f, -2f), input.mouse.wheel, "The wheel counts notches, not points.")
    }

    @Test
    fun theMouseReadsDesignUnitsInExpand() {
        // 800 by 360 points at 2 points per unit: the design rectangle lies 80 points in, with 40 more units either side.
        val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.EXPAND)).apply {
            update(pixelWidth = 800, pixelHeight = 360, pixelDensity = 1f)
        }
        val (input, camera) = inputOver(screen, 320f, 180f)
        input.beginFrame()
        input.handle(PlatformEvent.MouseMoved(80f, 0f, dx = 4f, dy = 2f))
        input.endFrame(camera)
        assertEquals(Vec2(0f, 0f), input.mouse.position)
        assertEquals(Vec2(2f, 1f), input.mouse.delta)
        input.beginFrame()
        input.handle(PlatformEvent.MouseMoved(0f, 360f, dx = 0f, dy = 0f))
        input.endFrame(camera)
        assertEquals(Vec2(-40f, 180f), input.mouse.position, "The window's left edge is 40 units left of the design rectangle.")
        assertEquals(Vec2(-40f, 180f), input.mouse.worldPosition)
    }

    @Test
    fun theMouseReadsDesignUnitsInStretchWithItsOwnScaleOnEachAxis() {
        // 640 by 270 points over 320 by 180 units: 2 points per unit across and 1.5 down.
        val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.STRETCH)).apply {
            update(pixelWidth = 640, pixelHeight = 270, pixelDensity = 1f)
        }
        val (input, camera) = inputOver(screen, 320f, 180f)
        input.beginFrame()
        input.handle(PlatformEvent.MouseMoved(640f, 270f, dx = 4f, dy = 3f))
        input.endFrame(camera)
        assertEquals(Vec2(320f, 180f), input.mouse.position)
        assertEquals(Vec2(2f, 2f), input.mouse.delta, "A move of 4 by 3 points is 2 by 2 units.")
        assertEquals(Vec2(320f, 180f), input.mouse.worldPosition)
        input.beginFrame()
        input.handle(PlatformEvent.FingerDown(FingerId(1u), x = 320f, y = 135f))
        input.endFrame(camera)
        assertEquals(Vec2(160f, 90f), input.fingers.single().position)
    }

    @Test
    fun aResizeConvertsTheHeldPositionsAgainWithoutAnEvent() {
        val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.FIT)).apply {
            update(pixelWidth = 1280, pixelHeight = 800, pixelDensity = 2f)
        }
        val events = Events()
        val input = Input(events, screen = screen)
        val camera = Camera().also { screen.applyTo(it) }
        camera.lookAt(160f, 90f)
        input.beginFrame()
        input.handle(PlatformEvent.MouseMoved(320f, 200f, dx = 0f, dy = 0f))
        input.handle(PlatformEvent.FingerDown(FingerId(1u), x = 320f, y = 200f))
        input.endFrame(camera)
        assertEquals(Vec2(160f, 90f), input.mouse.position)
        // The window becomes 640 by 360 points: no bars, and window point (320, 200) is design (160, 100).
        screen.update(pixelWidth = 1280, pixelHeight = 720, pixelDensity = 2f)
        screen.applyTo(camera)
        events.endFrame()
        input.beginFrame()
        input.endFrame(camera)
        assertEquals(Vec2(160f, 100f), input.mouse.position)
        assertEquals(Vec2(160f, 100f), input.mouse.worldPosition)
        assertEquals(Vec2.ZERO, input.mouse.delta, "The pointer did not move.")
        assertEquals(Vec2(160f, 100f), input.fingers.single().position)
        assertEquals(Vec2(160f, 100f), input.fingers.single().worldPosition)
        var published = 0
        events.forEach<MouseMoved> { published++ }
        assertEquals(0, published, "Converting again publishes nothing.")
    }
}
