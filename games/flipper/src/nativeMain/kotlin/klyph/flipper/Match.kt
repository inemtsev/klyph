package klyph.flipper

import klyph.app.App
import klyph.app.fixedDeltaSeconds
import klyph.entity.Entity
import klyph.entity.Interpolated
import klyph.entity.Transform
import klyph.physics.Motion
import klyph.physics.PhysicsBody
import klyph.physics.RigidBody
import klyph.physics.Shape
import klyph.physics.TouchSide
import klyph.physics.Touches
import klyph.physics.physics
import klyph.physics.rigidBody
import klyph.render.Sprite
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A ball on the table: its physics body and the entity that draws it. */
class Ball(val body: RigidBody, val entity: Entity) {
    val side = TouchSide.of(body)

    /** Seconds the saucer still holds this ball; 0 when it is free. */
    var holdSeconds = 0f

    /** Seconds this ball has sat almost still in the open. */
    var stillSeconds = 0f

    /** Set when the ball falls into the drain; it is removed at the end of the step. */
    var isDrained = false

    override fun toString(): String = "Ball(body=$body, held=${holdSeconds > 0f})"
}

/** Where a game is: balls in play, the bonus being counted after a drain, or finished. */
enum class MatchPhase { PLAYING, COUNTING_BONUS, OVER }

/**
 * One game of three balls: the score and everything the rules keep track of. The play scene
 * inserts a new one each time it enters and reads it through [App.match]. It moves the machine
 * before each physics step ([beforeStep]) and applies the rules to what the step did after it
 * ([afterStep]).
 */
class Match(val game: Game, val table: Table) {
    var score = 0
    var ballNumber = 1
    var phase = MatchPhase.PLAYING

    /** Points banked during this ball, paid times [multiplier] when it drains. */
    var bonus = 0
    var multiplier = 1

    /** Which of the three top lanes are lit; the flipper buttons rotate them. */
    val lanesLit = BooleanArray(3)

    /** The lane that scores the skill shot, and the seconds it stays lit after a launch. */
    var skillLane = 1
    var skillShotSeconds = 0f

    /** Last Calls towards the next multiball, 0 to [Tuning.LAST_CALLS_FOR_MULTIBALL]. */
    var lastCalls = 0
    var isMultiballPending = false
    val isMultiball: Boolean get() = balls.size > 1

    val balls = ArrayList<Ball>()

    /** Seconds the ball saver has left, and whether this ball has been launched yet. */
    var saverSeconds = 0f
    var hasLaunched = false

    // The orbit: armed by the entry sensor, and the time since the last lap for the combo.
    private var orbitArmedSeconds = 0f
    private var sinceLastLap = Float.MAX_VALUE
    var orbitCombo = 0
        private set

    private var targetResetSeconds = -1f
    private var autoLaunchSeconds = -1f
    private var saucerCooldown = 0f

    // The bonus count after the last ball drains.
    var bonusTotal = 0
        private set
    var bonusCounted = 0
        private set
    private var bonusTickSeconds = 0f
    private var bonusPauseSeconds = 0f

    /** What the display shows over the score: a title, a line under it and an animation. */
    val message = DisplayMessage()

    // ---- Before each physics step: the machine moves -------------------------------------------

    /**
     * App-level FIXED_UPDATE work before the physics step: swings the flippers, pulls and lets go
     * of the plunger, and keeps a ball the saucer holds in place.
     */
    fun beforeStep(app: App) {
        val dt = app.time.fixedDeltaSeconds
        driveFlippers(app)
        drivePlunger(app, dt)
        holdSaucerBall()
    }

