package klyph.topple

import klyph.app.App
import klyph.collision.Collider
import klyph.entity.Entity
import klyph.entity.Transform
import klyph.entity.Velocity
import klyph.physics.PhysicsBody
import klyph.physics.PhysicsWorld
import klyph.physics.TouchSide
import klyph.physics.physics
import klyph.render.Fade
import klyph.render.FadeEnd
import klyph.render.Sprite
import kotlin.math.PI
import kotlin.math.abs

// The rules of a level: when a goblin is down, what that is worth, and when the level is cleared.
// They read what the last physics step did, so the play scene runs them in FIXED_UPDATE, where
// the play scene's systems run after its physics step.

/**
 * Play scene FIXED_UPDATE system: knocks out every goblin that the last physics step put down. A
 * goblin is down when a thrown stone touched it, when it has tipped past
 * [Tuning.GOBLIN_TIP_ANGLE] either way, when it touches solid ground below where it stood, or when
 * it has fallen out of the world. The last goblin down clears the level.
 */
fun Round.checkGoblins(app: App) {
    val world = app.physics.world
    val events = world.events
    val shotSide = shot?.let { app.world.getOrNull(it, Shot) }?.let { TouchSide.of(it.body) }
    app.world.forEach(Goblin, Transform) { entity, goblin, transform ->
        if (goblin.isDown) return@forEach
        val side = TouchSide.of(goblin.body)
        // Contacts with the solid grid begin and end like any other: keep track of whether it touches.
        if (events.contactsBegun.has(side, TouchSide.SOLIDS)) goblin.isOnSolids = true
        if (events.contactsEnded.has(side, TouchSide.SOLIDS)) goblin.isOnSolids = false
        val isHit = shotSide != null && events.contactsBegun.has(shotSide, side)
        val reason = if (isHit) "hit by a stone" else fallReasonOrNull(world, goblin, transform)
        if (reason != null) knockOut(app, entity, goblin, transform, reason)
    }
}

/** Returns how [goblin] fell, if it is down without being hit: tipped over, dropped to the ground, or out of the world. */
private fun fallReasonOrNull(world: PhysicsWorld, goblin: Goblin, transform: Transform): String? = when {
    isTipped(world, goblin) -> "tipped over"
    goblin.isOnSolids && transform.y > goblin.startY + Tuning.GOBLIN_DROP -> "fell to the ground"
    transform.y > Tuning.FALLEN_Y -> "fell out of the world"
    else -> null
}

/** Returns `true` if [goblin] leans further than [Tuning.GOBLIN_TIP_ANGLE] from upright, either way. */
private fun isTipped(world: PhysicsWorld, goblin: Goblin): Boolean {
    // A body's angle keeps counting as it rolls over and over, so bring it into -π..π first.
    var angle = world.rigidBodies.angleOf(goblin.body) % TWO_PI
    if (angle > PI) angle -= TWO_PI
    if (angle < -PI) angle += TWO_PI
    return abs(angle) > Tuning.GOBLIN_TIP_ANGLE
}

private const val TWO_PI = (2 * PI).toFloat()

/**
 * Knocks out the goblin of [entity] for [reason]: it scores, its body leaves the physics world so
 * the pieces it held up fall, and its picture stands up dizzy, floats up a little and fades.
 */
private fun Round.knockOut(app: App, entity: Entity, goblin: Goblin, transform: Transform, reason: String) {
    goblin.isDown = true
    goblinsLeft--
    goblinsDown++
    score += Tuning.GOBLIN_POINTS
    game.goblinsDefeated++
    // Removing a body wakes what rested on it, so a plank the goblin weighed down is free to move.
    app.physics.world.rigidBodies.remove(goblin.body)
    val commands = app.commands
    // Unlinked, so the entity stays where it is drawn now even when the body's slot is reused.
    commands.remove(entity, PhysicsBody)
    commands.remove(entity, Collider)
    val sprite = app.world.get(entity, Sprite)
    val art = game.art
    sprite.region = art.goblinKnockedOut
    sprite.width = art.goblinKnockedOut.width.toFloat()
    sprite.height = art.goblinKnockedOut.height.toFloat()
    // The knocked-out picture stands on the goblin's feet: its origin at its bottom, which was the body's.
    sprite.originY = 1f
    transform.y += Tuning.GOBLIN_HEIGHT / 2
    transform.rotation = 0f
    commands.add(entity, Velocity, Velocity(dy = -KNOCKED_OUT_RISE))
    commands.add(entity, Fade, Fade(Tuning.KNOCKED_OUT_FADE, end = FadeEnd.DESTROY, delay = Tuning.KNOCKED_OUT_HOLD))
    commands.spawnStars(art, transform.x, transform.y - Tuning.GOBLIN_HEIGHT)
    commands.spawnPopup(app, "+${Tuning.GOBLIN_POINTS}", transform.x, transform.y - Tuning.GOBLIN_HEIGHT - 8f)
    app.audio.play(game.sounds.goblinDown)
    println("Level ${level.number}: goblin at ${transform.x.toInt()} $reason, $goblinsLeft left.")
    if (goblinsLeft == 0) clearLevel(app)
}

private const val KNOCKED_OUT_RISE = 12f

/**
 * Clears the level: the stones left are added to the score, and the stars and score are kept for the
 * campaign. Clearing the last level finishes the campaign.
 */
private fun Round.clearLevel(app: App) {
    enter(RoundState.CLEARED)
    val total = score + stoneBonus
    game.levelScores[level.number - 1] = total
    game.levelStars[level.number - 1] = stars
    game.levelsCleared++
    if (game.levelIndex == Levels.all.lastIndex) finishCampaign(app)
    app.audio.music.volume = Tuning.QUIET_MUSIC_VOLUME
    app.audio.play(game.sounds.levelClear)
    println("Level ${level.number} cleared with $stonesLeft stones left: $total points, $stars stars.")
}

/**
 * Keeps the finished campaign's score if it is a new best. Both files are written at once, so a game
 * stopped here does not offer to go on with a campaign that is over.
 */
private fun Round.finishCampaign(app: App) {
    val isBest = game.campaignScore > game.bestScore
    if (isBest) game.bestScore = game.campaignScore
    if (game.isAutopilot) return
    if (isBest) app.storage.writeBestScore(game.bestScore)
    app.storage.writeProgress(game)
}

/** Returns the stars for a level cleared with [stonesLeft]: one, and one more for each of the first two stones left over. */
fun starsFor(stonesLeft: Int): Int = 1 + minOf(stonesLeft, 2)
