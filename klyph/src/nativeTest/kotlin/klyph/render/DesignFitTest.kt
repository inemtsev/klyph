package klyph.render

import klyph.math.Rect
import klyph.math.Vec2
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The mapping of a design size onto a window in each mode, computed without a window. */
class DesignFitTest {
    private fun design(mode: ScaleMode) = DesignSize(320, 180, mode)

    private fun assertClose(expected: Vec2, actual: Vec2, message: String = "") {
        assertTrue(abs(expected.x - actual.x) < 1e-3f && abs(expected.y - actual.y) < 1e-3f, "Expected $expected, got $actual. $message")
    }

    @Test
    fun expandShowsMoreAlongTheLongerSide() {
        // 640 by 400 points at density 2: 4 pixels per unit fit across, 40 pixels left over above and below.
        val fit = DesignFit(design(ScaleMode.EXPAND), pixelWidth = 1280, pixelHeight = 800, pixelDensity = 2f)
        assertEquals(4f, fit.pixelScaleX)
        assertEquals(4f, fit.pixelScaleY)
        assertEquals(Rect(0f, -10f, 320f, 200f), fit.visibleArea)
        assertFalse(fit.hasBars)
        assertEquals(Vec2(0f, 20f), fit.designToWindow(Vec2(0f, 0f)), "The design corner is 20 points below the window's.")
    }

    @Test
    fun expandAtCommonPhoneAndTabletShapes() {
        // 4:3, 16:9 and 19.5:9 windows of a 640 by 360 design.
        val design = DesignSize(640, 360)
        assertEquals(Rect(0f, -60f, 640f, 480f), DesignFit(design, pixelWidth = 2048, pixelHeight = 1536).visibleArea)
        assertEquals(Rect(0f, 0f, 640f, 360f), DesignFit(design, pixelWidth = 1920, pixelHeight = 1080).visibleArea)
        val phone = DesignFit(design, pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f).visibleArea
        assertEquals(0f, phone.y)
        assertEquals(360f, phone.height)
        assertTrue(phone.x < -69f && phone.x + phone.width > 709f, "A 19.5:9 phone shows about 70 units on either side: $phone.")
        assertTrue(abs(phone.x + phone.width - 640f + phone.x) < 0.5f, "The strip is the same on both sides: $phone.")
    }

    @Test
    fun fitKeepsTheDesignRectangleWithBars() {
        val fit = DesignFit(design(ScaleMode.FIT), pixelWidth = 1280, pixelHeight = 800, pixelDensity = 2f)
        assertEquals(Rect(0f, 0f, 320f, 180f), fit.visibleArea)
        assertTrue(fit.hasBars)
        assertEquals(listOf(0, 40, 1280, 720), listOf(fit.clipX, fit.clipY, fit.clipWidth, fit.clipHeight))
    }

    @Test
    fun fitOfTheSameShapeHasNoBars() {
        val fit = DesignFit(design(ScaleMode.FIT), pixelWidth = 1920, pixelHeight = 1080)
        assertFalse(fit.hasBars)
        assertEquals(Rect(0f, 0f, 320f, 180f), fit.visibleArea)
    }

    @Test
    fun integerPicksTheLargestWholeScaleInPhysicalPixels() {
        val fit = DesignFit(design(ScaleMode.INTEGER), pixelWidth = 1000, pixelHeight = 700)
        assertEquals(3f, fit.pixelScaleX)
        assertEquals(listOf(20, 80, 960, 540), listOf(fit.clipX, fit.clipY, fit.clipWidth, fit.clipHeight))
        // The same window in points on a display of density 2 has twice the pixels, so twice the scale.
        assertEquals(6f, DesignFit(design(ScaleMode.INTEGER), pixelWidth = 2000, pixelHeight = 1400, pixelDensity = 2f).pixelScaleX)
    }

    @Test
    fun integerScalesDownAsFitInAWindowSmallerThanTheDesign() {
        val fit = DesignFit(design(ScaleMode.INTEGER), pixelWidth = 160, pixelHeight = 120)
        assertEquals(0.5f, fit.pixelScaleX)
        assertEquals(Rect(0f, 0f, 320f, 180f), fit.visibleArea)
    }

    @Test
    fun stretchCoversTheWindowWithTwoScales() {
        val fit = DesignFit(design(ScaleMode.STRETCH), pixelWidth = 1000, pixelHeight = 500)
        assertEquals(3.125f, fit.pixelScaleX)
        assertEquals(500f / 180f, fit.pixelScaleY)
        assertEquals(Rect(0f, 0f, 320f, 180f), fit.visibleArea)
        assertFalse(fit.hasBars)
        assertClose(Vec2(1000f, 500f), fit.designToWindow(Vec2(320f, 180f)))
    }

    @Test
    fun windowAndDesignPointsRoundTripAtTheCornersAndCenter() {
        val windows = listOf(
            Triple(1024, 768, 1f), Triple(1920, 1080, 1f), Triple(2532, 1170, 3f), Triple(1280, 800, 2f), Triple(333, 777, 1.5f),
        )
        for (mode in ScaleMode.entries) {
            for ((width, height, density) in windows) {
                val fit = DesignFit(design(mode), width, height, density)
                for (point in listOf(Vec2(0f, 0f), Vec2(320f, 0f), Vec2(0f, 180f), Vec2(320f, 180f), Vec2(160f, 90f))) {
                    assertClose(point, fit.windowToDesign(fit.designToWindow(point)), "$fit at $point")
                }
                val windowCenter = Vec2(width / density / 2f, height / density / 2f)
                assertClose(windowCenter, fit.designToWindow(fit.windowToDesign(windowCenter)), "$fit")
                // The design rectangle is centered in the window to within a pixel.
                val center = fit.designToWindow(Vec2(160f, 90f))
                val pixel = 1f / density
                assertTrue(abs(center.x - windowCenter.x) <= pixel && abs(center.y - windowCenter.y) <= pixel, "$fit: $center")
            }
        }
    }