    /** Drives each flipper's motor from its button, with a clack and a lane rotation as it goes up. */
    private fun driveFlippers(app: App) {
        val controls = game.controls
        val joints = table.world.joints
        val playing = phase == MatchPhase.PLAYING
        val left = controls.isLeftHeld && playing
        val right = controls.isRightHeld && playing
        if (left && !table.leftFlipper.isUp) flipperRaised(app, step = -1)
        if (right && !table.rightFlipper.isUp) flipperRaised(app, step = 1)
        table.leftFlipper.drive(joints, left)
        table.rightFlipper.drive(joints, right)
        table.upperFlipper.drive(joints, right)
    }

    private fun flipperRaised(app: App, step: Int) {
        app.audio.play(game.sounds.flipper, volume = 0.7f, pan = 0.4f * step)
        rotateLanes(step)
    }

    /**
     * Moves the lit lanes one place left ([step] -1) or right (1), round the ends, and the skill
     * shot's lane with them while it is lit.
     */
    private fun rotateLanes(step: Int) {
        val count = lanesLit.size
        val first = lanesLit[0]
        val last = lanesLit[count - 1]
        if (step < 0) {
            for (i in 0 until count - 1) lanesLit[i] = lanesLit[i + 1]
            lanesLit[count - 1] = first
        } else {
            for (i in count - 1 downTo 1) lanesLit[i] = lanesLit[i - 1]
            lanesLit[0] = last
        }
        if (!hasLaunched || skillShotSeconds > 0f) skillLane = (skillLane + step + count) % count
    }

    /**
     * Pulls the plunger back while its button is held and launches when it is let go. The plunger
     * is a kinematic body: `moveKinematic` tells it where to be at the end of the step and it
     * gets there at a steady speed, carrying the ball on it down as it is pulled.
     */
    private fun drivePlunger(app: App, dt: Float) {
        val plunger = table.plunger
        val held = game.controls.isPlungerHeld && phase == MatchPhase.PLAYING
        if (held) {
            if (!plunger.wasHeld) app.audio.play(game.sounds.plungerPull, volume = 0.6f)
            plunger.pull = minOf(1f, plunger.pull + dt / Tuning.PLUNGER_PULL_SECONDS)
        } else if (plunger.wasHeld) {
            launch(app, plunger.pull)
            plunger.pull = 0f
        }
        plunger.wasHeld = held
        if (autoLaunchSeconds > 0f) {
            autoLaunchSeconds -= dt
            if (autoLaunchSeconds <= 0f) launch(app, Tuning.AUTO_LAUNCH_PULL)
        }
        // The plunger follows the pull back, and after a launch springs forward again.
        val target = plunger.pull * Tuning.PLUNGER_TRAVEL
        plunger.offset = if (target >= plunger.offset) target else maxOf(target, plunger.offset - plunger.returnSpeed * dt)
        table.world.rigidBodies.moveKinematic(plunger.body, Playfield.PLUNGER_X, Playfield.PLUNGER_REST_Y + plunger.offset)
    }

    /**
     * Launches every ball resting on the plunger up the lane at [pull] times the full speed. The
     * plunger springs back a little slower than the ball, so it never pushes the ball a second time.
     */
    private fun launch(app: App, pull: Float) {
        if (pull < Tuning.MIN_PULL) return
        val speed = pull * Tuning.LAUNCH_SPEED
        var launched = false
        for (ball in balls) {
            if (!isOnPlunger(ball)) continue
            table.world.rigidBodies.setVelocity(ball.body, vx = 0f, vy = -speed)
            launched = true
        }
        table.plunger.returnSpeed = maxOf(200f, 0.8f * speed)
        if (!launched) return
        app.audio.play(game.sounds.launch, volume = 0.5f + 0.5f * pull, pan = 0.6f)
        if (!hasLaunched) {
            hasLaunched = true
            saverSeconds = Tuning.BALL_SAVER_SECONDS
            skillShotSeconds = Tuning.SKILL_SHOT_SECONDS
        }
    }

