package klyph.render

import klyph.math.Rect
import klyph.math.Vec2
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The engine's mapping onto screen units: the camera it sets up and the projections the sprite
 * pass draws with, checked against [DesignFit]'s own conversions, so what is drawn at a design
 * point is where the mouse over it reads that point.
 */
class ScreenMappingTest {
    /** Returns the target pixel at which [matrix], column-major, puts the point ([x], [y]) in a target of [width] by [height] pixels. */
    private fun pixelOf(matrix: FloatArray, x: Float, y: Float, width: Int, height: Int): Vec2 {
        val clipX = matrix[0] * x + matrix[4] * y + matrix[12]
        val clipY = matrix[1] * x + matrix[5] * y + matrix[13]
        return Vec2((clipX + 1f) * 0.5f * width, (1f - clipY) * 0.5f * height)
    }

    private fun assertClose(expected: Vec2, actual: Vec2, tolerance: Float, message: String) {
        val isClose = abs(expected.x - actual.x) <= tolerance && abs(expected.y - actual.y) <= tolerance
        assertTrue(isClose, "Expected $expected, got $actual: $message")
    }

    private val windows = listOf(Triple(1024, 768, 1f), Triple(1920, 1080, 1f), Triple(2532, 1170, 3f), Triple(2560, 1600, 2f))

    @Test
    fun withoutADesignSizeEverythingIsInPoints() {
        val screen = ScreenMapping()
        screen.update(pixelWidth = 1600, pixelHeight = 1200, pixelDensity = 2f)
        assertNull(screen.fit)
        assertEquals(123.5f, screen.xOf(123.5f))
        assertEquals(1f, screen.scaleX)
        assertEquals(Rect(0f, 0f, 800f, 600f), screen.visibleArea)
        assertEquals(799f, screen.windowRight)
        val camera = Camera()
        screen.applyTo(camera)
        assertEquals(800f, camera.viewportWidth)
        assertEquals(600f, camera.viewportHeight)
        assertEquals(0f, camera.viewportX)
    }

    @Test
    fun theScreenProjectionDrawsADesignPointWhereTheMouseReadsIt() {
        for (mode in ScaleMode.entries) {
            for ((width, height, density) in windows) {
                val screen = ScreenMapping(DesignSize(640, 360, mode))
                screen.update(width, height, density)
                val fit = screen.fit!!
                val matrix = FloatArray(16)
                fit.writeScreenProjection(matrix, width, height)
                for (point in listOf(Vec2(0f, 0f), Vec2(640f, 0f), Vec2(0f, 360f), Vec2(640f, 360f), Vec2(320f, 180f))) {
                    val pixel = pixelOf(matrix, point.x, point.y, width, height)
                    val window = fit.designToWindow(point)
                    assertClose(Vec2(window.x * density, window.y * density), pixel, 0.01f, "$fit at $point")
                    // The mouse at that window point reads the design point back.
                    assertClose(point, Vec2(screen.xOf(window.x), screen.yOf(window.y)), 0.001f, "$fit at $point")
                }
            }
        }
    }

    @Test
    fun theCameraAtZoomOneShowsWorldUnitsAsDesignUnits() {
        for (mode in ScaleMode.entries) {
            for ((width, height, density) in windows) {
                val screen = ScreenMapping(DesignSize(640, 360, mode))
                screen.update(width, height, density)
                val fit = screen.fit!!
                val camera = Camera()
                screen.applyTo(camera)
                camera.lookAt(320f, 180f)
                for (point in listOf(Vec2(0f, 0f), Vec2(640f, 360f), Vec2(-50f, 400f))) {
                    assertClose(point, camera.worldToScreen(point), 0.001f, "$fit at $point")
                }
                val visible = screen.visibleArea
                assertTrue(camera.visibleWidth >= visible.width - 0.001f, "$fit: $camera")
                assertTrue(camera.visibleHeight >= visible.height - 0.001f, "$fit: $camera")
            }
        }
    }

