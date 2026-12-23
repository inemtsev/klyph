package klyph.topple

import klyph.app.App
import klyph.app.visibleArea
import klyph.entity.Commands
import klyph.entity.Transform
import klyph.entity.Velocity
import klyph.math.degrees
import klyph.particle.ParticleEmitter
import klyph.particle.spawnBurst
import klyph.platform.Color
import klyph.render.DrawSpace
import klyph.render.Fade
import klyph.render.FadeEnd
import klyph.render.ParallaxLayer
import klyph.render.Sprite
import klyph.render.TextureRegion
import klyph.text.Text
import klyph.text.TextAlign
import klyph.text.TextShadow
import kotlin.time.Duration.Companion.milliseconds

// The scenery every screen shows, which is spawned once at startup and belongs to no scene: the
// far mountains, the castle on its hill and the clouds, each following the camera at its own share
// of its movement, the trees and bushes, the ground, the knight and his sling. Also the short-lived
// effects the play scene spawns: score popups and bursts of sparks and dust. Every factory queues
// its entity on App.commands, so it is safe to call inside a World.forEach.

/** App-level RENDER system: draws the sky across everything the screen shows, under everything else. */
fun drawSky(app: App) {
    val area = app.window.visibleArea
    app.canvas.drawSprite(
        app.game.art.sky, x = area.x, y = area.y, width = area.width, height = area.height,
        space = DrawSpace.BACKGROUND, originX = 0f, originY = 0f,
    )
}

/**
 * Spawns the scenery, with the camera's middle at [anchorX] while it looks at the sling. A
 * [ParallaxLayer] draws its sprite where its `Transform` says while the camera is at the layer's
 * anchor, here the view of the sling at the start of every level, and moves it by
 * its factor of the camera's movement from there: a factor of 0.1 is far away, 1 is the world itself.
 */
fun Commands.spawnScenery(art: Art, anchorX: Float) {
    val ground = Tuning.GROUND_Y
    spawnBackdrop(art.clouds[0], x = 200f, bottom = 120f, Distance.CLOUDS, anchorX)
    spawnBackdrop(art.clouds[1], x = 430f, bottom = 150f, Distance.CLOUDS, anchorX)
    spawnBackdrop(art.clouds[0], x = 690f, bottom = 110f, Distance.CLOUDS, anchorX)
    // Two copies of the range side by side, overlapping a little, the second mirrored so the repeat
    // does not show. Their bottom edge hides behind the ground.
    val mountains = art.mountains.width.toFloat()
    spawnBackdrop(art.mountains, x = mountains / 2, bottom = ground + 4f, Distance.MOUNTAINS, anchorX)
    spawnBackdrop(art.mountains, x = mountains * 1.5f - 2f, bottom = ground + 4f, Distance.MOUNTAINS, anchorX)
        .isFlippedX = true
    spawnBackdrop(art.castle, x = 620f, bottom = ground + 4f, Distance.CASTLE, anchorX)
    for (x in listOf(24f, 300f, 1240f)) spawnProp(art.tree, x, ground + 2f, Tuning.LAYER_TREES)
    for (x in listOf(170f, 340f, 470f, 1180f)) spawnProp(art.bush, x, ground + 2f, Tuning.LAYER_TREES)
    spawn {
        add(Transform, Transform(0f, ground))
        // The ground strip repeats its tile along the whole level; its tile is as tall as the strip.
        val strip = Sprite.tiled(art.groundTile, Tuning.LEVEL_WIDTH, Art.GROUND_TEXELS.toFloat(), scale = 1f)
        add(Sprite, strip.apply { layer = Tuning.LAYER_GROUND; originX = 0f; originY = 0f })
    }
    spawn {
        add(Transform, Transform(Tuning.SLING_X - 44f, ground + 1f))
        add(Sprite, Sprite(art.knight, layer = Tuning.LAYER_KNIGHT, originY = 1f))
        add(Knight, Knight())
    }
    spawnProp(art.slingshot, Tuning.SLING_X, ground + 3f, Tuning.LAYER_SLINGSHOT)
}

/**
 * How far away a piece of the backdrop is: the share of the camera's movement it follows, the layer
 * it is drawn on, and the tint of the haze between.
 */
private enum class Distance(val factor: Float, val layer: Int, val tint: Color) {
    CLOUDS(0.15f, Tuning.LAYER_CLOUDS, Color.WHITE),
    MOUNTAINS(0.05f, Tuning.LAYER_MOUNTAINS, Color.WHITE),

