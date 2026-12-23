package klyph.render

import klyph.math.Rect
import klyph.platform.Window
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Maps the window onto screen units, the units of [DrawSpace.SCREEN]: window points without a
 * [designSize], design units with one. The engine updates it from the window's pixel size, density
 * and safe area, the area the design rectangle is fitted into, whenever one of them changes, and
 * [Input][klyph.input.Input] converts every mouse and finger position through it as the event comes
 * in, so everything after the intake is in screen units.
 *
 * Without a design size the mapping is the identity: [xOf] and [yOf] return their argument, and
 * the camera's viewport is the window's size in points, as it always was.
 */
internal class ScreenMapping(
    /** The game's design size, or `null` for screen units that are window points. */
    val designSize: DesignSize? = null,
) {
    /** How [designSize] fits the window now, or `null` without a design size or before the first [update]. */
    var fit: DesignFit? = null
        private set

    /** Counts the changes of the mapping, so [Input][klyph.input.Input] knows to convert what it holds again. */
    var version: Int = 0
        private set

    /** Screen units per window point across; a screen x is `pointX * scaleX + offsetX`. */
    var scaleX: Float = 1f
        private set

    /** Screen units per window point down; a screen y is `pointY * scaleY + offsetY`. */
    var scaleY: Float = 1f
        private set

    /** The screen x of window x 0. */
    var offsetX: Float = 0f
        private set

    /** The screen y of window y 0. */
    var offsetY: Float = 0f
        private set

    /** The screen x of the window's left edge. */
    var windowLeft: Float = 0f
        private set

    /** The screen y of the window's top edge. */
    var windowTop: Float = 0f
        private set

    /** The screen x one point short of the window's right edge, the furthest the mouse a finger drives goes; infinite before [update]. */
    var windowRight: Float = Float.POSITIVE_INFINITY
        private set

    /** The screen y one point short of the window's bottom edge; infinite before [update]. */
    var windowBottom: Float = Float.POSITIVE_INFINITY
        private set

    /** The part of the window a game sees, in screen units, as `Window.visibleArea` returns it. */
    var visibleArea: Rect = Rect(0f, 0f, 0f, 0f)
        private set

    /** The window's width in points as of the last fit, 0 before the first. */
    var pointWidth: Float = 0f
        private set

    /** The window's height in points as of the last fit, 0 before the first. */
    var pointHeight: Float = 0f
        private set

    /** The left edge of the area kept clear, the safe area, in window points, as the last [update] gave it. */
    val safeLeft: Float get() = insetLeft

    /** The top edge of the safe area in window points. */
    val safeTop: Float get() = insetTop

    /** The right edge of the safe area in window points, for the window's size as of the last fit. */
    val safeRight: Float get() = pointWidth - insetRight

    /** The bottom edge of the safe area in window points, for the window's size as of the last fit. */
    val safeBottom: Float get() = pointHeight - insetBottom

    private var density = 1f

    // How far the area to fit into lies inside each edge of the window, in points, kept so that
    // [refit] can fit a window of a new size with the same edges kept clear.
    private var insetLeft = 0f
    private var insetTop = 0f
    private var insetRight = 0f
    private var insetBottom = 0f

    private var viewportX = 0f
    private var viewportY = 0f
    private var viewportWidth = 1f
    private var viewportHeight = 1f
    private var centerShiftX = 0f
    private var centerShiftY = 0f

    /** Returns the screen x at window x [pointX] in points. */
    fun xOf(pointX: Float): Float = pointX * scaleX + offsetX

    /** Returns the screen y at window y [pointY] in points. */
    fun yOf(pointY: Float): Float = pointY * scaleY + offsetY

    /**
     * Recomputes the mapping for a window whose drawable area is [pixelWidth] by [pixelHeight]
     * pixels at [pixelDensity] pixels per point, with the design rectangle fitted into [area], in
     * window points from the window's top-left corner: the unit of `Window.width` and of SDL's safe
     * area, so the engine passes what the window reports as it is: the safe area, on every resize,
     * density change and safe area change. A size that is not positive, as a minimized window reports, keeps the mapping as
     * it was. An area that reaches past the window is cut to it, and one with nothing left is the
     * whole window. Without a design size [area] plays no part.
     */
    fun update(pixelWidth: Int, pixelHeight: Int, pixelDensity: Float, area: Rect) {
        if (pixelWidth <= 0 || pixelHeight <= 0) return
        val density = if (pixelDensity > 0f && pixelDensity.isFinite()) pixelDensity else 1f
        val pointWidth = pointsOf(pixelWidth, density)
        val pointHeight = pointsOf(pixelHeight, density)
        val left = area.x.coerceIn(0f, pointWidth)
        val top = area.y.coerceIn(0f, pointHeight)
        val right = (area.x + area.width).coerceIn(left, pointWidth)
        val bottom = (area.y + area.height).coerceIn(top, pointHeight)
        val isEmpty = right <= left || bottom <= top
        insetLeft = if (isEmpty) 0f else left
        insetTop = if (isEmpty) 0f else top
        insetRight = if (isEmpty) 0f else pointWidth - right
        insetBottom = if (isEmpty) 0f else pointHeight - bottom
        refit(pixelWidth, pixelHeight, density)
    }

    /**
     * Recomputes the mapping for a drawable area of [pixelWidth] by [pixelHeight] pixels, keeping the
     * density and the edges the last [update] kept clear, as the sprite pass does when the target it
     * acquired is not the size the last resize reported. A size that is not positive changes nothing.
     */
    fun refit(pixelWidth: Int, pixelHeight: Int, pixelDensity: Float = density) {
        if (pixelWidth <= 0 || pixelHeight <= 0) return
        density = pixelDensity
        version++
        val pointWidth = pointsOf(pixelWidth, pixelDensity)
        val pointHeight = pointsOf(pixelHeight, pixelDensity)
        this.pointWidth = pointWidth
        this.pointHeight = pointHeight
        val design = designSize
        if (design == null) {
            visibleArea = Rect(0f, 0f, pointWidth, pointHeight)
            windowRight = max(pointWidth - 1f, 0f)
            windowBottom = max(pointHeight - 1f, 0f)
            viewportWidth = pointWidth
            viewportHeight = pointHeight
            return
        }
        val fit = DesignFit(design, pixelWidth, pixelHeight, pixelDensity, areaOf(pixelWidth, pixelHeight, pixelDensity))
        this.fit = fit
        scaleX = pixelDensity / fit.pixelScaleX
        scaleY = pixelDensity / fit.pixelScaleY
        offsetX = -fit.originX / fit.pixelScaleX
        offsetY = -fit.originY / fit.pixelScaleY
        windowLeft = xOf(0f)
        windowTop = yOf(0f)
        windowRight = max(xOf(pointWidth - 1f), windowLeft)
        windowBottom = max(yOf(pointHeight - 1f), windowTop)
        val visible = fit.visibleArea
        visibleArea = visible
        // The viewport is the visible area; the camera's center appears at the design rectangle's
        // center, which is not the viewport's middle when the visible area is uneven around it.
        viewportX = visible.x
        viewportY = visible.y
        viewportWidth = max(visible.width, MIN_VIEWPORT)
        viewportHeight = max(visible.height, MIN_VIEWPORT)
        centerShiftX = design.width * 0.5f - (visible.x + visible.width * 0.5f)
        centerShiftY = design.height * 0.5f - (visible.y + visible.height * 0.5f)
    }

    /**
     * Returns the area the design rectangle is fitted into, in pixels, for a drawable area of
     * [pixelWidth] by [pixelHeight] pixels at [pixelDensity]: the window less the kept insets, each
     * edge cut to the window, so the area never reaches past it, and the whole window when the
     * insets leave nothing, as after a shrink that the new safe area has not yet followed.
     */
    private fun areaOf(pixelWidth: Int, pixelHeight: Int, pixelDensity: Float): Rect {
        val width = pixelWidth.toFloat()
        val height = pixelHeight.toFloat()
        val left = (insetLeft * pixelDensity).coerceIn(0f, width)
        val top = (insetTop * pixelDensity).coerceIn(0f, height)
        val right = (width - insetRight * pixelDensity).coerceIn(left, width)
        val bottom = (height - insetBottom * pixelDensity).coerceIn(top, height)
        if (right <= left || bottom <= top) return Rect(0f, 0f, width, height)
        return Rect(left, top, right - left, bottom - top)
    }

    /**
     * Gives [camera] the viewport of the current mapping. Without a design size it is the window's
     * size in points from (0, 0), with the camera's center in its middle; with one it is the visible
     * area, with the camera's center at the design rectangle's center.
     */
    fun applyTo(camera: Camera) {
        camera.viewportWidth = viewportWidth
        camera.viewportHeight = viewportHeight
        camera.viewportX = viewportX
        camera.viewportY = viewportY
        camera.centerShiftX = centerShiftX
        camera.centerShiftY = centerShiftY
    }

    /**
     * Gives [window] the visible area of the current mapping, which `Window.visibleArea` returns,
     * and the scale and offset through which `Window.safeArea` maps the points the system reports,
     * cut to the visible area with a design size.
     */
    fun applyTo(window: Window) {
        val visible = visibleArea
        window.visibleX = visible.x
        window.visibleY = visible.y
        window.visibleWidth = visible.width
        window.visibleHeight = visible.height
        window.screenScaleX = scaleX
        window.screenScaleY = scaleY
        window.screenOffsetX = offsetX
        window.screenOffsetY = offsetY
        window.isSafeAreaClipped = designSize != null
    }

    override fun toString(): String = "ScreenMapping(designSize=$designSize, visibleArea=$visibleArea, fit=$fit)"
}

