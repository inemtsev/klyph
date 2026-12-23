package klyph.topple

import klyph.app.App
import klyph.app.visibleArea
import klyph.platform.Color
import klyph.scene.elapsedSeconds
import klyph.text.TextAlign
import klyph.text.TextShadow
import kotlin.math.min
import kotlin.math.sin

// Everything drawn through app.canvas in screen space, in design units from the design rectangle's
// top-left corner, which the engine keeps inside a phone's safe area: the HUD and the text of each
// screen, with the engine's built-in font and a drop shadow so it reads on the sky. Icons are drawn
// at two design units per texel, as the world is. While the player last used a finger, the lines
// that name keys say to tap instead.

/**
 * Draws the HUD: the level's number and name and a stone for each stone left in the top-left
 * corner, the score and a goblin for each goblin left in the top-right corner. While the player
 * last used a finger, the score and goblins stop short of that corner, where the pause button is.
 */
fun Round.drawHud(app: App) {
    val art = game.art
    val margin = Tuning.HUD_MARGIN
    val right = Tuning.WINDOW_WIDTH - if (isTouch(app)) Tuning.HUD_PAUSE_BUTTON_MARGIN else margin
    val text = game.text
    text.clear()
    text.append("Level ").append(level.number).append("  ").append(level.name)
    drawShadowed(app, text, x = margin, y = margin, scale = Tuning.SMALL_TEXT_SCALE, color = Tuning.HINT_COLOR)
    val icon = Tuning.HUD_ICON
    for (index in 0 until stonesLeft) {
        val x = margin + icon / 2 + index * (icon + 6f)
        app.canvas.drawSprite(art.shot, x = x, y = margin + 40f, width = icon, height = icon, layer = 1)
    }
    text.clear()
    text.append("Score ").append(score)
    drawShadowed(app, text, x = right, y = margin, scale = Tuning.TEXT_SCALE, align = TextAlign.RIGHT)
    val goblinWidth = art.goblin.width * 2f
    val goblinHeight = art.goblin.height * 2f
    for (index in 0 until goblinsLeft) {
        val x = right - goblinWidth / 2 - index * (goblinWidth + 4f)
        app.canvas.drawSprite(art.goblin, x = x, y = margin + 40f + goblinHeight / 2, width = goblinWidth, height = goblinHeight, layer = 1)
    }
}

/** Draws the game's name, what to do, how to start or go on, and the controls, over the scenery. */
fun drawTitle(app: App) {
    val seconds = app.scenes.current.elapsedSeconds
    val height = Tuning.WINDOW_HEIGHT.toFloat()
    shade(app, Tuning.TITLE_SHADE)
    // Screen text is drawn after the whole world, so it is always over the clouds; a dark band
    // behind the name and the line under it keeps the white letters readable on a white cloud.
    val top = height * 0.14f
    val subtitle = top + 2.6f * Tuning.LINE_SPACING
    val bandHeight = subtitle - top + 2 * TITLE_BAND_MARGIN
    val area = app.window.visibleArea
    val bandTop = top - TITLE_BAND_MARGIN
    app.canvas.drawRect(x = area.x, y = bandTop, width = area.width, height = bandHeight, color = Tuning.TITLE_BAND, layer = 1)
    // The name bobs gently, three design units each way.
    drawCentred(app, "TOPPLE", top + 3f * sin(seconds * 2f), scale = Tuning.TITLE_TEXT_SCALE, color = Tuning.TITLE_COLOR)
    drawCentred(app, "Knock the goblins off their towers!", subtitle, scale = Tuning.TEXT_SCALE)
    val game = app.game
    val text = game.text
    text.clear()
    text.append(if (isTouch(app)) "Tap to " else "Press Space or click to ")
    if (game.isCampaignUnderWay) text.append("continue at level ").append(game.nextLevelIndex + 1) else text.append("start")
    drawCentred(app, text, height * 0.5f, scale = Tuning.TEXT_SCALE, color = Tuning.HINT_COLOR)
    val best = game.bestScore
    if (best > 0) {
        text.clear()
        text.append("Best ").append(best)
        drawCentred(app, text, height * 0.5f + Tuning.LINE_SPACING, scale = Tuning.SMALL_TEXT_SCALE)
    }
    val hints = height * 0.5f + 2.4f * Tuning.LINE_SPACING
    if (isTouch(app)) {
        drawHint(app, "Drag back from the sling, let go to throw", hints)
    } else {
        drawHint(app, "Mouse: drag back from the sling, let go to throw", hints)
        drawHint(app, "Keys: arrows aim, hold Space to pull   Esc: pause", hints + 0.8f * Tuning.LINE_SPACING)
        if (game.isCampaignUnderWay) drawHint(app, "N: new game", hints + 1.6f * Tuning.LINE_SPACING)
    }
}

