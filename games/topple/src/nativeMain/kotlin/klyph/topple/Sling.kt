package klyph.topple

import klyph.app.App
import klyph.app.deltaSeconds
import klyph.event.GamepadDisconnected
import klyph.event.WindowFocusLost
import klyph.physics.physics
import klyph.platform.MouseButton
import klyph.platform.withAlpha
import klyph.render.DrawSpace
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// The sling: taking hold of it, aiming and pulling back with the mouse, the keys or a gamepad,
// letting go to throw, and drawing its bands, the stone in its pouch and the dotted arc that shows
// where a throw will go.

/** Whether the sling is still pulled by a button, the keys' or a gamepad's, that is no longer held. */
private val Round.isButtonPullReleased: Boolean
    get() = sling.isPulling && !sling.isHeldByMouse && !game.controls.isPullHeld

/**
 * Play scene UPDATE system: while a stone sits in the sling, aims and throws it. The mouse, which a
 * finger drives on a phone, takes hold with a press near the pouch, aims and pulls by dragging back
 * and throws on release; the keys and gamepads turn the aim and pull back while their button is
 * held, and throw when it is let go. A pull cut off by the system, rather than let go by the player,
 * puts the stone back: the window losing focus, a phone's app no longer being the active one, a
 * gamepad unplugged while its button pulls, or a touch taken away. The autopilot moves the sling
 * itself.
 */
fun Round.aimSling(app: App) {
    if (state != RoundState.AIMING || game.isAutopilot) return
    // Losing the focus lets go of every button and key, and the pause it asks for opens only after
    // this frame. A gamepad that is unplugged takes its held button with it. Neither is a throw,
    // and no moment to take hold of the sling either. The touch gamepad also disconnects, when a
    // mouse click or a key hides it, and that click has to take hold of the sling, so a disconnect
    // counts only when it let go of a button's pull.
    val isUnplugged = isButtonPullReleased && app.events.any<GamepadDisconnected>()
    if (!app.isActive || app.events.any<WindowFocusLost>() || isUnplugged) {
        sling.putBack()
        return
    }
    val mouse = app.input.mouse
    val position = mouse.worldPosition
    if (mouse.isJustPressed(MouseButton.LEFT) && distance(position.x, position.y, Tuning.POUCH_X, Tuning.POUCH_Y) <= Tuning.GRAB_RADIUS) {
        sling.isHeldByMouse = true
        startPull(app)
    }
    when {
        !sling.isHeldByMouse -> aimByKeys(app)
        // A touch the phone takes away lets go of the button; that is no throw.
        mouse.fingerOrNull?.isCancelled == true -> sling.putBack()
        mouse.isDown(MouseButton.LEFT) -> sling.pullTowards(position.x, position.y)
        else -> letGo(app)
    }
}

/** Turns the aim and pulls the sling back as the keys or a gamepad ask, and throws when the pull button is let go. */
private fun Round.aimByKeys(app: App) {
    val controls = game.controls
    val dt = app.time.deltaSeconds
    controls.stickAngle?.let { sling.angle = it }
    sling.angle = (sling.angle + controls.aimTurn * Tuning.AIM_TURN_RATE * dt).coerceIn(Tuning.MIN_AIM_ANGLE, Tuning.MAX_AIM_ANGLE)
    when {
        controls.isPullHeld -> {
            if (!sling.isPulling) startPull(app)
            sling.power = min(1f, sling.power + Tuning.PULL_RATE * dt)
        }
        sling.isPulling -> letGo(app)
    }
}

/** Takes hold of the sling, with the creak of its bands stretching. */
fun Round.startPull(app: App) {
    sling.isPulling = true
    sling.power = 0f
    app.audio.play(game.sounds.stretch, volume = 0.6f)
}

/**
 * Pulls the pouch toward the world point ([x], [y]): the throw goes the other way, from there
 * through the pouch, and harder the farther back it is pulled, up to [Tuning.MAX_PULL].
 */
fun Sling.pullTowards(x: Float, y: Float) {
    val dx = Tuning.POUCH_X - x
    val dy = Tuning.POUCH_Y - y
    val length = sqrt(dx * dx + dy * dy)
    power = min(length, Tuning.MAX_PULL) / Tuning.MAX_PULL
    // y grows down, so a pull down and back aims up: the angle above the horizon is atan2(-dy, dx).
    if (length > 1f) angle = atan2(-dy, dx).coerceIn(Tuning.MIN_AIM_ANGLE, Tuning.MAX_AIM_ANGLE)
}

