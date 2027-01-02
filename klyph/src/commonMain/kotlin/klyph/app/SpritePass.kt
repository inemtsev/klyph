package klyph.app

import klyph.platform.Color
import klyph.platform.CommandBuffer
import klyph.platform.Cycle
import klyph.platform.FrameCapture
import klyph.platform.GpuDevice
import klyph.platform.GpuTexture
import klyph.platform.TextureFormat
import klyph.platform.TextureUsage
import klyph.platform.Window
import klyph.platform.acquireSwapchainTextureOrElse
import klyph.platform.beginRenderPass
import klyph.platform.blit
import klyph.platform.createTexture
import klyph.platform.recordCaptureOrNull
import klyph.platform.release
import klyph.platform.waitFor
import klyph.render.Camera
import klyph.render.DrawSpace
import klyph.render.QuadBuffer
import klyph.render.SpriteRenderer
import klyph.render.VisibleFill
import klyph.text.extractTexts
import kotlin.time.TimeSource

/**
 * The engine's part of [Phase.RENDER]: clears the target, draws every sprite, `Text` component,
 * particle and `Canvas` quad through a [SpriteRenderer], world-space quads through the app's [Camera], then
 * submits the frame. With a design size whose mode leaves black bars, it clears to black, keeps
 * every draw inside the visible area with a scissor and paints the clear color over that area
 * first, through a [VisibleFill].
 *
 * Owns the renderer, which grows its own capacity when a frame holds more quads than fit, and,
 * for [RenderTarget.OFFSCREEN], the texture frames are drawn into, which it recreates when the
 * window's pixel size changes.
 */