    /** Returns `true` if [ball] is in the plunger lane, low enough to be resting on the plunger. */
    fun isOnPlunger(ball: Ball): Boolean {
        val bodies = table.world.rigidBodies
        return bodies.xOf(ball.body) > Playfield.LANE_WALL_X && bodies.yOf(ball.body) > Playfield.SERVE_Y - 20f
    }

    /**
     * Keeps a ball the saucer holds still in its middle. The physics has no way to freeze one
     * body, so the ball is put back with `moveTo`, a teleport, and its velocity zeroed before
     * every step; within one step gravity moves it a fraction of a unit, too little to see.
     */
    private fun holdSaucerBall() {
        val bodies = table.world.rigidBodies
        for (ball in balls) {
            if (ball.holdSeconds <= 0f) continue
            bodies.moveTo(ball.body, Playfield.SAUCER_X, Playfield.SAUCER_Y)
            bodies.setVelocity(ball.body, vx = 0f, vy = 0f)
            bodies.setAngularVelocity(ball.body, 0f)
        }
    }

    // ---- After each physics step: the rules ---------------------------------------------------

    /**
     * Play scene FIXED_UPDATE work, after the physics step: scores what the ball touched and
     * passed through, counts down the timers, frees stuck balls and handles drained ones.
     */
    fun afterStep(app: App) {
        val dt = app.time.fixedDeltaSeconds
        val events = table.world.events
        readContacts(app, events.contactsBegun)
        readSensors(app, events.sensorsEntered)
        tickTimers(app, dt)
        freeStuckBalls(dt)
        catchEscapedBalls()
        removeDrainedBalls(app)
        if (phase == MatchPhase.COUNTING_BONUS) countBonus(app, dt)
    }

    /** Returns the ball on [side] of a touch, or `null` if that side is not a ball. */
    private fun ballOrNull(side: TouchSide): Ball? {
        for (ball in balls) if (ball.side == side) return ball
        return null
    }

    /**
     * Reacts to the touches that began this step: pop bumpers and slingshots kick the ball, drop
     * targets fall. `contactsBegun` lists each pair once, in no set order, so both sides are tried.
     */
    private fun readContacts(app: App, begun: Touches) {
        for (i in 0 until begun.size) {
            val touch = begun[i]
            val ball = ballOrNull(touch.a) ?: ballOrNull(touch.b) ?: continue
            val other = if (touch.a == ball.side) touch.b else touch.a
            for (bumper in table.bumpers) if (other == bumper.side) kickFromBumper(app, ball, bumper)
            for (sling in table.slingshots) if (other == sling.side) kickFromSlingshot(app, ball, sling)
            for (target in table.targets) {
                val body = target.body ?: continue
                if (other == TouchSide.of(body)) hitTarget(app, target)
            }
        }
    }

    /**
     * Throws [ball] straight away from [bumper]'s centre. The physics has no impulse to add, but
     * `setVelocity` replaces the velocity the bounce just gave it, which is what a bumper's coil
     * does: whatever the ball came in with, it leaves fast.
     */
    private fun kickFromBumper(app: App, ball: Ball, bumper: Bumper) {
        val bodies = table.world.rigidBodies
        var dx = bodies.xOf(ball.body) - bumper.x
        var dy = bodies.yOf(ball.body) - bumper.y
        val length = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
        dx /= length
        dy /= length
        bodies.setVelocity(ball.body, vx = dx * Tuning.BUMPER_KICK, vy = dy * Tuning.BUMPER_KICK)
        bumper.flash = 1f
        score += Tuning.BUMPER_SCORE
        game.bumperHits++
        app.audio.play(game.sounds.bumper, volume = 0.8f, pan = panOf(bumper.x))
    }

    /** Fires [ball] off [sling]'s rubber edge, if that is the edge it hit. */
    private fun kickFromSlingshot(app: App, ball: Ball, sling: Slingshot) {
        val bodies = table.world.rigidBodies
        if (sling.distanceInFront(bodies.xOf(ball.body), bodies.yOf(ball.body)) <= 0f) return
        bodies.setVelocity(ball.body, vx = sling.normalX * Tuning.SLING_KICK, vy = sling.normalY * Tuning.SLING_KICK)
        sling.flash = 1f
        score += Tuning.SLING_SCORE
        app.audio.play(game.sounds.sling, volume = 0.8f, pan = panOf(sling.topX))
    }

