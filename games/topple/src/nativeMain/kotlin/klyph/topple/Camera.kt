package klyph.topple

import klyph.app.App
import klyph.app.deltaSeconds
import klyph.app.drawnPositionOf
import klyph.render.follow
import klyph.render.lookAt
import klyph.render.visibleWidth
import kotlin.math.max

// Where the camera looks. The world is as tall as the view, so the camera only ever moves across:
// over the castle as a level starts, after the stone while it flies, and back to the sling.

/**
 * App-level LATE_UPDATE system: zooms the camera so the world's height fills the window, whatever
 * its size; a wider window shows more of the level to the sides. The viewport is in points, so the
 * zoom is points per world unit: 2 at the window's own size, which draws each texel as 2 by 2 points.
 */
fun fitCamera(app: App) {
    app.camera.zoom = app.camera.viewportHeight / Tuning.WORLD_HEIGHT
}

/**
 * Points the camera: at the castle as the level starts, then back at the sling; after the stone
 * while it flies, where it is drawn rather than where its body is, so it does not judder; and back
 * at the sling for the next stone. A collapse shakes it, through its offset, which sits on top of
 * where it looks, so easing never has to take the shake out.
 */
fun Round.moveCamera(app: App) {
    val camera = app.camera
    val half = camera.visibleWidth / 2
    val targetX = when (state) {
        RoundState.INTRO -> if (stateSeconds < Tuning.INTRO_SECONDS / 2) castleX(half) else half
        RoundState.FLYING, RoundState.SETTLING -> shot?.let { app.drawnPositionOf(it).x + half / 3 } ?: half
        RoundState.AIMING -> half
        else -> camera.x
    }
    camera.follow(targetX, Tuning.WORLD_HEIGHT / 2, smoothing = Tuning.CAMERA_SMOOTHING, delta = app.time.delta)
    camera.offsetX = 0f
    if (shake > 0f) {
        shake -= app.time.deltaSeconds
        val strength = Tuning.SHAKE * max(0f, shake) / Tuning.SHAKE_SECONDS
        camera.offsetX = (game.random.nextFloat() * 2f - 1f) * strength
    }
}

/** Returns the camera's x that shows the castle: the middle of the goblins, kept inside the level. */
private fun Round.castleX(half: Float): Float {
    val middle = level.goblins.sumOf { it.x.toDouble() }.toFloat() / level.goblins.size
    return middle.coerceIn(half, Tuning.LEVEL_WIDTH - half)
}

/** Points the camera at the castle at once, as a level starts. */
fun Round.lookAtCastle(app: App) {
    app.camera.lookAt(castleX(app.camera.visibleWidth / 2), Tuning.WORLD_HEIGHT / 2)
}