internal class SpritePass(
    private val device: GpuDevice,
    private val window: Window,
    private val target: RenderTarget,
    private val gpuSync: GpuSync,
) : AutoCloseable {
    private val colorFormat: TextureFormat =
        if (target == RenderTarget.OFFSCREEN) TextureFormat.RGBA8 else device.swapchainFormat(window)
    private val renderer = SpriteRenderer(device, colorFormat)
    private var offscreenTexture: GpuTexture? = null
    private var offscreenWidth = 0
    private var offscreenHeight = 0

    /** The window's drawable width in pixels, kept current by [resize]; the offscreen texture's size. */
    private var pixelWidth = window.pixelWidth

    /** The window's drawable height in pixels, kept current by [resize]; the offscreen texture's size. */
    private var pixelHeight = window.pixelHeight

    /** Glyph quads of the world's `Text` components and quads of its particles, refilled every frame. */
    private val textQuads = QuadBuffer()

    /** The projections, and the fill and scissor of a design size with bars; its density kept current by [updateDensity]. */
    private val view = FrameView(device, window.pixelDensity)

    /** Number of quads the last [render] drew: sprites, text glyphs and canvas items. */
    var spriteCount: Int = 0
        private set

    /** Number of draw calls the last [render] issued. */
    var drawCallCount: Int = 0
        private set

    /** Whether the last [render] had a drawable target (`false` while minimized). */
    var wasDrawn: Boolean = false
        private set

    /** Notes that the window's drawable area is now [width] by [height] pixels. */
    fun resize(width: Int, height: Int) {
        pixelWidth = width
        pixelHeight = height
    }

    /** Notes that the window's pixel density is now [density]. */
    fun updateDensity(density: Float) {
        view.pixelDensity = density
    }

    /**
     * Draws the world of [app] and its `Text` components through its camera, then the quads queued
     * on its canvas, over its clear color and submits the frame, adding the time of each step to
     * its stats. Entities marked `Interpolated` are drawn `Time.fixedStepAlpha` of the way from
     * their transform at the start of the last fixed step to their current one. While the window
     * has no target to draw into (minimized), skips extraction and drawing and only submits the
     * frame. Empties and closes the canvas in every case, also when drawing throws.
     *
     * Without a design size, [DrawSpace.BACKGROUND] and [DrawSpace.SCREEN] quads are drawn with a
     * projection of the target's size in points: its pixel size divided by the window's pixel
     * density. With one they are drawn through the app's design mapping. The camera is read as it
     * is, so the engine clamps it to its bounds before it calls this; the renderer places the
     * sprites with a [klyph.render.ParallaxLayer] from it.
     */
    fun render(app: App) {
        try {
            draw(app)
        } finally {
            app.canvas.finish()
        }
    }

    private fun draw(app: App) {
        val stats = app.stats
        val clock = TimeSource.Monotonic
        var mark = clock.markNow()

        val commands = device.acquireCommandBuffer()
        // A flag, since a GpuTexture? that holds the acquired texture is an object in every frame on the JVM.
        var isSwapchainAcquired = false
        var submitted = false
        try {
            val acquired = acquireTarget(commands) {
                stats.add(FrameStats.ACQUISITION, (clock.markNow() - mark).inWholeNanoseconds)
                textQuads.clear()
                // SDL owns the command buffer once cancel is called, whether or not it throws.
                submitted = true
                commands.cancel()
                wasDrawn = false
                spriteCount = 0
                drawCallCount = 0
                return
            }
            isSwapchainAcquired = target == RenderTarget.WINDOW
            var now = clock.markNow()
            stats.add(FrameStats.ACQUISITION, (now - mark).inWholeNanoseconds)
            mark = now

            textQuads.clear()
            wasDrawn = true
            // The swapchain can lag a resize by a frame; the frame is drawn, and input read, with one size.
            if (target == RenderTarget.WINDOW) view.fitTo(app, drawableWidth, drawableHeight)

            val alpha = app.time.fixedStepAlpha
            app.world.extractTexts(alpha, textQuads)
            val count = renderer.extract(app.world, app.camera, alpha, textQuads, app.canvas.quads)
            spriteCount = count
            now = clock.markNow()
            stats.add(FrameStats.EXTRACTION, (now - mark).inWholeNanoseconds)
            mark = now

            val capture = recordFrame(commands, acquired, app, count)
            // SDL owns the buffer from the submit call on, whether or not submit or waitFor throws.
            submitted = true
            submitFrame(commands, capture, clock, mark, stats)
        } finally {
            if (!submitted) {
                // SDL forbids cancelling a command buffer once a swapchain texture has been acquired into it.
                if (isSwapchainAcquired) commands.submit() else commands.cancel()
            }
        }
    }

    private fun recordFrame(commands: CommandBuffer, acquired: GpuTexture, app: App, count: Int): FrameCapture? {
        val captureWindow = target == RenderTarget.WINDOW && window.hasQueuedCapture
        val targetWidth = drawableWidth
        val targetHeight = drawableHeight
        val renderTarget = if (captureWindow) ensureOffscreenTexture(targetWidth, targetHeight) ?: acquired else acquired

        // A design size with bars clears to black and paints the clear color over the visible area alone.
        val fit = app.screen.fit
        val visibleFill = view.fillOrNull(fit, app.clearColor, app.canvas.whitePixel)
        val hasDraws = count > 0 || visibleFill != null
        if (hasDraws) renderer.upload(commands, visibleFill)
        val targetCycle = if (target == RenderTarget.OFFSCREEN && gpuSync == GpuSync.NONE) Cycle.CYCLE else Cycle.KEEP
        val pass = commands.beginRenderPass(renderTarget, if (visibleFill != null) Color.BLACK else app.clearColor, targetCycle)
        var calls = 0
        if (hasDraws) {
            view.writeProjections(app.camera, fit, targetWidth, targetHeight)
            view.scissor(pass, fit, targetWidth, targetHeight)
            calls = renderer.draw(commands, pass, view.screenProjection, view.worldProjection, visibleFill)
        }
        pass.end()
        if (captureWindow && renderTarget != acquired) {
            commands.blit(renderTarget, acquired, targetWidth, targetHeight)
        }
        drawCallCount = calls
        return recordCapture(commands, renderTarget)
    }

    private fun submitFrame(
        commands: CommandBuffer,
        capture: FrameCapture?,
        clock: TimeSource.Monotonic,
        start: TimeSource.Monotonic.ValueTimeMark,
        stats: FrameStats,
    ) {
        if (gpuSync == GpuSync.WAIT_EACH_FRAME || capture != null) {
            val fence = commands.submitAndAcquireFence()
            val now = clock.markNow()
            stats.add(FrameStats.RECORDING, (now - start).inWholeNanoseconds)
            try {
                device.waitFor(fence)
            } finally {
                device.release(fence)
            }
            // The read-back is mapped and written to disk here, so a capture's cost counts as GPU wait.
            capture?.save()
            stats.add(FrameStats.GPU_WAIT, now.elapsedNow().inWholeNanoseconds)
        } else {
            commands.submit()
            stats.add(FrameStats.RECORDING, start.elapsedNow().inWholeNanoseconds)
        }
    }

    private val drawableWidth: Int
        get() = if (target == RenderTarget.WINDOW && window.swapchainPixelWidth > 0) window.swapchainPixelWidth else pixelWidth

    private val drawableHeight: Int
        get() = if (target == RenderTarget.WINDOW && window.swapchainPixelHeight > 0) window.swapchainPixelHeight else pixelHeight

    /**
     * Records a read-back of [texture] into [commands] when `Window.capture` has queued one, and
     * returns it, or returns `null`. With nothing queued this is one check of the window's queue.
     */
    private fun recordCapture(commands: CommandBuffer, texture: GpuTexture): FrameCapture? {
        val width = if (offscreenTexture != null && texture == offscreenTexture) offscreenWidth else pixelWidth
        val height = if (offscreenTexture != null && texture == offscreenTexture) offscreenHeight else pixelHeight
        return commands.recordCaptureOrNull(device, window, texture, width, height, colorFormat)
    }

    /**
     * Returns the texture to draw this frame into: the offscreen texture, recreated if the window
     * changed size, or the swapchain texture. While the window is minimized there is none, and it
     * returns what [onUnavailable] does.
     */
    private inline fun acquireTarget(commands: CommandBuffer, onUnavailable: () -> GpuTexture): GpuTexture {
        if (target == RenderTarget.WINDOW) return commands.acquireSwapchainTextureOrElse(window, onUnavailable)
        return ensureOffscreenTexture(pixelWidth, pixelHeight) ?: onUnavailable()
    }

    private fun ensureOffscreenTexture(width: Int, height: Int): GpuTexture? {
        val existing = offscreenTexture
        return when {
            existing != null && offscreenWidth == width && offscreenHeight == height -> existing
            width <= 0 || height <= 0 -> null
            else -> {
                existing?.let { device.release(it) }
                device.createTexture(width, height, colorFormat, TextureUsage.RENDER_TARGET).also {
                    offscreenTexture = it
                    offscreenWidth = width
                    offscreenHeight = height
                }
            }
        }
    }

    override fun close() {
        offscreenTexture?.let { device.release(it) }
        offscreenTexture = null
        view.close()
        renderer.close()
    }

    override fun toString(): String =
        "SpritePass(target=$target, gpuSync=$gpuSync, renderer=$renderer, size=${pixelWidth}x$pixelHeight)"
}