    /** Drops [target] and, when it was the last one standing, advances the bonus and resets the bank. */
    private fun hitTarget(app: App, target: DropTarget) {
        table.drop(target)
        score += Tuning.TARGET_SCORE
        bonus += Tuning.TARGET_BONUS
        app.audio.play(game.sounds.target, pan = 0.5f)
        if (table.targets.all { it.isDown }) {
            score += Tuning.BANK_SCORE
            bonus += Tuning.BANK_BONUS
            targetResetSeconds = Tuning.TARGET_RESET_DELAY
            message.show("ADVANCE", "BONUS +${Tuning.BANK_BONUS}", seconds = 2f, effect = DisplayEffect.WIPE)
        }
    }

    /**
     * Reacts to the sensors the ball came into this step. A sensor is always the touch's first
     * side, `a`, and what came in its second, `b`.
     */
    private fun readSensors(app: App, entered: Touches) {
        for (i in 0 until entered.size) {
            val touch = entered[i]
            val ball = ballOrNull(touch.b) ?: continue
            val sensor = touch.a
            for (index in table.lanes.indices) if (sensor == table.lanes[index].side) rollOver(app, index)
            when (sensor) {
                table.orbitEntrySide -> orbitArmedSeconds = Tuning.ORBIT_WINDOW
                table.orbitTopSide -> if (orbitArmedSeconds > 0f) completeLap(app)
                table.saucerSide -> catchInSaucer(app, ball)
                table.drainSide -> ball.isDrained = true
            }
        }
    }

    /** Lights top lane [index], scores the skill shot if it was that lane, and raises the multiplier when all three are lit. */
    private fun rollOver(app: App, index: Int) {
        if (skillShotSeconds > 0f) {
            skillShotSeconds = 0f
            if (index == skillLane) {
                score += Tuning.SKILL_SHOT_SCORE
                message.show("SKILL SHOT", "+${Tuning.SKILL_SHOT_SCORE}", seconds = 2f, effect = DisplayEffect.SPARKLE)
            }
        }
        if (lanesLit[index]) {
            score += Tuning.LANE_REPEAT_SCORE
            return
        }
        lanesLit[index] = true
        score += Tuning.LANE_SCORE
        bonus += Tuning.LANE_BONUS
        app.audio.play(game.sounds.lane, pan = panOf(table.lanes[index].x))
        if (lanesLit.all { it }) {
            lanesLit.fill(false)
            multiplier = minOf(Tuning.MAX_MULTIPLIER, multiplier + 1)
            message.show("BONUS X$multiplier", "ALL LANES LIT", seconds = 2f, effect = DisplayEffect.FLASH)
        }
    }

    /** Scores a lap of the left orbit; laps close together build a combo, each worth more. */
    private fun completeLap(app: App) {
        orbitArmedSeconds = 0f
        orbitCombo = if (sinceLastLap < Tuning.ORBIT_COMBO_WINDOW) orbitCombo + 1 else 1
        sinceLastLap = 0f
        val points = Tuning.ORBIT_SCORE * orbitCombo
        score += points
        app.audio.play(game.sounds.orbit, pan = -0.6f)
        val detail = if (orbitCombo > 1) "COMBO X$orbitCombo +$points" else "+$points"
        message.show("ORBIT", detail, seconds = 1.6f, effect = DisplayEffect.WIPE)
    }