    /** The castle is tinted with the blue of the haze, so its grey stone never looks like the towers' blocks. */
    CASTLE(0.1f, Tuning.LAYER_CASTLE, Color(0xA8B8E8FFu)),
}

/**
 * Spawns a far-away sprite of [region] with its bottom middle at ([x], [bottom]) while the camera's
 * middle is at [anchorX], moving by its [distance]'s share of the camera's movement, and returns its sprite.
 */
private fun Commands.spawnBackdrop(region: TextureRegion, x: Float, bottom: Float, distance: Distance, anchorX: Float): Sprite {
    val sprite = Sprite(region, color = distance.tint, layer = distance.layer, originY = 1f)
    spawn {
        add(Transform, Transform(x, bottom))
        add(Sprite, sprite)
        // Up and down it stands in the world, so it stays on the ground where a tall screen shows more sky.
        add(ParallaxLayer, ParallaxLayer(factorX = distance.factor, factorY = 1f, anchorX = anchorX, anchorY = Tuning.WORLD_HEIGHT / 2))
    }
    return sprite
}

/** Spawns a sprite of [region] standing with its bottom middle at ([x], [bottom]). */
fun Commands.spawnProp(region: TextureRegion, x: Float, bottom: Float, layer: Int) {
    spawn {
        add(Transform, Transform(x, bottom))
        add(Sprite, Sprite(region, layer = layer, originY = 1f))
    }
}

/** Shows [region] as the knight's picture, at its own size. */
fun showKnight(app: App, region: TextureRegion) {
    app.world.forEach(Knight, Sprite) { _, _, sprite ->
        sprite.region = region
        sprite.width = region.width.toFloat()
        sprite.height = region.height.toFloat()
    }
}

/** Spawns [text] at ([x], [y]) that rises and fades away: the points for a goblin. */
fun Commands.spawnPopup(app: App, text: String, x: Float, y: Float) {
    spawn {
        add(Transform, Transform(x, y))
        val font = app.assets.defaultFont
        val color = Tuning.HINT_COLOR
        add(Text, Text(font, text, color, Tuning.POPUP_SCALE, TextAlign.CENTER, layer = Tuning.LAYER_EFFECTS, shadow = POPUP_SHADOW))
        add(Velocity, Velocity(dy = -Tuning.POPUP_RISE))
        add(Fade, Fade(Tuning.POPUP_FADE, end = FadeEnd.DESTROY, delay = Tuning.POPUP_DELAY))
    }
}

private val POPUP_SHADOW = TextShadow(1f, 1f, Color(0x20103AC0u))

/** Throws out a ring of yellow sparks at ([x], [y]): a goblin knocked out. */
fun Commands.spawnStars(art: Art, x: Float, y: Float) {
    spawnBurst(
        x, y,
        ParticleEmitter.burst(
            art.spark, count = 10, speed = 50f..110f, lifetime = 250.milliseconds..450.milliseconds,
            startColor = Color(0xFFE45CFFu), startScale = 0.6f, endScale = 0.15f, layer = Tuning.LAYER_EFFECTS,
        ),
    )
}

/** Throws a few grey flecks up from ([x], [y]): a bolt snapping. */
fun Commands.spawnFlecks(art: Art, x: Float, y: Float) {
    spawnBurst(
        x, y,
        ParticleEmitter.burst(
            art.spark, count = 6, speed = 40f..90f, lifetime = 200.milliseconds..400.milliseconds,
            direction = (-90f).degrees, spread = 140f.degrees, gravityY = 300f, startColor = Color(0x8A8FA0FFu),
            startScale = 0.4f, endScale = 0.2f, layer = Tuning.LAYER_EFFECTS,
        ),
    )
}

/** Kicks up dust at ([x], [y]): something heavy landing. */
fun Commands.spawnDust(art: Art, x: Float, y: Float) {
    spawnBurst(
        x, y,
        ParticleEmitter.burst(
            art.spark, count = 8, speed = 20f..60f, lifetime = 250.milliseconds..500.milliseconds,
            direction = (-90f).degrees, spread = 170f.degrees, gravityY = 60f, startColor = Color(0xD9C9A8C0u),
            startScale = 0.9f, endScale = 0.3f, layer = Tuning.LAYER_EFFECTS,
        ),
    )
}