    @Test
    fun theWorldProjectionAgreesWithWorldToScreen() {
        val screen = ScreenMapping(DesignSize(640, 360))
        screen.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f)
        val fit = screen.fit!!
        val camera = Camera(zoom = 2.5f, rotation = 0.7f)
        screen.applyTo(camera)
        camera.lookAt(100f, -40f)
        camera.offsetX = 6f
        camera.offsetY = -3f
        val world = FloatArray(16)
        val screenMatrix = FloatArray(16)
        fit.writeWorldProjection(camera, world, 2532, 1170)
        fit.writeScreenProjection(screenMatrix, 2532, 1170)
        for (point in listOf(Vec2(0f, 0f), Vec2(100f, -40f), Vec2(250f, 80f), Vec2(-300f, 500f))) {
            val onScreen = camera.worldToScreen(point)
            val expected = pixelOf(screenMatrix, onScreen.x, onScreen.y, 2532, 1170)
            assertClose(expected, pixelOf(world, point.x, point.y, 2532, 1170), 0.02f, "$point")
            assertClose(point, camera.screenToWorld(onScreen), 0.001f, "$point")
        }
    }

    @Test
    fun theWindowEdgesForTheMouseAFingerDrivesAreInDesignUnits() {
        val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.FIT))
        // 640 by 400 points: 2 points per unit, 20 points of bar above and below.
        screen.update(pixelWidth = 1280, pixelHeight = 800, pixelDensity = 2f)
        assertEquals(0f, screen.windowLeft)
        assertEquals(-10f, screen.windowTop)
        assertEquals(319.5f, screen.windowRight)
        assertEquals(189.5f, screen.windowBottom)
        assertEquals(0.5f, screen.scaleX)
    }

    @Test
    fun aMinimizedWindowKeepsTheMapping() {
        val screen = ScreenMapping(DesignSize(320, 180))
        screen.update(pixelWidth = 1280, pixelHeight = 720, pixelDensity = 1f)
        val before = screen.fit
        screen.update(pixelWidth = 0, pixelHeight = 0, pixelDensity = 1f)
        assertEquals(before, screen.fit)
    }

    @Test
    fun withoutADesignSizeTheProjectionsAndConversionsAreTheOldOnes() {
        val screen = ScreenMapping()
        screen.update(pixelWidth = 1600, pixelHeight = 1000, pixelDensity = 2f, area = Rect(40f, 0f, 700f, 480f))
        val camera = Camera(zoom = 1.7f, rotation = 0.4f)
        screen.applyTo(camera)
        camera.lookAt(123.25f, -45.5f)
        camera.offsetX = 3f
        camera.offsetY = -2f
        // The matrix and conversions as they were before design sizes, written out.
        val c = cos(camera.rotation)
        val s = sin(camera.rotation)
        val a = 2f * camera.zoom / 800f
        val b = 2f * camera.zoom / 500f
        val centerX = camera.x + camera.offsetX
        val centerY = camera.y + camera.offsetY
        val old = FloatArray(16)
        old[0] = a * c
        old[1] = b * s
        old[4] = a * s
        old[5] = -b * c
        old[10] = 1f
        old[12] = -a * (c * centerX + s * centerY)
        old[13] = -b * (s * centerX - c * centerY)
        old[15] = 1f
        val world = FloatArray(16)
        camera.writeProjection(world)
        assertTrue(old.contentEquals(world), "World projection ${world.toList()}.")
        val oldScreen = floatArrayOf(2f / 800f, 0f, 0f, 0f, 0f, -2f / 500f, 0f, 0f, 0f, 0f, 1f, 0f, -1f, 1f, 0f, 1f)
        val screenMatrix = FloatArray(16)
        writeScreenProjection(screenMatrix, 800f, 500f)
        assertTrue(oldScreen.contentEquals(screenMatrix), "Screen projection ${screenMatrix.toList()}.")
        val point = Vec2(150.5f, -20.25f)
        val dx = point.x - centerX
        val dy = point.y - centerY
        val oldScreenPoint = Vec2(800f * 0.5f + camera.zoom * (c * dx + s * dy), 500f * 0.5f + camera.zoom * (c * dy - s * dx))
        assertEquals(oldScreenPoint, camera.worldToScreen(point))
        val vx = (oldScreenPoint.x - 800f * 0.5f) / camera.zoom
        val vy = (oldScreenPoint.y - 500f * 0.5f) / camera.zoom
        assertEquals(Vec2(centerX + c * vx - s * vy, centerY + s * vx + c * vy), camera.screenToWorld(oldScreenPoint))
        assertEquals(centerX, camera.viewCenterX)
        assertEquals(centerY, camera.viewCenterY)
    }

    /** The area of the reviewer's phone, (177, 0) and 2178 by 1107 pixels of a 2532 by 1170 window at density 3, in points. */
    private val phoneArea = Rect(59f, 0f, 726f, 369f)

    @Test
    fun theViewportIsTheVisibleAreaWhenItIsUnevenAroundTheDesignCenter() {
        val screen = ScreenMapping(DesignSize(640, 360))
        screen.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = phoneArea)
        val visible = screen.visibleArea
        // 3.075 pixels per unit; the design rectangle touches the top, so the visible area reaches 380.5 down and 0 up.
        assertEquals(0f, visible.y)
        assertTrue(abs(visible.height - 1170f / 3.075f) < 0.01f, "$visible")
        val camera = Camera()
        screen.applyTo(camera)
        camera.lookAt(320f, 180f)
        assertTrue(abs(camera.visibleHeight - visible.height) < 0.001f, "$camera")
        assertTrue(abs(camera.visibleWidth - visible.width) < 0.001f, "$camera")
        assertClose(Vec2(320f, 180f), camera.worldToScreen(Vec2(320f, 180f)), 0.001f, "The camera's center is the design center.")
        val top = camera.screenToWorld(Vec2(visible.x, visible.y))
        val bottom = camera.screenToWorld(Vec2(visible.x + visible.width, visible.y + visible.height))
        assertClose(Vec2(visible.x, visible.y), top, 0.001f, "Top-left corner.")
        assertClose(Vec2(visible.x + visible.width, visible.y + visible.height), bottom, 0.001f, "Bottom-right corner.")
        assertTrue(abs(camera.viewCenterY - (visible.y + visible.height * 0.5f)) < 0.001f, "${camera.viewCenterY}")
    }

    @Test
    fun theBoundsClampReachesBothEdgesOfAnUnevenView() {
        val areas = listOf(phoneArea, Rect(59f, 20f, 700f, 349f), Rect(0f, 0f, 844f, 330f))
        for (area in areas) {
            for (zoom in listOf(1f, 2f)) {
                val screen = ScreenMapping(DesignSize(640, 360))
                screen.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = area)
                val visible = screen.visibleArea
                val camera = Camera(zoom = zoom)
                screen.applyTo(camera)
                camera.bounds = Rect(0f, 0f, 3000f, 2000f)
                val right = visible.x + visible.width
                val bottom = visible.y + visible.height
                camera.lookAt(-1000f, -1000f)
                camera.clampToBounds()
                assertClose(Vec2(0f, 0f), camera.screenToWorld(Vec2(visible.x, visible.y)), 0.01f, "$area at zoom $zoom: $camera")
                camera.lookAt(9000f, 9000f)
                camera.clampToBounds()
                assertClose(Vec2(3000f, 2000f), camera.screenToWorld(Vec2(right, bottom)), 0.01f, "$area at zoom $zoom: $camera")
                // Bounds smaller than the view: the view's middle is the bounds' middle.
                camera.bounds = Rect(100f, 100f, 50f, 40f)
                camera.clampToBounds()
                assertClose(Vec2(125f, 120f), Vec2(camera.viewCenterX, camera.viewCenterY), 0.01f, "$area at zoom $zoom: $camera")
            }
        }
    }

    @Test
    fun theViewCenterIsTheWorldPointAtTheViewportMiddleWhenTurned() {
        val screen = ScreenMapping(DesignSize(640, 360))
        screen.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = Rect(59f, 20f, 700f, 349f))
        val camera = Camera(zoom = 1.5f, rotation = 0.6f)
        screen.applyTo(camera)
        camera.lookAt(40f, 70f)
        camera.offsetX = 5f
        val visible = screen.visibleArea
        val middle = camera.screenToWorld(Vec2(visible.x + visible.width * 0.5f, visible.y + visible.height * 0.5f))
        assertClose(middle, Vec2(camera.viewCenterX, camera.viewCenterY), 0.001f, "$camera")
        val world = FloatArray(16)
        val screenMatrix = FloatArray(16)
        screen.fit!!.writeWorldProjection(camera, world, 2532, 1170)
        screen.fit!!.writeScreenProjection(screenMatrix, 2532, 1170)
        for (point in listOf(Vec2(0f, 0f), Vec2(250f, 80f), Vec2(-300f, 500f))) {
            val expected = pixelOf(screenMatrix, camera.worldToScreen(point).x, camera.worldToScreen(point).y, 2532, 1170)
            assertClose(expected, pixelOf(world, point.x, point.y, 2532, 1170), 0.02f, "$point")
        }
    }

    @Test
    fun stretchIntoASmallerAreaShowsMoreOnTheCoveredSide() {
        val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.STRETCH))
        // The bottom 80 points are kept clear: the design is stretched over 1280 by 640 points.
        screen.update(pixelWidth = 1280, pixelHeight = 720, pixelDensity = 1f, area = Rect(0f, 0f, 1280f, 640f))
        val visible = screen.visibleArea
        assertEquals(0f, visible.x)
        assertEquals(0f, visible.y)
        assertEquals(320f, visible.width)
        assertTrue(abs(visible.height - 202.5f) < 0.001f, "The visible area reaches 22.5 units past the design below: $visible.")
        assertEquals(0.25f, screen.scaleX)
        assertTrue(abs(screen.scaleY - 180f / 640f) < 1e-6f, "${screen.scaleY}")
    }

    @Test
    fun aRefitKeepsTheEdgesClear() {
        val screen = ScreenMapping(DesignSize(640, 360))
        screen.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = phoneArea)
        val version = screen.version
        screen.refit(pixelWidth = 2532, pixelHeight = 1170)
        assertEquals(version + 1, screen.version)
        assertEquals(Rect(177f, 0f, 2178f, 1107f), screen.fit!!.fitArea)
        screen.refit(pixelWidth = 1170, pixelHeight = 2532)
        // 59 points left and right and 21 below, now of a window 390 by 844 points.
        assertEquals(Rect(177f, 0f, 816f, 2469f), screen.fit!!.fitArea)
    }
}