    /**
     * Catches [ball] in the saucer, unless it is already holding one, has just kicked one out, or
     * the ball comes too fast to stop. The third Last Call lights multiball; during multiball a
     * Last Call only scores, so there are never more than two balls.
     */
    private fun catchInSaucer(app: App, ball: Ball) {
        if (!canCatch(ball)) return
        ball.holdSeconds = Tuning.SAUCER_HOLD
        game.lastCalls++
        score += Tuning.LAST_CALL_SCORE
        app.audio.play(game.sounds.saucerCatch, pan = -0.5f)
        val detail = if (isMultiball || isMultiballPending) "+${Tuning.LAST_CALL_SCORE}" else countLastCall()
        message.show("LAST CALL", detail, seconds = Tuning.SAUCER_HOLD, effect = DisplayEffect.ORBIT)
    }

    /** Counts a Last Call towards multiball, lights multiball on the last one, and returns the line for the display. */
    private fun countLastCall(): String {
        lastCalls++
        if (lastCalls < Tuning.LAST_CALLS_FOR_MULTIBALL) return "ROUND $lastCalls OF ${Tuning.LAST_CALLS_FOR_MULTIBALL}"
        lastCalls = 0
        isMultiballPending = true
        return "MULTIBALL IS LIT"
    }

    /** Returns `true` if the saucer is free and [ball] is slow enough for it to stop. */
    private fun canCatch(ball: Ball): Boolean {
        val bodies = table.world.rigidBodies
        val vx = bodies.velocityXOf(ball.body)
        val vy = bodies.velocityYOf(ball.body)
        val isSlow = vx * vx + vy * vy <= Tuning.SAUCER_CATCH_SPEED * Tuning.SAUCER_CATCH_SPEED
        return isSlow && saucerCooldown <= 0f && balls.none { it.holdSeconds > 0f }
    }

    /** Counts down every timer of the rules by [dt] seconds and acts on those that run out. */
    private fun tickTimers(app: App, dt: Float) {
        if (orbitArmedSeconds > 0f) orbitArmedSeconds -= dt
        sinceLastLap += dt
        if (sinceLastLap > Tuning.ORBIT_COMBO_WINDOW) orbitCombo = 0
        if (skillShotSeconds > 0f) skillShotSeconds -= dt
        // The saver counts only while a ball is out on the table.
        if (saverSeconds > 0f && balls.any { !isOnPlunger(it) }) saverSeconds -= dt
        if (saucerCooldown > 0f) saucerCooldown -= dt
        // By index, and only the balls there were before: a kick out can start multiball, which adds one.
        val count = balls.size
        for (index in 0 until count) {
            val ball = balls[index]
            if (ball.holdSeconds <= 0f) continue
            ball.holdSeconds -= dt
            if (ball.holdSeconds <= 0f) kickOutOfSaucer(app, ball)
        }
        if (targetResetSeconds > 0f) {
            targetResetSeconds -= dt
            if (targetResetSeconds <= 0f) {
                // Not while a ball is where a target would stand: try again next step.
                if (balls.any { isNearTargets(it) }) targetResetSeconds = dt else table.raiseTargets()
            }
        }
    }

    /**
     * Kicks [ball] out of the saucer across the table, right and a little down, give or take a
     * random few degrees as a real coil's kick varies, and starts multiball if it is lit.
     */
    private fun kickOutOfSaucer(app: App, ball: Ball) {
        ball.holdSeconds = 0f
        saucerCooldown = Tuning.SAUCER_COOLDOWN
        val angle = Tuning.SAUCER_KICK_ANGLE + (game.random.nextFloat() * 2f - 1f) * Tuning.SAUCER_KICK_SPREAD
        val speed = Tuning.SAUCER_KICK
        table.world.rigidBodies.setVelocity(ball.body, vx = cos(angle) * speed, vy = sin(angle) * speed)
        app.audio.play(game.sounds.saucerKick, pan = -0.5f)
        if (isMultiballPending) startMultiball(app)
    }

