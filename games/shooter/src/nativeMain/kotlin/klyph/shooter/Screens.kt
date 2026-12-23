package klyph.shooter

import klyph.app.App
import klyph.app.visibleArea
import klyph.entity.Transform
import klyph.input.InputDevice
import klyph.platform.Color
import klyph.render.DrawSpace
import klyph.text.TextAlign

// The text of every screen, drawn with the engine's built-in font in screen space from RENDER
// systems, and the boss's health bar in world space. Lines are centred on the design size and laid
// out from its middle, in design units, so they keep clear of a phone's camera housing and home
// indicator.

/**
 * Draws the score, the lives and the wave in the top-left corner of the design rectangle, and while
 * a wave starts its number, and "Boss" on a boss wave, in the middle of the screen.
 */
fun Round.drawHud(app: App) {
    val text = game.text
    val wave = app.wave
    text.clear()
    text.append("Score ").append(score).append('\n').append("Lives ").append(lives).append('\n').append("Wave ").append(wave.number)
    app.canvas.drawText(app.assets.defaultFont, text, x = Tuning.HUD_MARGIN, y = Tuning.HUD_MARGIN, scale = Tuning.TEXT_SCALE, layer = 1)
    if (wave.bannerTimer <= 0f) return
    text.clear()
    text.append("Wave ").append(wave.number)
    val top = Tuning.DESIGN_HEIGHT / 3f
    drawCentred(app, text, top, scale = Tuning.TITLE_TEXT_SCALE)
    if (wave.isBoss) drawCentred(app, "Boss", top + 2 * Tuning.LINE_SPACING, color = Tuning.BOSS_BAR_FILL)
}

/** Draws the boss's hit points as a bar above it, in the world, so it moves with the boss. */
fun drawBossBar(app: App) {
    val canvas = app.canvas
    app.world.forEach(Boss, Enemy, Transform) { _, _, enemy, transform ->
        val x = transform.x - Tuning.BOSS_BAR_WIDTH / 2
        val y = transform.y - Tuning.BOSS_SIZE / 2 - Tuning.BOSS_BAR_GAP - Tuning.BOSS_BAR_HEIGHT
        val share = enemy.hitPoints.toFloat() / enemy.kind.hitPoints
        canvas.drawRect(x, y, Tuning.BOSS_BAR_WIDTH, Tuning.BOSS_BAR_HEIGHT, Tuning.BOSS_BAR_BACK, layer = Tuning.LAYER_EFFECTS, space = DrawSpace.WORLD)
        canvas.drawRect(x, y, Tuning.BOSS_BAR_WIDTH * share, Tuning.BOSS_BAR_HEIGHT, Tuning.BOSS_BAR_FILL, layer = Tuning.LAYER_EFFECTS, space = DrawSpace.WORLD)
    }
}

/** Draws the game's name, how to start, the best score so far and, unless the player uses touch, the keys in small print. */
fun drawTitle(app: App) {
    val game = app.game
    val middle = Tuning.DESIGN_HEIGHT / 2f
    val isTouch = app.input.lastUsedDevice == InputDevice.TOUCH
    drawCentred(app, "KLYPH SHOOTER", middle - 3 * Tuning.LINE_SPACING, scale = Tuning.TITLE_TEXT_SCALE)
    drawCentred(app, if (isTouch) "Tap to start" else "Press Space or Start", middle)
    game.text.clear()
    game.text.append("Best ").append(game.bestScore)
    drawCentred(app, game.text, middle + Tuning.LINE_SPACING)
    if (isTouch) return
    drawCentred(
        app,
        "F3: debug overlay    Escape: quit",
        Tuning.DESIGN_HEIGHT - Tuning.HUD_MARGIN - Tuning.LINE_SPACING,
        color = Tuning.HINT_COLOR,
    )
}

/** Darkens the frozen game and draws the score, "Paused" and how to resume. */
fun drawPause(app: App) {
    val area = app.window.visibleArea
    app.canvas.drawRect(x = area.x, y = area.y, width = area.width, height = area.height, color = Tuning.PAUSE_SHADE)
    app.resources.getOrNull<Round>()?.drawHud(app)
    val middle = Tuning.DESIGN_HEIGHT / 2f
    drawCentred(app, "Paused", middle - 2 * Tuning.LINE_SPACING, scale = Tuning.TITLE_TEXT_SCALE)
    val hint = if (app.input.lastUsedDevice == InputDevice.TOUCH) "Tap to resume" else "Escape or Start to resume"
    drawCentred(app, hint, middle, color = Tuning.HINT_COLOR)
}

/** Draws the final score, the best score and the way on. */
fun drawGameOver(app: App) {
    val game = app.game
    val text = game.text
    val middle = Tuning.DESIGN_HEIGHT / 2f
    drawCentred(app, "GAME OVER", middle - 3 * Tuning.LINE_SPACING, scale = Tuning.TITLE_TEXT_SCALE)
    text.clear()
    text.append("Score ").append(game.lastScore)
    drawCentred(app, text, middle)
    text.clear()
    text.append("Best ").append(game.bestScore)
    drawCentred(app, text, middle + Tuning.LINE_SPACING)
    val hint = if (app.input.lastUsedDevice == InputDevice.TOUCH) "Tap to retry" else "Space to retry, Escape for title"
    drawCentred(app, hint, middle + 3 * Tuning.LINE_SPACING, color = Tuning.HINT_COLOR)
}

/** Draws [text] centred across the design size with its top at [y], above the pause shade. */
private fun drawCentred(app: App, text: CharSequence, y: Float, scale: Float = Tuning.TEXT_SCALE, color: Color = Color.WHITE) {
    val x = Tuning.DESIGN_WIDTH / 2f
    app.canvas.drawText(app.assets.defaultFont, text, x = x, y = y, color = color, scale = scale, align = TextAlign.CENTER, layer = 1)
}
