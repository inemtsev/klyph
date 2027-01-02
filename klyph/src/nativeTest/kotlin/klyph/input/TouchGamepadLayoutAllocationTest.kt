package klyph.input

import klyph.platform.FingerId
import klyph.platform.PlatformEvent
import klyph.render.Camera
import klyph.render.Canvas
import klyph.render.DesignSize
import klyph.render.ScaleMode
import klyph.render.Texture
import klyph.text.BuiltInFont
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The part of [TouchGamepadLayoutTest] that counts objects with the garbage collector, which only Kotlin/Native has. */
class TouchGamepadLayoutAllocationTest : TouchGamepadLayoutHarness() {
    @Test
    fun drawingAShownPadAllocatesNothingOnceTheBuffersHaveGrown() {
        val builtIn = BuiltInFont.over(Texture(BuiltInFont.ATLAS_WIDTH, BuiltInFont.ATLAS_HEIGHT))
        val art = TouchGamepadArt.of(Texture(2 * TouchGamepadArt.SIZE + 4, TouchGamepadArt.SIZE + 2))
        for (screen in listOf(mapping(844, 390, landscapeArea), mapping(844, 390, landscapeArea, DesignSize(320, 180, ScaleMode.FIT)))) {
            val input = shown(screen)
            val layout = input.touchGamepad.layout
            // A held stick and a held button, so their drawing in both states runs.
            input.beginFrame()
            input.handle(PlatformEvent.FingerDown(FingerId(1u), x = layout.leftStick.homeX, y = layout.leftStick.homeY))
            input.handle(PlatformEvent.FingerDown(FingerId(2u), x = layout.buttonX[0], y = layout.buttonY[0]))
            input.endFrame(Camera(viewportWidth = 100f, viewportHeight = 100f))
            val painter = TouchGamepadPainter(input.touchGamepad)
            val canvas = Canvas(builtIn.whitePixel)
            val frames = 2_000
            var quads = 0
            fun drawFrames() {
                repeat(frames) {
                    canvas.open()
                    quads += painter.draw(canvas, art, builtIn.font)
                    canvas.finish()
                }
            }
            drawFrames()
            // The collector's own bookkeeping shows up in every measurement, an empty block's too.
            val floor = allocationsOf { }
            val count = allocationsOf { drawFrames() } - floor
            assertEquals(0L, count, "$frames frames of the pad over $screen made $count objects.")
            assertTrue(quads > 0)
        }
    }
}