    /** Puts a second ball in the plunger lane and launches it, for two balls at once. */
    private fun startMultiball(app: App) {
        isMultiballPending = false
        game.multiballs++
        score += Tuning.MULTIBALL_SCORE
        serveBall(app)
        autoLaunchSeconds = Tuning.AUTO_LAUNCH_DELAY
        app.audio.play(game.sounds.multiball)
        message.show("MULTIBALL", "TWO BALLS +${Tuning.MULTIBALL_SCORE}", seconds = 3f, effect = DisplayEffect.SPARKLE)
    }

    private fun isNearTargets(ball: Ball): Boolean =
        table.world.rigidBodies.xOf(ball.body) > Playfield.TARGET_X - Playfield.TARGET_WIDTH - Tuning.BALL_RADIUS - 4f

    /**
     * Nudges a ball that has sat almost still for [Tuning.STUCK_SECONDS], as a real machine's
     * "ball search" fires its coils, unless it is waiting on the plunger, held by the saucer or
     * cradled on a raised flipper.
     */
    private fun freeStuckBalls(dt: Float) {
        val bodies = table.world.rigidBodies
        val cradled = table.leftFlipper.isUp || table.rightFlipper.isUp
        for (ball in balls) {
            val vx = bodies.velocityXOf(ball.body)
            val vy = bodies.velocityYOf(ball.body)
            val isWaiting = ball.holdSeconds > 0f || isOnPlunger(ball) || cradled
            val isMoving = vx * vx + vy * vy > Tuning.STUCK_SPEED * Tuning.STUCK_SPEED
            ball.stillSeconds = if (isWaiting || isMoving) 0f else ball.stillSeconds + dt
            if (ball.stillSeconds >= Tuning.STUCK_SECONDS) {
                ball.stillSeconds = 0f
                val sideways = if (game.random.nextBoolean()) 0.35f else -0.35f
                bodies.setVelocity(ball.body, vx = sideways * Tuning.NUDGE_SPEED, vy = -Tuning.NUDGE_SPEED)
            }
        }
    }

    /**
     * Treats a ball found outside the cabinet as drained. With `Motion.BULLET` this should never
     * happen; if it does, it is said once on the console so it can be looked into.
     */
    private fun catchEscapedBalls() {
        val bodies = table.world.rigidBodies
        for (ball in balls) {
            val x = bodies.xOf(ball.body)
            val y = bodies.yOf(ball.body)
            if (x in Playfield.LEFT - 20f..Playfield.RIGHT + 20f && y in -20f..Playfield.BOTTOM + 30f) continue
            println("A ball left the table at ($x, $y); it counts as drained.")
            ball.isDrained = true
        }
    }

    /**
     * Takes drained balls off the table. A ball lost while the saver is on comes back and is
     * launched for the player; otherwise, when the last ball is gone, the bonus is counted.
     */
    private fun removeDrainedBalls(app: App) {
        var drained = 0
        val iterator = balls.iterator()
        while (iterator.hasNext()) {
            val ball = iterator.next()
            if (!ball.isDrained) continue
            iterator.remove()
            table.world.rigidBodies.remove(ball.body)
            app.commands.destroy(ball.entity)
            drained++
        }
        if (drained == 0) return
        game.ballsDrained += drained
        if (saverSeconds > 0f) {
            repeat(drained) { serveBall(app) }
            autoLaunchSeconds = Tuning.AUTO_LAUNCH_DELAY
            app.audio.play(game.sounds.saved)
            message.show("BALL SAVED", "", seconds = 2f, effect = DisplayEffect.FLASH)
            return
        }
        app.audio.play(game.sounds.drain, volume = 0.8f)
        if (balls.isEmpty()) startBonusCount()
    }

    private fun startBonusCount() {
        phase = MatchPhase.COUNTING_BONUS
        bonusTotal = bonus * multiplier
        bonusCounted = 0
        bonusTickSeconds = 0f
        bonusPauseSeconds = Tuning.BONUS_PAUSE
        message.clear()
    }

