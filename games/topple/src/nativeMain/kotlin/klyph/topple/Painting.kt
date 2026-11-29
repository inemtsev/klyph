package klyph.topple

import klyph.platform.Color
import klyph.platform.Image
import klyph.platform.fillRect
import klyph.platform.lerp
import kotlin.random.Random

// The two pictures painted in code rather than generated: the strip of grass and earth that the
// ground repeats, and the sky's gradient. Each is painted once at startup into an Image and uploaded
// as a texture of its own: the ground because a tiled sprite repeats a whole texture, the sky
// because it is stretched across the window and sampled smoothly. Everything else is a generated
// sprite loaded from assets/.

private val GRASS_LIGHT = Color(0x7CD34AFFu)
private val GRASS = Color(0x4FA83AFFu)
private val GRASS_DARK = Color(0x2E6E2CFFu)
private val EARTH = Color(0x8A5A34FFu)
private val EARTH_DARK = Color(0x6B4226FFu)
private val PEBBLE = Color(0xA9876AFFu)

/**
 * Paints one repeat of the ground, 16 texels across and as tall as the ground under the grass:
 * a band of grass with a ragged lower edge over brown earth flecked with darker earth and pebbles.
 * Its left and right edges join without a seam, so a tiled sprite repeats it along the level.
 */
fun paintGroundTile(height: Int): Image {
    val width = GROUND_TILE_WIDTH
    val image = Image(width, height)
    image.fillRect(0, 0, width, height, EARTH)
    val random = Random(GROUND_SEED)
    repeat(height * 2) {
        val x = random.nextInt(width)
        val y = GRASS_DEPTH + random.nextInt(height - GRASS_DEPTH)
        image[x, y] = if (random.nextInt(4) == 0) PEBBLE else EARTH_DARK
    }
    for (x in 0 until width) {
        // The grass hangs one or two texels lower here and there.
        val depth = GRASS_DEPTH + if (x % 5 == 1) 2 else if (x % 3 == 0) 1 else 0
        image.fillRect(x, 0, 1, depth, GRASS)
        image[x, depth] = GRASS_DARK
        image[x, 0] = GRASS_LIGHT
        if (x % 4 == 2) image[x, 1] = GRASS_LIGHT
    }
    return image
}

private const val GROUND_TILE_WIDTH = 16
private const val GRASS_DEPTH = 4
private const val GROUND_SEED = 31

/** Paints the sky: one texel across and [GRADIENT_TEXELS] down, from [Tuning.SKY_TOP] to [Tuning.SKY_BOTTOM]. */
fun paintSky(): Image {
    val image = Image(1, GRADIENT_TEXELS)
    for (y in 0 until GRADIENT_TEXELS) {
        image[0, y] = Tuning.SKY_TOP.lerp(Tuning.SKY_BOTTOM, y / (GRADIENT_TEXELS - 1f))
    }
    return image
}

private const val GRADIENT_TEXELS = 64
