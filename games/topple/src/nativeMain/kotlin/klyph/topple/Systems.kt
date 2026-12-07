package klyph.topple

import klyph.app.App
import klyph.app.deltaSeconds
import klyph.app.fixedDeltaSeconds
import klyph.entity.Transform
import klyph.physics.PhysicsBody
import klyph.physics.RigidBody
import klyph.physics.TouchKind
import klyph.physics.TouchSide
import klyph.physics.otherThan
import klyph.physics.physics
import klyph.render.Fade
import klyph.render.FadeEnd
import kotlin.math.exp
import kotlin.math.sqrt

// The play scene's systems, apart from the sling (Sling.kt), the rules (Rules.kt), the bolts
// (Bolts.kt) and the camera (Camera.kt). GameScenes
// adds them in the order they appear here. The FIXED_UPDATE ones read what the physics step just
// did, as the play scene adds its physics step before them.

// FIXED_UPDATE

/**
 * Follows the stone in the air: plays the sound of what it hits, and once it has been still for a
 * moment, has left the level, or has flown too long, lets the towers settle before the next stone.
 */
fun Round.followShot(app: App) {
    val stone = shot?.let { app.world.getOrNull(it, Shot) }
    if (stone == null || state != RoundState.FLYING) return
    val bodies = app.physics.world.rigidBodies
    val body = stone.body
    val speed = speedOf(app, body)
    playHits(app, body)
    val dt = app.time.fixedDeltaSeconds
    slowRolling(app, stone, dt)
    stone.flightSeconds += dt
    stone.stillSeconds = if (speed < Tuning.SHOT_STILL_SPEED || bodies.isAsleep(body)) stone.stillSeconds + dt else 0f
    val x = bodies.xOf(body)
    val isGone = x < -Tuning.TILE || x > Tuning.LEVEL_WIDTH + Tuning.TILE || bodies.yOf(body) > Tuning.FALLEN_Y
    if (isGone || stone.stillSeconds >= Tuning.SHOT_STILL_SECONDS || stone.flightSeconds >= Tuning.SHOT_MAX_SECONDS) {
        println("Level ${level.number}: the stone stopped at ${x.toInt()}, ${bodies.yOf(body).toInt()}.")
        enter(RoundState.SETTLING)
    }
}

/**
 * Slows the stone while it rolls on the ground. A ball rolls without losing speed, as nothing in
 * the physics resists rolling, so a gentle throw would trundle across the whole level; this takes
 * [Tuning.ROLL_DRAG] of its speed and spin away every second it touches the ground.
 */
private fun slowRolling(app: App, stone: Shot, dt: Float) {
    val world = app.physics.world
    val side = TouchSide.of(stone.body)
    if (world.events.contactsBegun.has(side, TouchSide.SOLIDS)) stone.isOnSolids = true
    if (world.events.contactsEnded.has(side, TouchSide.SOLIDS)) stone.isOnSolids = false
    if (!stone.isOnSolids) return
    val bodies = world.rigidBodies
    val keep = exp(-Tuning.ROLL_DRAG * dt)
    bodies.setVelocity(stone.body, bodies.velocityXOf(stone.body) * keep, bodies.velocityYOf(stone.body))
    bodies.setAngularVelocity(stone.body, bodies.angularVelocityOf(stone.body) * keep)
}

/** Returns how fast [body] moves, in units per second. */
private fun speedOf(app: App, body: RigidBody): Float {
    val bodies = app.physics.world.rigidBodies
    val vx = bodies.velocityXOf(body)
    val vy = bodies.velocityYOf(body)
    return sqrt(vx * vx + vy * vy)
}

/** Plays a knock for each thing the stone [body] began to touch in the last step faster than [HIT_SOUND_SPEED]: stone or wood. */
private fun Round.playHits(app: App, body: RigidBody) {
    val begun = app.physics.world.events.contactsBegun
    val side = TouchSide.of(body)
    for (i in 0 until begun.size) {
        val touch = begun[i]
        if (!touch.involves(side) || touch.approachSpeed < HIT_SOUND_SPEED) continue
        val other = touch.otherThan(side)
        val isWood = other.kind == TouchKind.RIGID_BODY && blockOrNull(app, other.toRigidBody())?.kind?.isWood == true
        app.audio.play(if (isWood) game.sounds.hitWood else game.sounds.hitStone, volume = 0.8f)
    }
}

