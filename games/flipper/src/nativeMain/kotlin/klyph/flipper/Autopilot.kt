package klyph.flipper

import klyph.app.App
import klyph.app.fixedDeltaSeconds
import klyph.physics.physics
import kotlin.math.abs
import kotlin.math.tan
import kotlin.random.Random

/**
 * The autopilot's own state: how long each button has been held or rested, and how far it means
 * to pull the plunger this time.
 */
class Autopilot {
    var leftSeconds = 0f
    var rightSeconds = 0f
    var plungerTarget = 0f

    override fun toString(): String = "Autopilot(left=$leftSeconds, right=$rightSeconds)"
}

/**
 * App-level FIXED_UPDATE system, before the machine moves: plays when `KLYPH_AUTOPILOT=1`. It
 * pulls the plunger to a random strength and lets go, and flips a flipper for a moment when a
 * ball moving down comes within its reach.
 */
fun steerAutopilot(app: App) {
    val game = app.game
    if (!game.isAutopilot || app.physics.isPaused) return
    val match = app.resources.getOrNull<Match>() ?: return
    val autopilot = game.autopilot
    val controls = game.controls
    val dt = app.time.fixedDeltaSeconds
    val table = match.table
    val wantsLeft = match.balls.any {
        isInReach(match, it, table.leftFlipper, Playfield.LEFT_FLIPPER_X, Playfield.FLIPPER_Y, Tuning.FLIPPER_LENGTH)
    }
    val wantsRight = match.balls.any {
        isInReach(match, it, table.rightFlipper, Playfield.RIGHT_FLIPPER_X, Playfield.FLIPPER_Y, Tuning.FLIPPER_LENGTH) ||
            isInReach(match, it, table.upperFlipper, Playfield.UPPER_FLIPPER_X, Playfield.UPPER_FLIPPER_Y, Tuning.UPPER_FLIPPER_LENGTH)
    }
    autopilot.leftSeconds = pressFor(autopilot.leftSeconds, wantsLeft, dt, game.random)
    autopilot.rightSeconds = pressFor(autopilot.rightSeconds, wantsRight, dt, game.random)
    controls.isLeftHeld = autopilot.leftSeconds > 0f
    controls.isRightHeld = autopilot.rightSeconds > 0f
    steerPlunger(match, autopilot, controls, game)
}

/**
 * Returns the new press timer of a flipper button: a press lasts [PRESS] seconds once [wants]
 * asks for one, then the button rests for [REST] seconds, counted as negative time, before the
 * next press can start. Now and then, as [MISS_CHANCE] says, it misses the moment and rests for
 * [MISSED] seconds instead, as a person does, so that balls drain and games end.
 */
private fun pressFor(seconds: Float, wants: Boolean, dt: Float, random: Random): Float = when {
    seconds > 0f -> if (seconds + dt >= PRESS) -REST else seconds + dt
    seconds < 0f -> minOf(0f, seconds + dt)
    !wants -> 0f
    random.nextFloat() < MISS_CHANCE -> -MISSED
    else -> dt
}

/**
 * Returns `true` if [ball] is over [flipper], whose pivot is at ([pivotX], [pivotY]): along its
 * length, a little above the line it rests on, and not moving up.
 */
private fun isInReach(match: Match, ball: Ball, flipper: Flipper, pivotX: Float, pivotY: Float, length: Float): Boolean {
    val bodies = match.table.world.rigidBodies
    val x = bodies.xOf(ball.body)
    val y = bodies.yOf(ball.body)
    // How far along the bat from its pivot the ball is, and the bat's top edge at rest there.
    val along = if (pivotX < Playfield.CENTER_X) x - pivotX else pivotX - x
    val restY = pivotY + along * tan(Tuning.FLIPPER_REST_ANGLE)
    val isOverBat = along in 4f..length + 8f && y in restY - 40f..restY + 2f
    val isFree = ball.holdSeconds <= 0f && !flipper.isUp
    return isFree && isOverBat && bodies.velocityYOf(ball.body) > -50f
}

/** Pulls the plunger while a ball waits on it, up to a strength picked at random, then lets go. */
private fun steerPlunger(match: Match, autopilot: Autopilot, controls: Controls, game: Game) {
    val bodies = match.table.world.rigidBodies
    val waiting = match.balls.any { match.isOnPlunger(it) && abs(bodies.velocityYOf(it.body)) < 30f }
    if (!controls.isPlungerHeld) {
        if (!waiting) return
        autopilot.plungerTarget = 0.55f + 0.45f * game.random.nextFloat()
        controls.isPlungerHeld = true
        return
    }
    if (match.table.plunger.pull >= autopilot.plungerTarget) controls.isPlungerHeld = false
}

/** How long the autopilot holds a flipper up, and how long it waits before the next flip. */
private const val PRESS = 0.22f
private const val REST = 0.12f

/** The share of chances the autopilot misses, and how long it looks away when it does. */
private const val MISS_CHANCE = 0.2f
private const val MISSED = 0.5f
