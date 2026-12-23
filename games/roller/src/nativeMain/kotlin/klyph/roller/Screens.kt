package klyph.roller

import klyph.app.App
import klyph.app.visibleArea
import klyph.input.InputDevice
import klyph.platform.Color
import klyph.render.aspectRatio
import klyph.scene.elapsedSeconds
import klyph.text.TextAlign
import klyph.text.TextShadow
import kotlin.math.min
import kotlin.math.sin

// Everything drawn through app.canvas in screen space, in design units from the design rectangle's
// top-left corner, which the engine keeps inside a phone's safe area: the HUD and the text of each
// screen, with the engine's built-in font and a drop shadow so it reads on the sky and on the
// bricks. While the player last used a finger, the lines that name keys say what to touch instead.

/**
 * Draws the HUD: a heart for each of the hero's hearts in the top-left corner, empty ones dimmed,
 * the rings taken next to them, the level's name at the top in the middle and the score at the
 * bottom in the middle. The top-right and bottom corners stay clear, where a touch screen shows
 * the touch gamepad's Start button, stick and JUMP button.
 */
fun Run.drawHud(app: App) {
    val canvas = app.canvas
    val art = game.art
    val margin = Tuning.HUD_MARGIN
    val width = Tuning.WINDOW_WIDTH.toFloat()
    val heartSize = Tuning.HUD_HEART_SIZE
    for (index in 0 until Tuning.MAX_HEARTS) {
        canvas.drawSprite(
            art.heart,
            x = margin + heartSize / 2 + index * (heartSize + 6f),
            y = margin + heartSize / 2,
            width = heartSize,
            height = heartSize / art.heart.aspectRatio,
            color = if (index < hearts) Color.WHITE else Tuning.LOST_HEART_TINT,
            layer = 1,
        )
    }
    drawShadowed(
        app, RooftopRun.NAME,
        x = width / 2, y = margin + 6f, scale = Tuning.SMALL_TEXT_SCALE, align = TextAlign.CENTER, color = Tuning.HINT_COLOR,
    )

    val text = game.text
    // The rings sit in the hearts' row, a ring and then the count.
    val ringSize = Tuning.HUD_RING_SIZE
    val ringX = margin + Tuning.MAX_HEARTS * (heartSize + 6f) + 12f + ringSize / 2
    canvas.drawSprite(art.ring, x = ringX, y = margin + heartSize / 2, width = ringSize, height = ringSize, layer = 1)
    text.clear()
    text.append("x ").append(rings)
    val textY = margin + heartSize / 2 - 4f * Tuning.TEXT_SCALE
    drawShadowed(app, text, x = ringX + ringSize / 2 + 8f, y = textY, scale = Tuning.TEXT_SCALE, align = TextAlign.LEFT)

    val bottom = Tuning.WINDOW_HEIGHT - margin - 8f * Tuning.TEXT_SCALE
    text.clear()
    text.append(score)
    drawShadowed(app, text, x = width / 2, y = bottom, scale = Tuning.TEXT_SCALE, align = TextAlign.CENTER, color = Tuning.SCORE_COLOR)
}

/** Draws the game's name, the hero, how to start, the best score so far and the controls. */
fun drawTitle(app: App) {
    val seconds = app.scenes.current.elapsedSeconds
    val game = app.game
    val width = Tuning.WINDOW_WIDTH.toFloat()
    val height = Tuning.WINDOW_HEIGHT.toFloat()
    shade(app, TITLE_SHADE)
    drawCentred(app, "ROOFTOP ROLLER", height * 0.12f, scale = Tuning.TITLE_TEXT_SCALE, color = Tuning.TITLE_COLOR)
    drawCentred(app, SUBTITLE, height * 0.12f + 2.1f * Tuning.LINE_SPACING, scale = Tuning.SMALL_TEXT_SCALE)
    // The hero rolls on the spot, bobbing, between the title and the prompt.
    val frame = game.art.skate[((seconds * 4f).toInt()) % game.art.skate.size]
    val heroHeight = 128f
    app.canvas.drawSprite(
        frame, x = width / 2, y = height * 0.5f + 3f * sin(seconds * 8f),
        width = heroHeight * frame.aspectRatio, height = heroHeight, layer = 1,
    )
    val start = if (isTouch(app)) "Tap JUMP to roll" else "Press Space or A to roll"
    drawCentred(app, start, height * 0.72f, scale = Tuning.TEXT_SCALE)
    if (game.bestScore > 0) {
        game.text.clear()
        game.text.append("Best ").append(game.bestScore)
        drawCentred(app, game.text, height * 0.72f + Tuning.LINE_SPACING, scale = Tuning.SMALL_TEXT_SCALE, color = Tuning.HINT_COLOR)
    }
    drawCentred(
        app,
        if (isTouch(app)) "Left thumb: roll   JUMP: jump" else "Arrows or A/D: roll   Space: jump   Esc: pause",
        height - Tuning.HUD_MARGIN - Tuning.LINE_SPACING / 2,
        scale = Tuning.SMALL_TEXT_SCALE,
        color = Tuning.HINT_COLOR,
    )
}

private const val SUBTITLE = "Level 1: " + RooftopRun.NAME

private val TITLE_SHADE = Color(0x1A103058u)