    /** Adds the bonus to the score a tick at a time, then pauses and serves the next ball or ends the game. */
    private fun countBonus(app: App, dt: Float) {
        if (bonusCounted < bonusTotal) {
            tickBonus(app, dt)
            return
        }
        bonusPauseSeconds -= dt
        if (bonusPauseSeconds > 0f) return
        if (ballNumber < Tuning.BALLS_PER_GAME) startNextBall(app) else finish()
    }

    /** Adds the next share of the bonus to the score when its tick comes round, with a blip. */
    private fun tickBonus(app: App, dt: Float) {
        bonusTickSeconds -= dt
        if (bonusTickSeconds > 0f) return
        bonusTickSeconds = Tuning.BONUS_TICK
        val step = minOf(bonusTotal - bonusCounted, (bonusTotal + Tuning.BONUS_TICKS - 1) / Tuning.BONUS_TICKS)
        bonusCounted += step
        score += step
        app.audio.play(game.sounds.tick, volume = 0.5f)
    }

    private fun startNextBall(app: App) {
        ballNumber++
        bonus = 0
        multiplier = 1
        hasLaunched = false
        saverSeconds = 0f
        phase = MatchPhase.PLAYING
        serveBall(app)
        message.show("BALL $ballNumber", "", seconds = 1.5f, effect = DisplayEffect.WIPE)
    }

    private fun finish() {
        phase = MatchPhase.OVER
        game.totalScore += score
        game.highScore = maxOf(game.highScore, score)
    }

    // ---- Balls ---------------------------------------------------------------------------------

    /**
     * Puts a new ball on the plunger: a circle body and the sprite that follows it. The ball is a
     * [Motion.BULLET]: every substep it is swept from where it was to where it moved, so even at
     * launch speed, 30 units a substep, it stops at a flipper or a thin wall instead of passing it.
     */
    fun serveBall(app: App) {
        val world = table.world
        val radius = Tuning.BALL_RADIUS
        val body = world.rigidBody(Shape.circle(radius), Playfield.PLUNGER_X, Playfield.SERVE_Y, material = Table.BALL)
        world.rigidBodies.setMotion(body, Motion.BULLET)
        val entity = app.commands.spawn {
            add(Transform, Transform(Playfield.PLUNGER_X, Playfield.SERVE_Y))
            add(Sprite, Sprite(game.art.ball, width = 2f * radius + 1f, height = 2f * radius + 1f, layer = Tuning.LAYER_BALL))
            add(PhysicsBody, PhysicsBody.of(body))
            add(Interpolated, Interpolated)
        }
        balls += Ball(body, entity)
    }

    /**
     * Removes every ball's body from the physics world, as the play scene leaves. Their entities
     * belong to the play scene, which destroys them as it goes.
     */
    fun removeBalls() {
        for (ball in balls) table.world.rigidBodies.remove(ball.body)
        balls.clear()
    }

    /** Returns a pan from -1 to 1 for a sound made at world x [x], across the table. */
    private fun panOf(x: Float): Float = ((x - Playfield.CENTER_X) / (Playfield.RIGHT - Playfield.LEFT) * 1.4f).coerceIn(-1f, 1f)

    override fun toString(): String = "Match(score=$score, ball=$ballNumber, phase=$phase, balls=${balls.size})"
}

/** The game being played, inserted as a resource each time the play scene enters. */
val App.match: Match get() = resources.get()

/** Starts a new game on [table]: clears the lanes and targets and serves the first ball. */
fun startMatch(app: App) {
    val game = app.game
    val table: Table = app.resources.get()
    val match = Match(game, table)
    app.resources.insert(match)
    table.raiseTargets()
    game.gamesPlayed++
    match.serveBall(app)
    match.message.show("BALL 1", "SHOOT THE LIT LANE", seconds = 2.5f, effect = DisplayEffect.WIPE)
    app.physics.isPaused = false
}
