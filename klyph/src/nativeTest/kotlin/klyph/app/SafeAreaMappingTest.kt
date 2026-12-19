package klyph.app

import klyph.event.Events
import klyph.input.Input
import klyph.math.Rect
import klyph.math.Vec2
import klyph.platform.PlatformEvent
import klyph.render.Camera
import klyph.render.DesignSize
import klyph.render.ScaleMode
import klyph.render.ScreenMapping
import klyph.render.lookAt
import klyph.render.update
import klyph.render.writeScreenProjection
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A design size fitted into the safe area of the reviewer's phone: 2532 by 1170 pixels at density 3,
 * 844 by 390 points, with 59 points kept clear left and right and 21 at the bottom.
 */
class SafeAreaMappingTest {
    private val phoneSafeArea = Rect(59f, 0f, 726f, 369f)

    private fun phoneMapping(mode: ScaleMode, design: DesignSize = DesignSize(640, 360, mode)): ScreenMapping =
        ScreenMapping(design).apply { update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = phoneSafeArea) }

    /** Returns the window point, in points, at which [screen] draws the screen point ([x], [y]). */
    private fun pointOf(screen: ScreenMapping, x: Float, y: Float): Vec2 =
        Vec2((x - screen.offsetX) / screen.scaleX, (y - screen.offsetY) / screen.scaleY)

    private fun assertClose(expected: Float, actual: Float, message: String, tolerance: Float = 0.01f) {
        assertTrue(abs(expected - actual) <= tolerance, "Expected $expected, got $actual: $message")
    }

    @Test
    fun everyModeKeepsTheDesignRectangleInsideTheSafeArea() {
        // Half a pixel, the corner's rounding to a whole pixel, is a sixth of a point here.
        val slack = 0.5f / 3f
        for (mode in ScaleMode.entries) {
            val screen = phoneMapping(mode)
            val topLeft = pointOf(screen, 0f, 0f)
            val bottomRight = pointOf(screen, 640f, 360f)
            assertTrue(topLeft.x >= 59f - slack && topLeft.y >= -slack, "$mode: $topLeft")
            assertTrue(bottomRight.x <= 785f + slack && bottomRight.y <= 369f + slack, "$mode: $bottomRight")
        }
    }

    @Test
    fun theVisibleAreaReachesTheWindowEdgeInExpandAndStretch() {
        for (mode in listOf(ScaleMode.EXPAND, ScaleMode.STRETCH)) {
            val screen = phoneMapping(mode)
            val visible = screen.visibleArea
            assertClose(screen.xOf(0f), visible.x, "$mode left")
            assertClose(screen.yOf(0f), visible.y, "$mode top")
            assertClose(screen.xOf(844f), visible.x + visible.width, "$mode right")
            assertClose(screen.yOf(390f), visible.y + visible.height, "$mode bottom")
        }
        for (mode in listOf(ScaleMode.FIT, ScaleMode.INTEGER)) {
            assertEquals(Rect(0f, 0f, 640f, 360f), phoneMapping(mode).visibleArea, "$mode shows the design rectangle with bars.")
        }
    }

    @Test
    fun theSafeAreaIsInDesignUnitsWithADesignSize() {
        val screen = phoneMapping(ScaleMode.EXPAND)
        val state = SafeAreaState(59, 0, 726, 369)
        assertNull(state.publishedChangeOrNull(screen), "The area at startup is not news.")
        // A resize to the other landscape size with the same insets moves the area in design units.
        screen.update(pixelWidth = 2556, pixelHeight = 1179, pixelDensity = 3f, area = Rect(59f, 0f, 734f, 372f))
        val published = assertNotNull(state.publishedChangeOrNull(screen))
        assertEquals(screen.xOf(59f), published.x)
        assertEquals(726f * screen.scaleX, published.width)
        // At 3.075 pixels per unit the safe area reaches 34 units past the design rectangle on either side.
        val phone = phoneMapping(ScaleMode.EXPAND)
        assertClose((177f - 282f) / 3.075f, phone.xOf(59f), "left edge", tolerance = 0.001f)
        assertClose((2355f - 282f) / 3.075f, phone.xOf(785f), "right edge", tolerance = 0.01f)
        assertClose(360f, phone.yOf(369f), "bottom edge, the design rectangle's", tolerance = 0.001f)
        assertNull(state.publishedChangeOrNull(screen), "Nothing changed since.")
    }

    @Test
    fun withoutADesignSizeTheSafeAreaStaysInPoints() {
        val screen = ScreenMapping().apply { update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = phoneSafeArea) }
        val state = SafeAreaState(59, 0, 726, 369)
        assertNull(state.publishedChangeOrNull(screen))
        screen.update(pixelWidth = 2400, pixelHeight = 1170, pixelDensity = 3f, area = phoneSafeArea)
        assertNull(state.publishedChangeOrNull(screen), "A resize leaves an area in points where it was.")
        assertNotNull(state.changedOrNull(47, 0, 750, 369))
        assertEquals(Rect(47f, 0f, 750f, 369f), state.publishedChangeOrNull(screen), "Exactly the points, as before design sizes.")
    }

    @Test
    fun aSafeAreaChangeRefits() {
        val screen = ScreenMapping(DesignSize(640, 360)).apply { update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f) }
        val version = screen.version
        assertEquals(0f, pointOf(screen, 0f, 0f).y, "The whole window: the design rectangle touches the top.")
        screen.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = phoneSafeArea)
        assertTrue(screen.version > version)
        assertEquals(Rect(177f, 0f, 2178f, 1107f), screen.fit!!.fitArea)
        assertTrue(pointOf(screen, 640f, 360f).y <= 369f + 0.2f, "The design rectangle now ends above the home indicator.")
    }

    @Test
    fun theFitAreaNeverReachesPastTheWindow() {
        val screen = phoneMapping(ScaleMode.FIT)
        val sizes = listOf(2532 to 1170, 1170 to 2532, 300 to 300, 120 to 60, 3 to 3, 1 to 1, 5000 to 200)
        for ((width, height) in sizes) {
            screen.refit(pixelWidth = width, pixelHeight = height)
            val area = screen.fit!!.fitArea
            assertTrue(area.x >= 0f && area.y >= 0f, "$width x $height: $area")
            assertTrue(area.x + area.width <= width && area.y + area.height <= height, "$width x $height: $area")
            assertTrue(area.width > 0f && area.height > 0f, "$width x $height: $area")
        }
        // An area given past the window is cut to it.
        screen.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = Rect(-20f, -20f, 2000f, 2000f))
        assertEquals(Rect(0f, 0f, 2532f, 1170f), screen.fit!!.fitArea)
    }

    @Test
    fun inputAgreesWithTheDrawingUnderAnUnevenSafeArea() {
        for (mode in ScaleMode.entries) {
            val screen = phoneMapping(mode)
            val fit = screen.fit!!
            val matrix = FloatArray(16)
            fit.writeScreenProjection(matrix, 2532, 1170)
            val camera = Camera().also { screen.applyTo(it) }
            camera.lookAt(320f, 180f)
            val input = Input(Events(), screen = screen)
            for (point in listOf(Vec2(0f, 0f), Vec2(640f, 360f), Vec2(100f, 250f))) {
                // Where the screen projection draws the point, in window points.
                val clipX = matrix[0] * point.x + matrix[4] * point.y + matrix[12]
                val clipY = matrix[1] * point.x + matrix[5] * point.y + matrix[13]
                val windowX = (clipX + 1f) * 0.5f * 2532f / 3f
                val windowY = (1f - clipY) * 0.5f * 1170f / 3f
                input.beginFrame()
                input.handle(PlatformEvent.MouseMoved(windowX, windowY, dx = 0f, dy = 0f))
                input.endFrame(camera)
                assertClose(point.x, input.mouse.position.x, "$mode at $point", tolerance = 0.002f)
                assertClose(point.y, input.mouse.position.y, "$mode at $point", tolerance = 0.002f)
                assertClose(point.x, input.mouse.worldPosition.x, "$mode world at $point", tolerance = 0.002f)
                assertClose(point.y, input.mouse.worldPosition.y, "$mode world at $point", tolerance = 0.002f)
            }
        }
    }
}