/**
 * Returns [pixels] in points at [density] pixels per point, at least 1, the size the sprite pass
 * gives [DrawSpace.SCREEN] without a design size, so the camera's viewport and the screen
 * projection agree.
 */
internal fun pointsOf(pixels: Int, density: Float): Float = (pixels / density).coerceAtLeast(1f)

/** The least viewport side the mapping gives the camera, which needs a positive viewport. */
private const val MIN_VIEWPORT = 1f

/**
 * Writes the projection of [DrawSpace.SCREEN] and [DrawSpace.BACKGROUND] with this fit into the
 * first 16 elements of [destination], column-major: design point (0, 0) maps to the design
 * rectangle's corner in a target of [targetWidth] by [targetHeight] pixels. Allocates nothing.
 */
internal fun DesignFit.writeScreenProjection(destination: FloatArray, targetWidth: Int, targetHeight: Int) {
    require(destination.size >= 16) { "Projection destination size ${destination.size} is less than 16." }
    destination.fill(0f, 0, 16)
    destination[0] = 2f * pixelScaleX / targetWidth
    destination[5] = -2f * pixelScaleY / targetHeight
    destination[10] = 1f
    destination[12] = 2f * originX / targetWidth - 1f
    destination[13] = 1f - 2f * originY / targetHeight
    destination[15] = 1f
}