/** How far the band behind the title reaches above the name and below the line under it, in design units. */
private const val TITLE_BAND_MARGIN = 28f

/** Darkens the frozen level and draws the HUD, "Paused" and how to go on. */
fun drawPause(app: App) {
    shade(app, Tuning.PAUSE_SHADE)
    app.resources.getOrNull<Round>()?.drawHud(app)
    val middle = Tuning.WINDOW_HEIGHT / 2f
    drawCentred(app, "PAUSED", middle - 2 * Tuning.LINE_SPACING, scale = Tuning.BIG_TEXT_SCALE)
    val hint = if (isTouch(app)) "Tap to keep playing" else "Esc or Start: back to the castle"
    drawHint(app, hint, middle + Tuning.LINE_SPACING / 2)
}

/**
 * Draws the level cleared screen over the frozen level: the stars, which appear one by one, the
 * goblins and stones left with what each is worth, the level's score and the campaign's.
 */
fun drawClear(app: App) {
    val scene = app.scenes.current
    val round = app.round
    val game = round.game
    val text = game.text
    val middle = Tuning.WINDOW_HEIGHT / 2f
    val spacing = Tuning.LINE_SPACING
    shade(app, Tuning.END_SHADE)
    drawCentred(app, "LEVEL CLEAR!", middle - 6f * spacing, scale = Tuning.BIG_TEXT_SCALE, color = Tuning.TITLE_COLOR)
    drawStars(app, round.stars, middle - 2.9f * spacing, scene.elapsedSeconds)
    text.clear()
    text.append("Goblins  ").append(round.goblinsDown).append(" x ").append(Tuning.GOBLIN_POINTS).append(" = ").append(round.score)
    drawCentred(app, text, middle - 1f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    text.clear()
    text.append("Stones left  ").append(round.stonesLeft).append(" x ").append(Tuning.STONE_BONUS).append(" = ").append(round.stoneBonus)
    drawCentred(app, text, middle - 0.2f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    text.clear()
    text.append("Level score  ").append(round.score + round.stoneBonus)
    drawCentred(app, text, middle + 0.9f * spacing, scale = Tuning.TEXT_SCALE, color = Tuning.TITLE_COLOR)
    text.clear()
    text.append("Total  ").append(game.campaignScore)
    drawCentred(app, text, middle + 2.1f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    if (scene.elapsed >= Tuning.END_INPUT_DELAY) {
        val isLast = round.level.number == Levels.all.size
        val next = when {
            isTouch(app) -> if (isLast) "Tap: final score" else "Tap: next level"
            isLast -> "Space or click: final score"
            else -> "Space or click: next level"
        }
        drawHint(app, next, middle + 3.6f * spacing)
    }
}

/** Draws the fail screen over the frozen level: how many goblins were left, and the ways on. */
fun drawFail(app: App) {
    val scene = app.scenes.current
    val round = app.round
    val text = round.game.text
    val middle = Tuning.WINDOW_HEIGHT / 2f
    shade(app, Tuning.END_SHADE)
    drawCentred(app, "OUT OF STONES", middle - 3f * Tuning.LINE_SPACING, scale = Tuning.BIG_TEXT_SCALE, color = Tuning.FAIL_COLOR)
    text.clear()
    text.append("Goblins still standing  ").append(round.goblinsLeft)
    drawCentred(app, text, middle - 0.5f * Tuning.LINE_SPACING, scale = Tuning.TEXT_SCALE)
    if (scene.elapsed >= Tuning.END_INPUT_DELAY) {
        val hint = if (isTouch(app)) "Tap to try again" else "Space or click: try again    Esc: title"
        drawHint(app, hint, middle + 1.5f * Tuning.LINE_SPACING)
    }
}

/** Draws the final score after the last level: each level's name, stars and score, and the total. */
fun drawFinale(app: App) {
    val scene = app.scenes.current
    val game = app.game
    val text = game.text
    val middle = Tuning.WINDOW_HEIGHT / 2f
    val spacing = Tuning.LINE_SPACING
    shade(app, Tuning.END_SHADE)
    drawCentred(app, "THE CASTLE IS FREE!", middle - 6f * spacing, scale = Tuning.BIG_TEXT_SCALE, color = Tuning.TITLE_COLOR)
    for (index in Levels.all.indices) {
        val y = middle - 3f * spacing + index * 1.2f * spacing
        text.clear()
        text.append(index + 1).append("  ").append(Levels.all[index].name)
        drawShadowed(app, text, x = Tuning.WINDOW_WIDTH * 0.2f, y = y, scale = Tuning.SMALL_TEXT_SCALE)
        text.clear()
        text.append(game.levelScores[index])
        drawShadowed(app, text, x = Tuning.WINDOW_WIDTH * 0.8f, y = y, scale = Tuning.SMALL_TEXT_SCALE, align = TextAlign.RIGHT)
        for (star in 0 until STAR_COUNT) {
            val color = if (star < game.levelStars[index]) Color.WHITE else Tuning.DIM_STAR
            val x = Tuning.WINDOW_WIDTH * 0.55f + star * 30f
            app.canvas.drawSprite(game.art.star, x = x, y = y + 7f, width = 24f, height = 23f, color = color, layer = 1)
        }
    }
    text.clear()
    text.append("Total  ").append(game.campaignScore)
    drawCentred(app, text, middle + 1.2f * spacing, scale = Tuning.TEXT_SCALE, color = Tuning.TITLE_COLOR)
    text.clear()
    text.append("Best  ").append(game.bestScore)
    drawCentred(app, text, middle + 2.4f * spacing, scale = Tuning.SMALL_TEXT_SCALE)
    if (scene.elapsed >= Tuning.END_INPUT_DELAY) {
        val hint = if (isTouch(app)) "Tap to play again" else "Space or click: play again    Esc: title"
        drawHint(app, hint, middle + 4f * spacing)
    }
}

private const val STAR_COUNT = 3

/**
 * Draws three big stars centred across the screen at [y], the first [earned] gold and the rest
 * dim. Each appears [STAR_DELAY] seconds after the one before, counted by [seconds] on the screen's
 * own clock, and pops in larger than it ends.
 */
private fun drawStars(app: App, earned: Int, y: Float, seconds: Float) {
    val star = app.game.art.star
    val size = star.width * BIG_STAR_SCALE
    for (index in 0 until STAR_COUNT) {
        val shown = seconds - (index + 1) * STAR_DELAY
        if (shown < 0f) continue
        val pop = 1f + 0.5f * (1f - min(1f, shown / STAR_POP_SECONDS))
        val x = Tuning.WINDOW_WIDTH / 2f + (index - 1) * (size + 24f)
        val color = if (index < earned) Color.WHITE else Tuning.DIM_STAR
        val width = size * pop
        app.canvas.drawSprite(star, x = x, y = y, width = width, height = width * star.height / star.width, color = color, layer = 1)
    }
}

private const val BIG_STAR_SCALE = 4f
private const val STAR_DELAY = 0.3f
private const val STAR_POP_SECONDS = 0.2f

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
private fun drawShadowed(
    app: App,
    text: CharSequence,
    x: Float,
    y: Float,
    scale: Float,
    color: Color = Color.WHITE,
    align: TextAlign = TextAlign.LEFT,
) {
    val font = app.assets.defaultFont
    app.canvas.drawText(font, text, x = x, y = y, color = color, scale = scale, align = align, layer = 2, shadow = TEXT_SHADOW)
}

/** The shadow under every line of screen text. */
private val TEXT_SHADOW = TextShadow(Tuning.TEXT_SHADOW_OFFSET, Tuning.TEXT_SHADOW_OFFSET, Tuning.TEXT_SHADOW_COLOR)
