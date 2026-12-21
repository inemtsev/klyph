package klyph.input

import klyph.platform.Color
import klyph.platform.Image
import klyph.platform.fillCircle
import klyph.render.Canvas
import klyph.render.DrawSpace
import klyph.render.Texture
import klyph.render.TextureRegion
import klyph.text.Font
import klyph.text.TextAlign
import klyph.text.measure
import kotlin.math.min

/**
 * The built-in art of the touch gamepad: a white [disc] and a white [ring], both in one texture so
 * that every shape of the pad keeps its order in one draw call.
 */
internal class TouchGamepadArt(val disc: TextureRegion, val ring: TextureRegion) {
    override fun toString(): String = "TouchGamepadArt(disc=$disc, ring=$ring)"

    companion object {
        /** Diameter of the disc and the ring in texels: the size of a stick's base at full size, so it is drawn one texel per point. */
        const val SIZE: Int = 128

        /** Width of the ring in texels. */
        const val RING_WIDTH: Float = 6f

        /**
         * Returns the image of the art: the disc and then the ring, side by side, each [SIZE]
         * texels across with a transparent texel around it so linear sampling fades their edges.
         */
        fun image(): Image {
            val cell = SIZE + 2
            val image = Image(2 * cell, cell)
            val radius = SIZE * 0.5f
            image.fillCircle(centerX = cell * 0.5f, centerY = cell * 0.5f, radius = radius, color = Color.WHITE)
            val centerX = cell + cell * 0.5f
            val centerY = cell * 0.5f
            val inner = radius - RING_WIDTH
            for (y in 0 until cell) {
                for (x in cell until 2 * cell) {
                    val distance = lengthOf(x + 0.5f - centerX, y + 0.5f - centerY)
                    val coverage = (radius - distance + 0.5f).coerceIn(0f, 1f) * (distance - inner + 0.5f).coerceIn(0f, 1f)
                    if (coverage > 0f) image[x, y] = Color(red = 1f, green = 1f, blue = 1f, alpha = coverage)
                }
            }
            return image
        }

        /** Returns the art in [texture], uploaded from [image]. */
        fun of(texture: Texture): TouchGamepadArt =
            TouchGamepadArt(
                disc = TextureRegion(texture, x = 1, y = 1, width = SIZE, height = SIZE),
                ring = TextureRegion(texture, x = SIZE + 3, y = 1, width = SIZE, height = SIZE),
            )
    }
}

/**
 * Draws [pad] while it is shown: each stick's base and knob, at home or under its thumb, and each
 * button with its label, or a pause sign for an unlabelled START, half transparent and brighter
 * while held. Everything is laid out in window points and then mapped into screen units, so the
 * pad keeps its physical size with a design size.
 *
 * It draws in [DrawSpace.SCREEN] in [SHAPE_LAYER] and [LABEL_LAYER], the two layers under the debug
 * overlay's, so it covers the game's own drawing. The label sizes are measured once per layout;
 * drawing allocates nothing.
 */
internal class TouchGamepadPainter(private val pad: TouchGamepad) {
    private var measuredLayout = -1
    private var measuredSpec: TouchGamepadSpec? = null
    private var labelScales = FloatArray(0)
    private var labelLines = IntArray(0)

    /** Queues [pad] on [canvas], which must be open, with [art] and [font], and returns the number of quads queued. */
    fun draw(canvas: Canvas, art: TouchGamepadArt, font: Font): Int {
        val spec = pad.spec
        if (!pad.isShown || spec == null || !pad.layout.hasArea) return 0
        val before = canvas.quadCount
        measure(spec, font)
        val layout = pad.layout
        if (spec.hasLeftStick) drawStick(canvas, art, layout.leftStick, pad.left)
        if (spec.hasRightStick) drawStick(canvas, art, layout.rightStick, pad.right)
        val buttons = spec.buttons
        for (i in buttons.indices) {
            val isHeld = pad.isHeld(i)
            val x = layout.buttonX[i]
            val y = layout.buttonY[i]
            val diameter = 2f * layout.buttonRadius[i]
            canvas.drawSprite(
                art.disc, x = x, y = y, width = diameter, height = diameter,
                color = if (isHeld) FILL_DOWN else FILL, layer = SHAPE_LAYER,
            )
            canvas.drawSprite(art.ring, x = x, y = y, width = diameter, height = diameter, color = RIM, layer = SHAPE_LAYER)
            val label = buttons[i].label
            if (label != null) {
                val scale = labelScales[i]
                val top = y - 0.5f * labelLines[i] * font.lineHeight * scale
                canvas.drawText(font, label, x = x, y = top, color = LABEL, scale = scale, align = TextAlign.CENTER, layer = LABEL_LAYER)
            } else if (buttons[i].place == TouchPlace.TOP_RIGHT) {
                drawPause(canvas, x, y, layout.buttonRadius[i])
            }
        }
        val screen = pad.screen
        if (screen.designSize != null) {
            canvas.quads.mapUnrotated(
                from = before,
                scaleX = screen.scaleX,
                offsetX = screen.offsetX,
                scaleY = screen.scaleY,
                offsetY = screen.offsetY,
            )
        }
        return canvas.quadCount - before
    }