/**
 * Writes the view-projection matrix of [camera] seen through this fit into the first 16 elements
 * of [destination], column-major: the camera's view in design units, as [worldToScreen] gives it,
 * followed by [writeScreenProjection]'s matrix, for a target of [targetWidth] by [targetHeight]
 * pixels. Allocates nothing.
 */
internal fun DesignFit.writeWorldProjection(camera: Camera, destination: FloatArray, targetWidth: Int, targetHeight: Int) {
    require(destination.size >= 16) { "Projection destination size ${destination.size} is less than 16." }
    val kx = 2f * pixelScaleX / targetWidth
    val mx = 2f * originX / targetWidth - 1f
    val ky = -2f * pixelScaleY / targetHeight
    val my = 1f - 2f * originY / targetHeight
    val c = cos(camera.rotation)
    val s = sin(camera.rotation)
    val zoom = camera.zoom
    val centerX = camera.x + camera.offsetX
    val centerY = camera.y + camera.offsetY
    // The screen point the camera's center appears at.
    val screenX = camera.screenCenterX
    val screenY = camera.screenCenterY
    // screen = center on screen + zoom * rotated (world - center); clip = k * screen + m on each axis.
    destination.fill(0f, 0, 16)
    destination[0] = kx * zoom * c
    destination[1] = -ky * zoom * s
    destination[4] = kx * zoom * s
    destination[5] = ky * zoom * c
    destination[10] = 1f
    destination[12] = kx * (screenX - zoom * (c * centerX + s * centerY)) + mx
    destination[13] = ky * (screenY - zoom * (c * centerY - s * centerX)) + my
    destination[15] = 1f
}
