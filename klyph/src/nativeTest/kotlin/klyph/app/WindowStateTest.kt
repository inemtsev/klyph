package klyph.app

import klyph.math.Rect
import klyph.render.DesignSize
import klyph.render.ScreenMapping
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The window events of a frame in the orders SDL may send them, on an iPhone 17 Pro turned from
 * portrait, 402 by 874 points at density 3 with 62 points clear at the top and 34 at the bottom,
 * to landscape, 874 by 402 points with 62 clear on either side and 21 at the bottom, with a 320 by
 * 180 design. Whatever the order, the frame's one check once the events are in gives the area
 * `Window.safeArea` returns after the turn.
 */
class WindowStateTest {
    private val design = DesignSize(320, 180)

    private val portrait = intArrayOf(0, 62, 402, 778)
    private val landscape = intArrayOf(62, 0, 750, 381)

    private fun TestSafeArea.set(area: IntArray) = set(area[0], area[1], area[2], area[3])

    private fun areaOf(area: IntArray): Rect = Rect(area[0].toFloat(), area[1].toFloat(), area[2].toFloat(), area[3].toFloat())

    /** Returns a mapping of [designSize] fitted into [area] of a window of [pixelWidth] by [pixelHeight] pixels at [density]. */
    private fun mappingOf(designSize: DesignSize?, pixelWidth: Int, pixelHeight: Int, density: Float, area: Rect): ScreenMapping =
        ScreenMapping(designSize).apply { update(pixelWidth = pixelWidth, pixelHeight = pixelHeight, pixelDensity = density, area = area) }

    /** Returns the safe area ([left], [top]), [width] by [height] points, as `Window.safeArea` gives it through [screen]. */
    private fun safeAreaOf(screen: ScreenMapping, left: Int, top: Int, width: Int, height: Int): Rect =
        screen.mapSafeArea(left, top, width, height) { x, y, w, h -> Rect(x, y, w, h) }

    /** Returns the screen mapping fitted to the upright phone, as `App` fits it before the loop starts. */
    private fun uprightScreen(): ScreenMapping =
        ScreenMapping(design).apply { update(pixelWidth = 1206, pixelHeight = 2622, pixelDensity = 3f, area = areaOf(portrait)) }

    /** Returns the safe area a game reads once the phone has turned, from a mapping fitted to landscape at once. */
    private fun turnedSafeArea(): Rect {
        val screen = mappingOf(design, 2622, 1206, 3f, areaOf(landscape))
        return safeAreaOf(screen, landscape[0], landscape[1], landscape[2], landscape[3])
    }

    private fun assertClose(expected: Float, actual: Float, message: String) {
        assertTrue(abs(expected - actual) <= 0.01f, "Expected $expected, got $actual: $message")
    }

    @Test
    fun theTurnedAreaIsTheDesignHeightTall() {
        val turned = turnedSafeArea()
        // 6.35 pixels per unit, the design rectangle 295 pixels in from the window's left edge.
        assertClose((186f - 295f) / 6.35f, turned.x, "left edge")
        assertClose(0f, turned.y, "top edge")
        assertClose(2250f / 6.35f, turned.width, "width")
        assertClose(180f, turned.height, "height")
    }

    @Test
    fun aResizeThenASafeAreaChangePublishOnce() {
        val screen = uprightScreen()
        val source = TestSafeArea(0, 62, 402, 778)
        val state = WindowState(screen, source, pixelWidth = 1206, pixelHeight = 2622, pixelDensity = 3f)
        // SDL resizes first, with the upright safe area still in place.
        assertTrue(state.resize(pixelWidth = 2622, pixelHeight = 1206))
        val between = safeAreaOf(screen, 0, 62, 402, 778)
        assertNotEquals(turnedSafeArea(), between, "The upright area through the turned fit, the rectangle once published by mistake.")
        source.set(landscape)
        assertTrue(state.refit())
        assertEquals(turnedSafeArea(), state.safeAreaChangeOrNull())
        assertNull(state.safeAreaChangeOrNull(), "The next frame publishes nothing.")
    }

    @Test
    fun aSafeAreaChangeThenAResizePublishOnce() {
        val screen = uprightScreen()
        val source = TestSafeArea(0, 62, 402, 778)
        val state = WindowState(screen, source, pixelWidth = 1206, pixelHeight = 2622, pixelDensity = 3f)
        // The new area first, wider than the window SDL has not yet resized.
        source.set(landscape)
        assertTrue(state.refit())
        assertTrue(state.resize(pixelWidth = 2622, pixelHeight = 1206))
        assertEquals(turnedSafeArea(), state.safeAreaChangeOrNull())
        assertNull(state.safeAreaChangeOrNull())
    }

