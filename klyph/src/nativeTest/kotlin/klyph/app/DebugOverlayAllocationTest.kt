package klyph.app

import klyph.input.allocationsOf
import klyph.render.Canvas
import klyph.render.DesignSize
import klyph.render.ScaleMode
import klyph.render.ScreenMapping
import klyph.render.Texture
import klyph.render.update
import klyph.text.BuiltInFont
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** The part of [DebugOverlayTest] that counts objects with the garbage collector, which only Kotlin/Native has. */
class DebugOverlayAllocationTest {
    private val builtIn = BuiltInFont.over(Texture(BuiltInFont.ATLAS_WIDTH, BuiltInFont.ATLAS_HEIGHT))
    private val font = builtIn.font

    /**
     * Drawing the overlay, with and without a design size, makes no object once its buffers have
     * grown. The count is the garbage collector's, as in klyph-physics' `AllocationTest`; the
     * drawing needs no window, only the quads it queues.
     */
    @Test
    fun drawAllocatesNothingOnceTheBuffersHaveGrown() {
        val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.FIT))
        screen.update(pixelWidth = 1280, pixelHeight = 800, pixelDensity = 2f)
        val stats = publishedStats()
        val canvas = Canvas(builtIn.whitePixel)
        val frames = 2_000
        for (overlay in listOf(DebugOverlay(), DebugOverlay(screen))) {
            overlay.record(10.milliseconds)
            fun drawFrames() {
                repeat(frames) {
                    canvas.open()
                    overlay.draw(canvas, font, stats, fixedDelta = 16.milliseconds, voices = 3, left = 4f, top = 2f, width = 500f)
                    canvas.finish()
                }
            }
            drawFrames()
            val count = allocationsOf { drawFrames() }
            assertTrue(count < frames / 10, "$frames frames of $overlay made $count objects.")
        }
    }
}