/** A touch of the stone closing slower than this, in units per second, is too gentle to knock. */
private const val HIT_SOUND_SPEED = 80f

/**
 * Listens for the towers falling: a piece that begins to touch something while moving faster than
 * [Tuning.THUD_SPEED] knocks, kicks up dust and shakes the camera a little. A rest between knocks
 * keeps a collapse from turning into a roar.
 */
fun Round.listenForThuds(app: App) {
    thudCooldown -= app.time.fixedDeltaSeconds
    if (thudCooldown > 0f) return
    val block = fallingPieceOrNull(app) ?: return
    val bodies = app.physics.world.rigidBodies
    app.audio.play(if (block.kind.isWood) game.sounds.hitWood else game.sounds.hitStone, volume = 0.5f, pitch = 0.8f)
    app.commands.spawnDust(game.art, bodies.xOf(block.body), bodies.yOf(block.body))
    shake = Tuning.SHAKE_SECONDS
    thudCooldown = Tuning.THUD_GAP_SECONDS
}

/** Returns the first piece that began to touch something in the last step faster than [Tuning.THUD_SPEED], or `null`. */
private fun fallingPieceOrNull(app: App): Block? {
    val begun = app.physics.world.events.contactsBegun
    for (i in 0 until begun.size) {
        val touch = begun[i]
        val side = if (touch.a.kind == TouchKind.RIGID_BODY) touch.a else touch.b
        val block = if (side.kind == TouchKind.RIGID_BODY) blockOrNull(app, side.toRigidBody()) else null
        if (block != null && touch.approachSpeed >= Tuning.THUD_SPEED) return block
    }
    return null
}

/** Takes the pieces that fell out of the world out of it, and their entities with them. */
fun Round.clearFallen(app: App) {
    val bodies = app.physics.world.rigidBodies
    app.world.forEach(Block, Transform) { entity, block, transform ->
        if (transform.y < Tuning.FALLEN_Y || !bodies.isAlive(block.body)) return@forEach
        bodies.remove(block.body)
        app.commands.destroy(entity)
    }
}

// UPDATE

/**
 * Moves the try along: from the castle view to the first stone, from a settled throw to the next
 * stone or, with none left, to failing, and counts how long the current state has lasted. Reaching
 * the end screens is up to the play scene, which reads [Round.state].
 */
fun Round.advance(app: App) {
    stateSeconds += app.time.deltaSeconds
    when (state) {
        RoundState.INTRO -> if (stateSeconds >= Tuning.INTRO_SECONDS) {
            reportRestingBolts()
            enter(RoundState.AIMING)
        }
        RoundState.SETTLING -> if (isSettled(app)) nextStone(app)
        else -> {}
    }
}

/** Returns `true` once the towers have had time to fall and come to rest, or long enough has passed. */
private fun Round.isSettled(app: App): Boolean {
    if (stateSeconds < Tuning.SETTLE_MIN_SECONDS) return false
    val bodies = app.physics.world.rigidBodies
    return bodies.sleepingCount == bodies.size || stateSeconds >= Tuning.SETTLE_MAX_SECONDS
}

/** Puts the spent stone away and loads the next one, or fails the level when there is none. */
private fun Round.nextStone(app: App) {
    shot?.let { entity ->
        val stone = app.world.get(entity, Shot)
        val bodies = app.physics.world.rigidBodies
        bodies.remove(stone.body)
        app.commands.remove(entity, PhysicsBody)
        app.commands.add(entity, Fade, Fade(Tuning.SPENT_SHOT_FADE, end = FadeEnd.DESTROY))
    }
    shot = null
    reportThrownBolts()
    if (stonesLeft > 0) {
        enter(RoundState.AIMING)
        return
    }
    enter(RoundState.FAILED)
    game.levelsFailed++
    app.audio.music.volume = Tuning.QUIET_MUSIC_VOLUME
    app.audio.play(game.sounds.levelFailed)
    println("Level ${level.number} failed: out of stones with $goblinsLeft goblins left.")
}

/** Shows the knight cheering, sword up, once the level is cleared, and ready with his sling before. */
fun Round.animateKnight(app: App) {
    showKnight(app, if (state == RoundState.CLEARED) game.art.knightCheering else game.art.knight)
}
