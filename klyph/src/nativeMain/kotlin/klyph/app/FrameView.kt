package klyph.app

import klyph.platform.Color
import klyph.platform.GpuDevice
import klyph.platform.RenderPass
import klyph.platform.setScissor
import klyph.render.Camera
import klyph.render.DesignFit
import klyph.render.DrawSpace
import klyph.render.TextureRegion
import klyph.render.clampToBounds
import klyph.render.VisibleFill
import klyph.render.writeProjection
import klyph.render.writeScreenProjection
import klyph.render.writeWorldProjection

/**
 * How the sprite pass maps screen units and the world onto its target in a frame: the two
 * projections and, for a design size that leaves bars, the fill and the scissor that keep the
 * drawing inside the visible area. Without a design size the projections are in points, as the
 * engine drew before design sizes, and nothing else is used. Writing it allocates nothing.
 */
internal class FrameView(device: GpuDevice, pixelDensity: Float) : AutoCloseable {
    /** The window's pixel density, kept current by the sprite pass; used without a design size only. */
    var pixelDensity: Float = pixelDensity

    /** The projection of [DrawSpace.BACKGROUND] and [DrawSpace.SCREEN], written every frame. */
    val screenProjection = FloatArray(PROJECTION_FLOATS)

    /** The camera's projection of [DrawSpace.WORLD], written every frame. */
    val worldProjection = FloatArray(PROJECTION_FLOATS)

    /** The clear color over the visible area, for a design size with bars. */
    private val fill = VisibleFill(device)

    /** The scissor's left, top, width and height in pixels, rewritten every frame with bars. */
    private val scissorRect = IntArray(SCISSOR_INTS)

    /**
     * Fits [app]'s design size to the target of [targetWidth] by [targetHeight] pixels that the
     * frame is drawn into, when the last resize reported another size, as the swapchain can lag a
     * live resize by a frame. The camera, the window's visible area and, from the next event on,
     * the input then follow the size actually drawn, so drawing and input agree. Does nothing
     * without a design size or when the sizes agree, which is every frame but such a one.
     */
    fun fitTo(app: App, targetWidth: Int, targetHeight: Int) {
        val screen = app.screen
        val fit = screen.fit ?: return
        if (fit.pixelWidth == targetWidth && fit.pixelHeight == targetHeight) return
        screen.refit(targetWidth, targetHeight)
        screen.applyTo(app.camera)
        screen.applyTo(app.window)
        app.camera.clampToBounds()
    }

    /**
     * Returns the fill that paints [clearColor] over the visible area, through [region], when [fit]
     * leaves bars, set up for this frame; returns `null` without a design size or bars.
     */
    fun fillOrNull(fit: DesignFit?, clearColor: Color, region: TextureRegion): VisibleFill? {
        if (fit == null || !fit.hasBars) return null
        fill.set(fit.visibleArea, clearColor, region)
        return fill
    }

    /**
     * Writes [screenProjection] and [worldProjection] for a target of [targetWidth] by
     * [targetHeight] pixels: in points through [camera] without a design size, when [fit] is
     * `null`, and through [fit] with one.
     */
    fun writeProjections(camera: Camera, fit: DesignFit?, targetWidth: Int, targetHeight: Int) {
        if (fit == null) {
            val density = pixelDensity
            writeScreenProjection(screenProjection, (targetWidth / density).coerceAtLeast(1f), (targetHeight / density).coerceAtLeast(1f))
            camera.writeProjection(worldProjection)
        } else {
            fit.writeScreenProjection(screenProjection, targetWidth, targetHeight)
            fit.writeWorldProjection(camera, worldProjection, targetWidth, targetHeight)
        }
    }

    /**
     * Keeps the draws that follow in [pass] inside the part of the window [fit] leaves without
     * bars, cut to a target of [targetWidth] by [targetHeight] pixels. Does nothing without bars.
     */
    fun scissor(pass: RenderPass, fit: DesignFit?, targetWidth: Int, targetHeight: Int) {
        if (fit == null || !fit.hasBars) return
        val rect = scissorRect
        fit.writeScissor(targetWidth, targetHeight, rect)
        pass.setScissor(rect[0], rect[1], rect[2], rect[3])
    }

    override fun close() {
        fill.close()
    }

    override fun toString(): String = "FrameView(pixelDensity=$pixelDensity, fill=$fill)"

    private companion object {
        /** Floats in a projection uniform block: a 4x4 matrix. */
        const val PROJECTION_FLOATS = 16

        /** Ints in a scissor rectangle: left, top, width and height. */
        const val SCISSOR_INTS = 4
    }
}
