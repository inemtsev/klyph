package klyph.render

import klyph.math.Rect

/** Updates the mapping for a whole window of [pixelWidth] by [pixelHeight] pixels, as the engine does today. */
internal fun ScreenMapping.update(pixelWidth: Int, pixelHeight: Int, pixelDensity: Float) {
    val density = if (pixelDensity > 0f && pixelDensity.isFinite()) pixelDensity else 1f
    update(pixelWidth, pixelHeight, pixelDensity, Rect(0f, 0f, pointsOf(pixelWidth, density), pointsOf(pixelHeight, density)))
}

/** Returns the fit of [designSize] into a whole window of [pixelWidth] by [pixelHeight] pixels. */
internal fun DesignFit(designSize: DesignSize, pixelWidth: Int, pixelHeight: Int, pixelDensity: Float = 1f): DesignFit =
    DesignFit(designSize, pixelWidth, pixelHeight, pixelDensity, Rect(0f, 0f, pixelWidth.toFloat(), pixelHeight.toFloat()))