    @Test
    fun theDesignCornerSitsOnAWholePixel() {
        val fit = DesignFit(design(ScaleMode.FIT), pixelWidth = 1001, pixelHeight = 777)
        assertEquals(fit.originX, kotlin.math.floor(fit.originX))
        assertEquals(fit.originY, kotlin.math.floor(fit.originY))
    }

    @Test
    fun fitsIntoANotchOnOneSide() {
        // A 2532 by 1170 phone whose left 141 pixels are under the notch.
        val area = Rect(141f, 0f, 2532f - 141f, 1170f)
        val fit = DesignFit(DesignSize(640, 360), 2532, 1170, 3f, area)
        val left = fit.designToWindow(Vec2(0f, 0f)).x * 3f
        val right = fit.designToWindow(Vec2(640f, 0f)).x * 3f
        assertTrue(left >= 141f, "The design rectangle starts right of the notch: $left.")
        assertTrue(abs((left - 141f) - (2532f - right)) <= 1f, "It is centered in the area: $left to $right.")
        assertTrue(fit.visibleArea.x < fit.designXOf(141f / 3f), "EXPAND still shows the strip under the notch: ${fit.visibleArea}.")
        assertEquals(0f, fit.designXOf(0f) - fit.visibleArea.x, "The visible area reaches the window's left edge.")
    }

    @Test
    fun fitsIntoNotchesOnTwoSides() {
        val area = Rect(141f, 0f, 2532f - 282f, 1170f - 63f)
        for (mode in listOf(ScaleMode.FIT, ScaleMode.INTEGER)) {
            val fit = DesignFit(DesignSize(640, 360, mode), 2532, 1170, 3f, area)
            assertTrue(fit.clipX >= 141 && fit.clipX + fit.clipWidth <= 2532 - 141, "$mode stays between the notches: ${fit.clipX}.")
            assertTrue(fit.clipY + fit.clipHeight <= 1170 - 63, "$mode stays above the bottom inset.")
            assertEquals(Rect(0f, 0f, 640f, 360f), fit.visibleArea)
        }
        val stretch = DesignFit(DesignSize(640, 360, ScaleMode.STRETCH), 2532, 1170, 3f, area)
        assertClose(Vec2(141f / 3f, 0f), stretch.designToWindow(Vec2(0f, 0f)))
        assertClose(Vec2((2532f - 141f) / 3f, (1170f - 63f) / 3f), stretch.designToWindow(Vec2(640f, 360f)))
    }

    @Test
    fun equalityAndText() {
        val a = DesignFit(design(ScaleMode.INTEGER), 1280, 800, 2f)
        assertEquals(a, DesignFit(design(ScaleMode.INTEGER), 1280, 800, 2f))
        assertEquals(a.hashCode(), DesignFit(design(ScaleMode.INTEGER), 1280, 800, 2f).hashCode())
        assertNotEquals(a, DesignFit(design(ScaleMode.FIT), 1280, 800, 2f))
        assertEquals(
            "DesignFit(designSize=DesignSize(width=320, height=180, scaleMode=INTEGER), window=1280x800 pixels at density 2.0, " +
                "fitArea=Rect(x=0.0, y=0.0, width=1280.0, height=800.0), pixelScale=4.0x4.0, " +
                "visibleArea=Rect(x=0.0, y=0.0, width=320.0, height=180.0))",
            a.toString(),
        )
        assertEquals("DesignSize(width=640, height=360, scaleMode=EXPAND)", DesignSize(640, 360).toString())
        assertEquals(DesignSize(640, 360), DesignSize(640, 360, ScaleMode.EXPAND))
    }

    @Test
    fun rejectsSizesThatAreNotPositive() {
        assertFailsWith<IllegalArgumentException> { DesignSize(0, 360) }
        assertFailsWith<IllegalArgumentException> { DesignFit(DesignSize(640, 360), pixelWidth = 0, pixelHeight = 10) }
        assertFailsWith<IllegalArgumentException> { DesignFit(DesignSize(640, 360), pixelWidth = 10, pixelHeight = 10, pixelDensity = 0f) }
    }

    @Test
    fun expandBelowScaleOneStillShowsTheWholeDesign() {
        // Half a pixel per unit: the design rectangle is 320 by 180 pixels, 30 pixels from the top.
        val fit = DesignFit(DesignSize(640, 360), pixelWidth = 320, pixelHeight = 240)
        assertEquals(0.5f, fit.pixelScaleX)
        assertEquals(Rect(0f, -60f, 640f, 480f), fit.visibleArea)
        assertEquals(Rect(0f, -60f, 640f, 480f), DesignSize(640, 360).visibleAreaOf(320, 240))
    }

    @Test
    fun theScissorIsCutToTheTarget() {
        // FIT 320 by 180 in 1280 by 800 pixels: bars of 40 pixels above and below.
        val fit = DesignFit(design(ScaleMode.FIT), pixelWidth = 1280, pixelHeight = 800)
        val rect = IntArray(4)
        fit.writeScissor(1280, 800, rect)
        assertEquals(listOf(0, 40, 1280, 720), rect.toList())
        fit.writeScissor(1000, 700, rect)
        assertEquals(listOf(0, 40, 1000, 660), rect.toList(), "A smaller target cuts the right and the bottom.")
        fit.writeScissor(1280, 30, rect)
        assertEquals(listOf(0, 30, 1280, 0), rect.toList(), "A target above the design rectangle leaves nothing, never a negative size.")
    }
}
