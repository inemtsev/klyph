package klyph.render

import klyph.math.Rect
import klyph.math.Vec2
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/**
 * How [designSize] fits a window of [pixelWidth] by [pixelHeight] physical pixels at
 * [pixelDensity] pixels per point, when the design rectangle must lie inside [fitArea]: the scale,
 * where the design rectangle lies and what part of the window a game sees. [ScreenMapping] makes
 * one whenever the window or the area changes; [visibleAreaOf] makes one for a whole window.
 *
 * [pixelScaleX] and [pixelScaleY] are the physical pixels one design unit covers: the same along
 * both axes in every mode but [ScaleMode.STRETCH], and a whole number in [ScaleMode.INTEGER] for an
 * area at least as large as the design size. The design rectangle is centered in [fitArea] and its
 * top-left corner lies on a whole pixel, except in [ScaleMode.STRETCH], where it covers the area.
 * [visibleArea] is the part of the window a game sees, in design units, as `Window.visibleArea`
 * gives it: in [ScaleMode.EXPAND] and [ScaleMode.STRETCH] the whole window, so it reaches past the
 * design rectangle where the window does, and in [ScaleMode.FIT] and [ScaleMode.INTEGER] the design
 * rectangle, with bars over the rest of the window.
 *
 * Two fits are equal when they were made from equal values. [toString] prints the design size, the
 * window, the fit area, the scale and the visible area.
 *
 * @throws IllegalArgumentException if [pixelWidth] or [pixelHeight] is not positive, [pixelDensity]
 *   is not a positive finite number, or [fitArea] is empty.
 */