/** Lets go of the sling: a long enough pull throws the stone, a short one puts it back. */
fun Round.letGo(app: App) {
    val isThrow = sling.power >= Tuning.MIN_POWER
    if (isThrow) throwStone(app)
    sling.putBack()
}

/** Ends the pull without a throw, with the stone back in the pouch. */
fun Sling.putBack() {
    isPulling = false
    isHeldByMouse = false
    power = 0f
}

/** Throws the stone in the sling at the sling's angle and pull. */
fun Round.throwStone(app: App) {
    stonesLeft--
    shot = app.commands.spawnShot(game.art, app.physics.world, sling.angle, sling.power * Tuning.MAX_SPEED)
    app.audio.play(game.sounds.launch)
    println("Level ${level.number}: stone thrown at ${(sling.angle * 100).toInt() / 100f} rad, power ${(sling.power * 100).toInt()} %.")
    enter(RoundState.FLYING)
}

/** Returns the distance between ([x1], [y1]) and ([x2], [y2]). */
fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
    val dx = x2 - x1
    val dy = y2 - y1
    return sqrt(dx * dx + dy * dy)
}

/**
 * Play scene RENDER system: draws the sling's bands, the stone waiting in its pouch, and while it
 * is pulled, the dotted arc of the first second of the throw. The bands run from the tips of the
 * fork to the pouch, one behind the stone and one in front, so the stone sits between them.
 */
fun Round.drawSling(app: App) {
    val art = game.art
    var pouchX = Tuning.POUCH_X
    var pouchY = Tuning.POUCH_Y
    if (state == RoundState.AIMING || state == RoundState.INTRO) {
        val pull = sling.power * Tuning.MAX_PULL
        pouchX -= cos(sling.angle) * pull
        pouchY += sin(sling.angle) * pull
        val size = Tuning.SHOT_SIZE
        app.canvas.drawSprite(art.shot, pouchX, pouchY, size, size, layer = Tuning.LAYER_SHOT, space = DrawSpace.WORLD)
        if (sling.isPulling) drawArc(app)
    }
    drawBand(app, Tuning.FORK_RIGHT_X, pouchX, pouchY, Tuning.LAYER_BACK_BAND)
    drawBand(app, Tuning.FORK_LEFT_X, pouchX, pouchY, Tuning.LAYER_FRONT_BAND)
}

/** Draws a band two units thick from the fork's tip at [tipX] to the pouch at ([pouchX], [pouchY]). */
private fun drawBand(app: App, tipX: Float, pouchX: Float, pouchY: Float, layer: Int) {
    val dx = pouchX - tipX
    val dy = pouchY - Tuning.FORK_Y
    // A line is a thin quad turned toward its end, with its origin at its start.
    app.canvas.drawSprite(
        app.game.art.whitePixel, x = tipX, y = Tuning.FORK_Y, width = sqrt(dx * dx + dy * dy) + 1f, height = 2f,
        rotation = atan2(dy, dx), color = Tuning.BAND_COLOR, layer = layer, space = DrawSpace.WORLD, originX = 0f, originY = 0.5f,
    )
}

/**
 * Draws the dotted arc of the throw the sling would make now: where the stone would be at each of
 * [Tuning.ARC_DOTS] moments in its first [Tuning.ARC_SECONDS], by the plain formula of a throw
 * under gravity. It ignores whatever the stone would hit, and the little speed it loses in the air.
 */
private fun Round.drawArc(app: App) {
    val speed = sling.power * Tuning.MAX_SPEED
    val vx = cos(sling.angle) * speed
    val vy = -sin(sling.angle) * speed
    for (dot in 1..Tuning.ARC_DOTS) {
        val t = dot * Tuning.ARC_SECONDS / Tuning.ARC_DOTS
        val x = Tuning.POUCH_X + vx * t
        val y = Tuning.POUCH_Y + vy * t + Tuning.GRAVITY * t * t / 2
        val fade = 1f - dot.toFloat() / (Tuning.ARC_DOTS + 1)
        // A white dot on a slightly larger dark one, so it shows on the sky and on the stones alike.
        val white = game.art.whitePixel
        val dark = Tuning.BAND_COLOR.withAlpha(fade)
        val light = Tuning.ARC_COLOR.withAlpha(fade)
        app.canvas.drawSprite(white, x, y, ARC_DOT + 2f, ARC_DOT + 2f, color = dark, layer = Tuning.LAYER_ARC, space = DrawSpace.WORLD)
        app.canvas.drawSprite(white, x, y, ARC_DOT, ARC_DOT, color = light, layer = Tuning.LAYER_ARC + 1, space = DrawSpace.WORLD)
    }
}

private const val ARC_DOT = 2f