    private fun drawStick(canvas: Canvas, art: TouchGamepadArt, place: StickPlace, hold: StickHold) {
        val isHeld = hold.finger != null
        val x = if (isHeld) hold.baseX else place.homeX
        val y = if (isHeld) hold.baseY else place.homeY
        val base = 2f * place.baseRadius
        val knob = 2f * place.knobRadius
        val fill = if (isHeld) FILL else STICK_FILL_REST
        canvas.drawSprite(art.disc, x = x, y = y, width = base, height = base, color = fill, layer = SHAPE_LAYER)
        canvas.drawSprite(art.ring, x = x, y = y, width = base, height = base, color = if (isHeld) RIM else RIM_REST, layer = SHAPE_LAYER)
        canvas.drawSprite(
            art.disc, x = x + hold.knobX, y = y + hold.knobY, width = knob, height = knob,
            color = if (isHeld) KNOB_HELD else KNOB_REST, layer = SHAPE_LAYER,
        )
    }

    /** Draws a pause sign, two upright bars, in the button of [radius] at ([x], [y]). */
    private fun drawPause(canvas: Canvas, x: Float, y: Float, radius: Float) {
        val height = radius * PAUSE_HEIGHT
        val width = radius * PAUSE_BAR
        val gap = radius * PAUSE_GAP
        val barY = y - 0.5f * height
        canvas.drawRect(x = x - 0.5f * gap - width, y = barY, width = width, height = height, color = LABEL, layer = LABEL_LAYER)
        canvas.drawRect(x = x + 0.5f * gap, y = y - 0.5f * height, width = width, height = height, color = LABEL, layer = LABEL_LAYER)
    }

    /** Measures every label of [spec] with [font] for the current layout, once per layout. */
    private fun measure(spec: TouchGamepadSpec, font: Font) {
        if (measuredLayout == pad.layoutCount && measuredSpec === spec) return
        measuredLayout = pad.layoutCount
        measuredSpec = spec
        val count = spec.buttons.size
        if (labelScales.size < count) {
            labelScales = FloatArray(count)
            labelLines = IntArray(count)
        }
        for (i in 0 until count) {
            val label = spec.buttons[i].label ?: continue
            val size = font.measure(label)
            val lines = label.count { it == '\n' } + 1
            val radius = pad.layout.buttonRadius[i]
            // As large as fits across most of the circle, and never taller than its middle half.
            val scale = min(LABEL_WIDTH * radius / size.x, LABEL_HEIGHT * radius / (lines * font.lineHeight))
            labelScales[i] = min(scale, MAX_LABEL_SCALE * pad.layout.scale)
            labelLines[i] = lines
        }
    }

    override fun toString(): String = "TouchGamepadPainter(pad=$pad)"

    companion object {
        /** The layer of the discs and rings, under [LABEL_LAYER], which is under the debug overlay's. */
        const val SHAPE_LAYER: Int = Int.MAX_VALUE - 2

        /** The layer of the labels and the pause sign. */
        const val LABEL_LAYER: Int = Int.MAX_VALUE - 1

        // Dark fills so the pad shows on a light game, light rims so it shows on a dark one.
        val FILL: Color = Color(red = 0f, green = 0f, blue = 0f, alpha = 0.3f)
        val FILL_DOWN: Color = Color(red = 1f, green = 1f, blue = 1f, alpha = 0.4f)
        val STICK_FILL_REST: Color = Color(red = 0f, green = 0f, blue = 0f, alpha = 0.15f)
        val RIM: Color = Color(red = 1f, green = 1f, blue = 1f, alpha = 0.55f)
        val RIM_REST: Color = Color(red = 1f, green = 1f, blue = 1f, alpha = 0.3f)
        val KNOB_REST: Color = Color(red = 1f, green = 1f, blue = 1f, alpha = 0.3f)
        val KNOB_HELD: Color = Color(red = 1f, green = 1f, blue = 1f, alpha = 0.6f)
        val LABEL: Color = Color(red = 1f, green = 1f, blue = 1f, alpha = 0.85f)

        /** The share of a button's diameter a label may take across. */
        const val LABEL_WIDTH: Float = 1.5f

        /** The share of a button's diameter a label may take down. */
        const val LABEL_HEIGHT: Float = 0.9f

        /** The largest label scale at full size: the built-in font's 8 point glyphs 16 points tall. */
        const val MAX_LABEL_SCALE: Float = 2f

        // The pause sign, in shares of the button's radius.
        const val PAUSE_HEIGHT: Float = 0.9f
        const val PAUSE_BAR: Float = 0.28f
        const val PAUSE_GAP: Float = 0.28f
    }
}