/** Darkens the frozen level and draws the HUD, "Paused" and how to go on. */
fun drawPause(app: App) {
    shade(app, Tuning.PAUSE_SHADE)
    app.resources.getOrNull<Run>()?.drawHud(app)
    val middle = Tuning.WINDOW_HEIGHT / 2f
    drawCentred(app, "PAUSED", middle - 2 * Tuning.LINE_SPACING, scale = Tuning.BIG_TEXT_SCALE)
    val hint = if (isTouch(app)) "Tap to keep rolling" else "Esc or Start: keep rolling"
    drawHint(app, hint, middle + Tuning.LINE_SPACING / 2)
}

/**
 * Draws the level complete tally over the frozen level: the score, the heart and time bonuses
 * and the total, which counts up from the score, then the best score and the way on.
 */
fun drawComplete(app: App) {
    val scene = app.scenes.current
    val game = app.game
    val run = app.run
    val text = game.text
    val middle = Tuning.WINDOW_HEIGHT / 2f
    val spacing = Tuning.LINE_SPACING
    shade(app, Tuning.END_SHADE)
    drawCentred(app, "LEVEL COMPLETE!", middle - 5f * spacing, scale = Tuning.BIG_TEXT_SCALE, color = Tuning.TITLE_COLOR)
    text.clear()
    text.append("Rings  ").append(run.rings).append("     Stomps  ").append(run.stomps)
    drawCentred(app, text, middle - 2.6f * spacing, scale = Tuning.TEXT_SCALE)
    text.clear()
    text.append("Score  ").append(run.score)
    drawCentred(app, text, middle - 1.4f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    text.clear()
    text.append("Hearts  ").append(run.hearts).append(" x ").append(Tuning.HEART_BONUS).append(" = ").append(run.heartBonus)
    drawCentred(app, text, middle - 0.6f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    text.clear()
    text.append("Time  ").append(run.elapsed.toInt()).append(" s   bonus ").append(run.timeBonus)
    drawCentred(app, text, middle + 0.2f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    val shown = run.score + ((run.finalScore - run.score) * min(1f, scene.elapsedSeconds / Tuning.TALLY_SECONDS)).toInt()
    text.clear()
    text.append("Total  ").append(shown)
    drawCentred(app, text, middle + 1.3f * spacing, scale = Tuning.TEXT_SCALE, color = Tuning.TITLE_COLOR)
    text.clear()
    text.append("Best ").append(game.bestScore)
    drawCentred(app, text, middle + 2.6f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    if (scene.elapsed >= Tuning.END_INPUT_DELAY) {
        val hint = if (isTouch(app)) "Tap JUMP to roll again" else "Space or A: roll again    Esc: title"
        drawHint(app, hint, middle + 4f * spacing)
    }
}

/** Draws the game over screen over the frozen level: the score, the best score and the way on. */
fun drawGameOver(app: App) {
    val scene = app.scenes.current
    val game = app.game
    val run = app.run
    val text = game.text
    val middle = Tuning.WINDOW_HEIGHT / 2f
    val spacing = Tuning.LINE_SPACING
    shade(app, Tuning.END_SHADE)
    drawCentred(app, "GAME OVER", middle - 3f * spacing, scale = Tuning.BIG_TEXT_SCALE, color = GAME_OVER_COLOR)
    text.clear()
    text.append("Score  ").append(run.score).append("     Rings  ").append(run.rings)
    drawCentred(app, text, middle - 0.5f * spacing, scale = Tuning.TEXT_SCALE)
    text.clear()
    text.append("Best ").append(game.bestScore)
    drawCentred(app, text, middle + 0.8f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    if (scene.elapsed >= Tuning.END_INPUT_DELAY) {
        val hint = if (isTouch(app)) "Tap JUMP to try again" else "Space or A: try again    Esc: title"
        drawHint(app, hint, middle + 2.5f * spacing)
    }
}

private val GAME_OVER_COLOR = Color(0xFF6A5AFFu)

/** Returns `true` while the player last used a finger, so the screens say what to touch. */
private fun isTouch(app: App): Boolean = app.input.lastUsedDevice == InputDevice.TOUCH

/** Covers everything the screen shows with [color], under the screen's text. */
private fun shade(app: App, color: Color) {
    val area = app.window.visibleArea
    app.canvas.drawRect(x = area.x, y = area.y, width = area.width, height = area.height, color = color, layer = 0)
}

/** Draws [text] centred across the screen with its top at [y]. */
private fun drawCentred(app: App, text: CharSequence, y: Float, scale: Float, color: Color = Color.WHITE) {
    drawShadowed(app, text, x = Tuning.WINDOW_WIDTH / 2f, y = y, scale = scale, color = color, align = TextAlign.CENTER)
}

/** Draws the line [text] of how to go on, small and pale, centred across the screen with its top at [y]. */
private fun drawHint(app: App, text: CharSequence, y: Float) {
    drawCentred(app, text, y, scale = Tuning.SMALL_TEXT_SCALE, color = Tuning.HINT_COLOR)
}

/** Draws [text] with its anchor at ([x], [y]) over a dark copy a little down and to the right. */
private fun drawShadowed(app: App, text: CharSequence, x: Float, y: Float, scale: Float, color: Color = Color.WHITE, align: TextAlign = TextAlign.LEFT) {
    app.canvas.drawText(app.assets.defaultFont, text, x = x, y = y, color = color, scale = scale, align = align, layer = 2, shadow = TEXT_SHADOW)
}

/** The shadow under every line of screen text. */
private val TEXT_SHADOW = TextShadow(Tuning.TEXT_SHADOW_OFFSET, Tuning.TEXT_SHADOW_OFFSET, Tuning.TEXT_SHADOW_COLOR)
