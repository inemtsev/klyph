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

    /** Returns a mapping of [design] fitted into [area] of a window of [pixelWidth] by [pixelHeight] pixels at density 3. */
    private fun mappingOf(design: DesignSize, pixelWidth: Int, pixelHeight: Int, area: Rect): ScreenMapping =
        ScreenMapping(design).apply { update(pixelWidth = pixelWidth, pixelHeight = pixelHeight, pixelDensity = 3f, area = area) }

    /** Returns the safe area ([left], [top]), [width] by [height] points, as `Window.safeArea` gives it through [screen]. */
    private fun safeAreaOf(screen: ScreenMapping, left: Int = 59, top: Int = 0, width: Int = 726, height: Int = 369): Rect =
        screen.mapSafeArea(left, top, width, height) { x, y, w, h -> Rect(x, y, w, h) }

    @Test
    fun theSafeAreaIsInDesignUnitsWithADesignSize() {
        val screen = phoneMapping(ScaleMode.EXPAND)
        val source = TestSafeArea(59, 0, 726, 369)
        val state = WindowState(screen, source, pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f)
        assertNull(state.safeAreaChangeOrNull(), "The area at startup is not news.")
        // A resize to the other landscape size with the same insets moves the area in design units.
        source.set(59, 0, 734, 372)
        state.resize(pixelWidth = 2556, pixelHeight = 1179)
        val published = assertNotNull(state.safeAreaChangeOrNull())
        assertEquals(screen.xOf(59f), published.x)
        assertEquals(734f * screen.scaleX, published.width)
        assertEquals(372f * screen.scaleY, published.height)
        assertEquals(safeAreaOf(screen, 59, 0, 734, 372), published, "The rectangle Window.safeArea returns.")
        // At 3.075 pixels per unit the safe area reaches 34 units past the design rectangle on either side.
        val phone = phoneMapping(ScaleMode.EXPAND)
        assertClose((177f - 282f) / 3.075f, phone.xOf(59f), "left edge", tolerance = 0.001f)
        assertClose((2355f - 282f) / 3.075f, phone.xOf(785f), "right edge", tolerance = 0.01f)
        assertClose(360f, phone.yOf(369f), "bottom edge, the design rectangle's", tolerance = 0.001f)
        assertNull(state.safeAreaChangeOrNull(), "Nothing changed since.")
    }

    @Test
    fun withoutADesignSizeTheSafeAreaStaysInPoints() {
        val screen = ScreenMapping().apply { update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = phoneSafeArea) }
        val source = TestSafeArea(59, 0, 726, 369)
        val state = WindowState(screen, source, pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f)
        state.resize(pixelWidth = 2400, pixelHeight = 1170)
        assertNull(state.safeAreaChangeOrNull(), "A resize leaves an area in points where it was.")
        source.set(47, 0, 750, 369)
        state.refit()
        assertEquals(Rect(47f, 0f, 750f, 369f), state.safeAreaChangeOrNull(), "Exactly the points, as before design sizes.")
        assertEquals(Rect(47f, 0f, 750f, 369f), safeAreaOf(screen, 47, 0, 750, 369), "Not cut to the visible area.")
    }

    @Test
    fun theSafeAreaIsCutToTheDesignRectangleWhereBarsLie() {
        // Uncut, FIT reaches 34 units into the bars on either side; INTEGER also 5.5 above and below.
        val fit = phoneMapping(ScaleMode.FIT)
        val fitArea = safeAreaOf(fit)
        assertClose(0f, fitArea.x, "FIT left")
        assertClose(0f, fitArea.y, "FIT top")
        assertClose(640f, fitArea.width, "FIT width")
        assertClose(360f, fitArea.height, "FIT height")
        val integer = phoneMapping(ScaleMode.INTEGER, DesignSize(320, 180, ScaleMode.INTEGER))
        assertTrue(integer.xOf(59f) < 0f && integer.yOf(0f) < 0f, "The safe area reaches into the bars uncut.")
        assertEquals(Rect(0f, 0f, 320f, 180f), safeAreaOf(integer))
        assertEquals(integer.visibleArea, safeAreaOf(integer))
    }

    @Test
    fun theSafeAreaIsTheDesignRectangleInStretchWithUnevenInsets() {
        // The camera on the left only, so the insets differ: 59 points clear on the left, none on the right.
        val area = Rect(59f, 0f, 785f, 369f)
        val screen = mappingOf(DesignSize(640, 360, ScaleMode.STRETCH), 2532, 1170, area)
        val safe = safeAreaOf(screen, 59, 0, 785, 369)
        assertClose(0f, safe.x, "left")
        assertClose(0f, safe.y, "top")
        assertClose(640f, safe.width, "width")
        assertClose(360f, safe.height, "height")
        // The visible area is the whole window, so it reaches past the design rectangle under the strip.
        assertTrue(screen.visibleArea.x < 0f, "${screen.visibleArea}")
    }

    @Test
    fun theSafeAreaIsUncutWhereTheVisibleAreaHoldsIt() {
        for (mode in listOf(ScaleMode.EXPAND, ScaleMode.STRETCH)) {
            val screen = phoneMapping(mode)
            val uncut = Rect(screen.xOf(59f), screen.yOf(0f), 726f * screen.scaleX, 369f * screen.scaleY)
            assertEquals(uncut, safeAreaOf(screen), "$mode")
        }
    }

    @Test
    fun anInsetOnOneSideCentersTheDesignInTheSafeArea() {
        // The camera on the left only: 59 points kept clear there and none on the right.
        val area = Rect(59f, 0f, 785f, 369f)
        val slack = 0.5f / 3f
        for (mode in ScaleMode.entries) {
            val screen = mappingOf(DesignSize(640, 360, mode), 2532, 1170, area)
            val topLeft = pointOf(screen, 0f, 0f)
            val bottomRight = pointOf(screen, 640f, 360f)
            assertTrue(topLeft.x >= 59f - slack && bottomRight.x <= 844f + slack, "$mode: $topLeft to $bottomRight")
            val middle = (topLeft.x + bottomRight.x) / 2f
            assertClose(59f + 785f / 2f, middle, "$mode centers on the safe area, not the window", tolerance = slack + 0.01f)
            val safe = safeAreaOf(screen, 59, 0, 785, 369)
            val visible = screen.visibleArea
            assertTrue(safe.x >= visible.x && safe.x + safe.width <= visible.x + visible.width + 0.001f, "$mode: $safe in $visible")
        }
        val expand = mappingOf(DesignSize(640, 360), 2532, 1170, area)
        // EXPAND shows more on the camera's side than on the other.
        val visible = expand.visibleArea
        assertClose(expand.xOf(0f), visible.x, "left edge")
        assertClose(expand.xOf(844f), visible.x + visible.width, "right edge")
        assertTrue(-visible.x > visible.x + visible.width - 640f, "Uneven: $visible")
        val safe = safeAreaOf(expand, 59, 0, 785, 369)
        assertClose(visible.x + visible.width, safe.x + safe.width, "The safe area reaches the right edge.")
    }

    @Test
    fun theScissorAndTheFillCoverTheVisibleAreaUnderInsets() {
        for (area in listOf(phoneSafeArea, Rect(59f, 0f, 785f, 369f))) {
            for (mode in listOf(ScaleMode.FIT, ScaleMode.INTEGER)) {
                val screen = mappingOf(DesignSize(640, 360, mode), 2532, 1170, area)
                val fit = screen.fit!!
                assertTrue(fit.hasBars, "$mode in $area")
                val scissor = IntArray(4)
                fit.writeScissor(2532, 1170, scissor)
                // The scissor lies inside the safe area, in pixels.
                assertTrue(scissor[0] >= area.x * 3f && scissor[0] + scissor[2] <= (area.x + area.width) * 3f, "$mode: ${scissor.toList()}")
                val isInsideDown = scissor[1] >= area.y * 3f && scissor[1] + scissor[3] <= (area.y + area.height) * 3f
                assertTrue(isInsideDown, "$mode: ${scissor.toList()}")
                // The fill covers the visible area, which the screen projection draws over the scissor to within a pixel.
                val matrix = FloatArray(16)
                fit.writeScreenProjection(matrix, 2532, 1170)
                val visible = fit.visibleArea
                val left = (matrix[0] * visible.x + matrix[12] + 1f) * 0.5f * 2532f
                val right = (matrix[0] * (visible.x + visible.width) + matrix[12] + 1f) * 0.5f * 2532f
                val top = (1f - (matrix[5] * visible.y + matrix[13])) * 0.5f * 1170f
                val bottom = (1f - (matrix[5] * (visible.y + visible.height) + matrix[13])) * 0.5f * 1170f
                assertClose(scissor[0].toFloat(), left, "$mode left", tolerance = 1f)
                assertClose((scissor[0] + scissor[2]).toFloat(), right, "$mode right", tolerance = 1f)
                assertClose(scissor[1].toFloat(), top, "$mode top", tolerance = 1f)
                assertClose((scissor[1] + scissor[3]).toFloat(), bottom, "$mode bottom", tolerance = 1f)
            }
        }
    }

    @Test
    fun aPortraitPhoneFitsTheDesignAcross() {
        // An iPhone held upright: 393 by 852 points, 59 kept clear at the top and 34 at the bottom.
        val area = Rect(0f, 59f, 393f, 759f)
        val slack = 0.5f / 3f
        for (mode in ScaleMode.entries) {
            val screen = mappingOf(DesignSize(320, 180, mode), 1179, 2556, area)
            val topLeft = pointOf(screen, 0f, 0f)
            val bottomRight = pointOf(screen, 320f, 180f)
            assertTrue(topLeft.x >= -slack && topLeft.y >= 59f - slack, "$mode: $topLeft")
            assertTrue(bottomRight.x <= 393f + slack && bottomRight.y <= 818f + slack, "$mode: $bottomRight")
            val safe = safeAreaOf(screen, 0, 59, 393, 759)
            val visible = screen.visibleArea
            assertTrue(safe.x >= visible.x - 0.001f && safe.y >= visible.y - 0.001f, "$mode: $safe in $visible")
            assertTrue(safe.x + safe.width <= visible.x + visible.width + 0.001f, "$mode: $safe in $visible")
            assertTrue(safe.y + safe.height <= visible.y + visible.height + 0.001f, "$mode: $safe in $visible")
        }
        val expand = mappingOf(DesignSize(320, 180), 1179, 2556, area)
        val visible = expand.visibleArea
        assertClose(0f, visible.x, "EXPAND fits the width")
        assertClose(320f, visible.width, "EXPAND fits the width")
        assertTrue(visible.y < -200f && visible.y + visible.height > 380f, "EXPAND shows more above and below: $visible")
        val safe = safeAreaOf(expand, 0, 59, 393, 759)
        assertClose(320f, safe.width, "The safe area is the design width across")
        assertClose(759f * 320f / 393f, safe.height, "and taller than the design")
        val fit = mappingOf(DesignSize(320, 180, ScaleMode.FIT), 1179, 2556, area)
        val fitSafe = safeAreaOf(fit, 0, 59, 393, 759)
        assertClose(0f, fitSafe.y, "FIT cuts the safe area to the design rectangle")
        assertClose(180f, fitSafe.height, "FIT cuts the safe area to the design rectangle")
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

/** A safe area a test sets, as the system would report it. */
internal class TestSafeArea(x: Int, y: Int, width: Int, height: Int) : SafeAreaSource {
    override var safeAreaX: Int = x
    override var safeAreaY: Int = y
    override var safeAreaWidth: Int = width
    override var safeAreaHeight: Int = height

    /** Makes the area ([x], [y]), [width] by [height] points, as the system does before it sends the event. */
    fun set(x: Int, y: Int, width: Int, height: Int) {
        safeAreaX = x
        safeAreaY = y
        safeAreaWidth = width
        safeAreaHeight = height
    }

    override fun toString(): String = "TestSafeArea($safeAreaX, $safeAreaY, $safeAreaWidth, $safeAreaHeight)"
}