    @Test
    fun aDensityChangeFirstPublishesOnlyTheEnd() {
        // A 640 by 360 design in a 1280 by 720 point window moving from a density 1 display to a density 2 one.
        val screen = mappingOf(DesignSize(640, 360), 1280, 720, 1f, Rect(0f, 0f, 1280f, 720f))
        val source = TestSafeArea(0, 0, 1280, 720)
        val state = WindowState(screen, source, pixelWidth = 1280, pixelHeight = 720, pixelDensity = 1f)
        val before = screen.scaleX
        // The density comes first, while the pixel size is the old one: the mapping is wrong until the resize.
        assertTrue(state.changeDensity(2f))
        assertNotEquals(before, screen.scaleX)
        assertTrue(state.resize(pixelWidth = 2560, pixelHeight = 1440))
        assertEquals(2f, state.pixelDensity)
        assertNull(state.safeAreaChangeOrNull(), "The area is where it was in design units, so nothing is news.")

        // The same on the phone: density first, then the resize and the new area.
        val phone = uprightScreen()
        val phoneSource = TestSafeArea(0, 62, 402, 778)
        val phoneState = WindowState(phone, phoneSource, pixelWidth = 1206, pixelHeight = 2622, pixelDensity = 3f)
        phoneState.changeDensity(3f)
        phoneState.resize(pixelWidth = 2622, pixelHeight = 1206)
        phoneSource.set(landscape)
        phoneState.refit()
        assertEquals(turnedSafeArea(), phoneState.safeAreaChangeOrNull())
    }

    @Test
    fun aSafeAreaChangeWithNoResizePublishesTheNewArea() {
        val screen = mappingOf(design, 2622, 1206, 3f, areaOf(landscape))
        val source = TestSafeArea(62, 0, 750, 381)
        val state = WindowState(screen, source, pixelWidth = 2622, pixelHeight = 1206, pixelDensity = 3f)
        assertNull(state.safeAreaChangeOrNull())
        // The home indicator hides: the bottom strip is no longer kept clear.
        source.set(62, 0, 750, 402)
        assertTrue(state.refit())
        val published = state.safeAreaChangeOrNull()
        val expected = safeAreaOf(screen, 62, 0, 750, 402)
        assertEquals(expected, published)
        assertNull(state.safeAreaChangeOrNull())
    }

    @Test
    fun withoutADesignSizeAResizePublishesTheAreaInPoints() {
        val screen = mappingOf(null, 1280, 720, 2f, Rect(0f, 0f, 640f, 360f))
        val source = TestSafeArea(0, 0, 640, 360)
        val state = WindowState(screen, source, pixelWidth = 1280, pixelHeight = 720, pixelDensity = 2f)
        // SDL has the new safe area by the time the frame's events are in.
        source.set(0, 0, 800, 450)
        state.resize(pixelWidth = 1600, pixelHeight = 900)
        assertEquals(Rect(0f, 0f, 800f, 450f), state.safeAreaChangeOrNull())
        assertNull(state.safeAreaChangeOrNull())
    }

    @Test
    fun everyFitIsHandedOn() {
        var handed = 0
        val state = WindowState(uprightScreen(), TestSafeArea(0, 62, 402, 778), 1206, 2622, 3f, onRefit = { handed++ })
        state.resize(pixelWidth = 2622, pixelHeight = 1206)
        state.refit()
        state.changeDensity(2f)
        state.changeDensity(2f)
        assertEquals(3, handed, "A resize, a safe area change and one density change; the same density again is none.")
        state.resize(pixelWidth = 0, pixelHeight = 0)
        assertEquals(3, handed, "A minimized window is not fitted.")
    }

    @Test
    fun aMinimizedWindowKeepsTheFit() {
        val screen = uprightScreen()
        val state = WindowState(screen, TestSafeArea(0, 62, 402, 778), pixelWidth = 1206, pixelHeight = 2622, pixelDensity = 3f)
        val version = screen.version
        assertFalse(state.changeDensity(3f), "The density it has already.")
        assertFalse(state.resize(pixelWidth = 0, pixelHeight = 0))
        assertFalse(state.refit())
        assertEquals(version, screen.version)
        assertNull(state.safeAreaChangeOrNull())
        assertTrue(state.toString().startsWith("WindowState(pixels=0x0, pixelDensity=3.0, "), state.toString())
    }
}