internal class DesignFit(
    /** The design size this fit scales. */
    val designSize: DesignSize,
    /** Width of the window's drawable area in physical pixels. */
    val pixelWidth: Int,
    /** Height of the window's drawable area in physical pixels. */
    val pixelHeight: Int,
    /** Physical pixels per window point, as `Window.pixelDensity` gives it. */
    val pixelDensity: Float,
    /** The part of the window, in physical pixels from its top-left corner, that the design rectangle is fitted into. */
    val fitArea: Rect,
) {
    /** Physical pixels one design unit covers across. */
    val pixelScaleX: Float

    /** Physical pixels one design unit covers down. */
    val pixelScaleY: Float

    /** The window pixel, from the left, at which design x 0 lies. */
    val originX: Float

    /** The window pixel, from the top, at which design y 0 lies. */
    val originY: Float

    /**
     * The part of the window a game sees, in design units. [ScaleMode.EXPAND] and
     * [ScaleMode.STRETCH] give the whole window, which reaches past the design rectangle on a side
     * where the window does; [ScaleMode.FIT] and [ScaleMode.INTEGER] give the design rectangle, (0,
     * 0) to the design size, with bars outside it. An edge that lies within half a pixel of the
     * design rectangle's edge is that edge, so a window of the design size's own shape gives the
     * design rectangle exactly.
     */
    val visibleArea: Rect

    /** Whether black bars cover a part of the window, as in [ScaleMode.FIT] and [ScaleMode.INTEGER] when the shapes differ. */
    val hasBars: Boolean

    /** Left edge in whole pixels of the part of the window drawn into; the bars lie outside it. */
    val clipX: Int

    /** Top edge in whole pixels of the part of the window drawn into. */
    val clipY: Int

    /** Width in whole pixels of the part of the window drawn into. */
    val clipWidth: Int

    /** Height in whole pixels of the part of the window drawn into. */
    val clipHeight: Int

    init {
        require(pixelWidth > 0 && pixelHeight > 0) { "Window size ${pixelWidth}x$pixelHeight pixels is not positive." }
        require(pixelDensity > 0f && pixelDensity.isFinite()) { "Pixel density $pixelDensity is not a positive finite number." }
        require(fitArea.width > 0f && fitArea.height > 0f) { "Fit area $fitArea is empty." }
        val designWidth = designSize.width.toFloat()
        val designHeight = designSize.height.toFloat()
        val fitScale = min(fitArea.width / designWidth, fitArea.height / designHeight)
        val mode = designSize.scaleMode
        when (mode) {
            ScaleMode.EXPAND, ScaleMode.FIT -> {
                pixelScaleX = fitScale
                pixelScaleY = fitScale
            }
            ScaleMode.INTEGER -> {
                val whole = floor(fitScale)
                pixelScaleX = if (whole >= 1f) whole else fitScale
                pixelScaleY = pixelScaleX
            }
            ScaleMode.STRETCH -> {
                pixelScaleX = fitArea.width / designWidth
                pixelScaleY = fitArea.height / designHeight
            }
        }
        if (mode == ScaleMode.STRETCH) {
            originX = fitArea.x
            originY = fitArea.y
        } else {
            originX = wholePixelOf(fitArea.x + (fitArea.width - designWidth * pixelScaleX) * 0.5f)
            originY = wholePixelOf(fitArea.y + (fitArea.height - designHeight * pixelScaleY) * 0.5f)
        }
        if (mode == ScaleMode.FIT || mode == ScaleMode.INTEGER) {
            visibleArea = Rect(0f, 0f, designWidth, designHeight)
            val left = wholePixelOf(originX).toInt().coerceIn(0, pixelWidth)
            val top = wholePixelOf(originY).toInt().coerceIn(0, pixelHeight)
            val right = wholePixelOf(originX + designWidth * pixelScaleX).toInt().coerceIn(left, pixelWidth)
            val bottom = wholePixelOf(originY + designHeight * pixelScaleY).toInt().coerceIn(top, pixelHeight)
            clipX = left
            clipY = top
            clipWidth = right - left
            clipHeight = bottom - top
        } else {
            val left = designEdgeOf(-originX / pixelScaleX, designWidth, pixelScaleX)
            val top = designEdgeOf(-originY / pixelScaleY, designHeight, pixelScaleY)
            val right = designEdgeOf((pixelWidth - originX) / pixelScaleX, designWidth, pixelScaleX)
            val bottom = designEdgeOf((pixelHeight - originY) / pixelScaleY, designHeight, pixelScaleY)
            visibleArea = Rect(left, top, right - left, bottom - top)
            clipX = 0
            clipY = 0
            clipWidth = pixelWidth
            clipHeight = pixelHeight
        }
        hasBars = clipX > 0 || clipY > 0 || clipWidth < pixelWidth || clipHeight < pixelHeight
    }

    /** Returns the design point at the window [point], in points from the window's top-left corner; [designToWindow] is the inverse. */
    fun windowToDesign(point: Vec2): Vec2 = Vec2(designXOf(point.x), designYOf(point.y))

    /** Returns the window point, in points from the window's top-left corner, at which the design [point] is drawn. */
    fun designToWindow(point: Vec2): Vec2 =
        Vec2((point.x * pixelScaleX + originX) / pixelDensity, (point.y * pixelScaleY + originY) / pixelDensity)

    /**
     * Writes the scissor rectangle of a target of [targetWidth] by [targetHeight] pixels into the
     * first four elements of [destination], as left, top, width and height in whole pixels: the
     * part without bars, cut to the target, empty but never negative when nothing of it is inside.
     * Allocates nothing.
     */
    fun writeScissor(targetWidth: Int, targetHeight: Int, destination: IntArray) {
        val left = clipX.coerceIn(0, targetWidth)
        val top = clipY.coerceIn(0, targetHeight)
        destination[0] = left
        destination[1] = top
        destination[2] = (clipX + clipWidth).coerceIn(left, targetWidth) - left
        destination[3] = (clipY + clipHeight).coerceIn(top, targetHeight) - top
    }

    /** Returns the design x at window x [pointX] in points. */
    fun designXOf(pointX: Float): Float = (pointX * pixelDensity - originX) / pixelScaleX

    /** Returns the design y at window y [pointY] in points. */
    fun designYOf(pointY: Float): Float = (pointY * pixelDensity - originY) / pixelScaleY

    override fun equals(other: Any?): Boolean =
        other is DesignFit && designSize == other.designSize && pixelWidth == other.pixelWidth &&
            pixelHeight == other.pixelHeight && pixelDensity.equals(other.pixelDensity) && fitArea == other.fitArea

    override fun hashCode(): Int {
        var result = designSize.hashCode()
        result = 31 * result + pixelWidth
        result = 31 * result + pixelHeight
        result = 31 * result + pixelDensity.hashCode()
        result = 31 * result + fitArea.hashCode()
        return result
    }

    override fun toString(): String =
        "DesignFit(designSize=$designSize, window=${pixelWidth}x$pixelHeight pixels at density $pixelDensity, " +
            "fitArea=$fitArea, pixelScale=${pixelScaleX}x$pixelScaleY, visibleArea=$visibleArea)"
}

/** Returns [pixel] rounded to the nearest whole pixel, a half going up. */
private fun wholePixelOf(pixel: Float): Float = floor(pixel + 0.5f)

/**
 * Returns [edge], a visible edge in design units, as 0 or [size] when it lies within half a pixel
 * of the design rectangle's edge at [pixelScale] pixels per unit, and as it is otherwise, with
 * `-0.0` turned into 0.
 */
private fun designEdgeOf(edge: Float, size: Float, pixelScale: Float): Float {
    val halfPixel = 0.5f / pixelScale
    return when {
        abs(edge) < halfPixel -> 0f
        abs(edge - size) < halfPixel -> size
        else -> edge + 0f
    }
}
