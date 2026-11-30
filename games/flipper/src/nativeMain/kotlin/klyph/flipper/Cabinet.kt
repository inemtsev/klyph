package klyph.flipper

import klyph.app.App
import klyph.app.elapsedSeconds
import klyph.platform.Color
import klyph.platform.lerp
import klyph.platform.withAlpha
import klyph.render.TextureRegion
import klyph.render.aspectRatio
import klyph.render.lookAt
import klyph.scene.elapsedSeconds
import klyph.text.TextAlign
import kotlin.math.min
import kotlin.math.sin

// The cabinet around the table, drawn with app.canvas in screen space: the score display and the
// mode lamps on the left, the cantina on the right, and the words of the title, pause and game
// over screens. Everything is laid out on a 1280 by 720 design and scaled to the window, as the
// camera scales the table, so a fullscreen window shows the same picture, larger.

/**
 * The design's place in the window: [scale] points per design unit and the window position of
 * the design's top-left corner. [fitCabinet] works it out each frame; the game keeps one, as
 * [Game.cabinet].
 */
class Cabinet {
    var scale = 1f
        private set
    var left = 0f
        private set
    var top = 0f
        private set

    /** Returns the window x of design x [x]. */
    fun x(x: Float): Float = left + x * scale

    /** Returns the window y of design y [y]. */
    fun y(y: Float): Float = top + y * scale

    /** Returns [length] design units in window points. */
    fun size(length: Float): Float = length * scale

    /** Fits the design into a window of [width] by [height] points, centred, as large as it fits. */
    fun fit(width: Float, height: Float) {
        scale = min(width / Tuning.WINDOW_WIDTH, height / Tuning.WINDOW_HEIGHT)
        left = (width - Tuning.WINDOW_WIDTH * scale) / 2f
        top = (height - Tuning.WINDOW_HEIGHT * scale) / 2f
    }

    override fun toString(): String = "Cabinet(scale=$scale, left=$left, top=$top)"
}

/**
 * App-level LATE_UPDATE system: fits the design to the window, and points the camera at the
 * design's middle with the same scale, so the table's world units line up with the cabinet.
 */
fun fitCabinet(app: App) {
    val cabinet = app.game.cabinet
    cabinet.fit(app.camera.viewportWidth, app.camera.viewportHeight)
    app.camera.zoom = cabinet.scale
    app.camera.lookAt(Tuning.WINDOW_WIDTH / 2f, Tuning.WINDOW_HEIGHT / 2f)
}

/** App-level RENDER system: draws both side panels. */
fun drawCabinet(app: App) {
    drawLeftPanel(app)
    drawRightPanel(app)
}

// ---- The left panel ------------------------------------------------------------------------

private const val PANEL_TOP = 16f
private const val PANEL_BOTTOM = 704f
private const val LEFT_PANEL_X = 16f
private const val RIGHT_PANEL_X = 844f
private const val PANEL_WIDTH = 420f

/** Size of the display's dots, and their spacing. */
private const val DOT_PITCH = 3f
private const val DOT_SIZE = 2.5f

/** How much of its cell a dot fills across, [DOT_SIZE] over [DOT_PITCH]. */
internal const val DOT_FILL = DOT_SIZE / DOT_PITCH
private const val DISPLAY_X = LEFT_PANEL_X + (PANEL_WIDTH - DotMatrix.COLUMNS * DOT_PITCH) / 2f
private const val DISPLAY_Y = 38f

private const val LAMP_ROWS_Y = 210f
private const val LAMP_ROW_SPACING = 32f
private const val LAMP_X = 236f
private const val LAMP_SPACING = 30f
private const val LAMP_SIZE = 18f

/** The display, the mode lamps, the controls and the high score. */
private fun drawLeftPanel(app: App) {
    val game = app.game
    drawPanel(app, LEFT_PANEL_X, Tuning.CYAN)
    drawDisplay(app, game.display)
    drawLamps(app)
    drawControls(app)
    val text = game.text
    text.clear()
    text.append("HIGH SCORE  ")
    appendScore(text, game.highScore)
    label(app, text, LEFT_PANEL_X + PANEL_WIDTH / 2f, 664f, scale = 2f, color = Tuning.AMBER, align = TextAlign.CENTER)
}

/** Draws a panel's dark face and its neon frame, [PANEL_WIDTH] wide from design x [x]. */
private fun drawPanel(app: App, x: Float, color: Color) {
    rect(app, x - 3f, PANEL_TOP - 3f, PANEL_WIDTH + 6f, PANEL_BOTTOM - PANEL_TOP + 6f, color.withAlpha(0.8f), layer = 0)
    rect(app, x, PANEL_TOP, PANEL_WIDTH, PANEL_BOTTOM - PANEL_TOP, Tuning.PANEL, layer = 1)
}

/**
 * Draws the score display: its bezel, the grid of unlit dots and, over them, the dots that are lit.
 *
 * The unlit grid is one quad that repeats [Art.dotCell], so only the lit dots, a few hundred at
 * most, are drawn one by one. Drawing all 4 096 dots as sprites every frame was enough to halve
 * the frame rate of the debug build.
 */
private fun drawDisplay(app: App, display: DotMatrix) {
    val canvas = app.canvas
    val art = app.game.art
    val cabinet = app.game.cabinet
    val width = DotMatrix.COLUMNS * DOT_PITCH
    val height = DotMatrix.ROWS * DOT_PITCH
    rect(app, DISPLAY_X - 10f, DISPLAY_Y - 10f, width + 20f, height + 20f, Color(0x000000FFu), layer = 2)
    canvas.drawTiled(
        art.dotCell,
        x = cabinet.x(DISPLAY_X),
        y = cabinet.y(DISPLAY_Y),
        width = cabinet.size(width),
        height = cabinet.size(height),
        tileWidth = cabinet.size(DOT_PITCH),
        tileHeight = cabinet.size(DOT_PITCH),
        color = Tuning.DOT_DARK,
        layer = 3,
        originX = 0f,
        originY = 0f,
    )
    // The lit dots go in the layer above: quads of different textures in one layer may be drawn
    // in any order, and these must cover the dark dots under them.
    val size = cabinet.size(DOT_SIZE)
    for (y in 0 until DotMatrix.ROWS) {
        for (x in 0 until DotMatrix.COLUMNS) {
            val level = display.brightnessAt(x, y)
            if (level <= 0f) continue
            canvas.drawSprite(
                art.dot,
                x = cabinet.x(DISPLAY_X + (x + 0.5f) * DOT_PITCH),
                y = cabinet.y(DISPLAY_Y + (y + 0.5f) * DOT_PITCH),
                width = size,
                height = size,
                color = Tuning.DOT_DARK.lerp(Tuning.DOT_LIT, level),
                layer = 4,
            )
        }
    }
}

/** Draws the rows of mode lamps under the display, each with its name. No game yet, no lamps lit. */
private fun drawLamps(app: App) {
    val match = app.resources.getOrNull<Match>()
    label(app, "MODES", LEFT_PANEL_X + 24f, LAMP_ROWS_Y - 36f, scale = 1.5f, color = Tuning.HINT)
    var y = LAMP_ROWS_Y
    lampLabel(app, "LANES", y)
    for (i in 0 until 3) lamp(app, i, y, Tuning.CYAN, isLit = match != null && match.lanesLit[i])
    y += LAMP_ROW_SPACING
    lampLabel(app, "DROP BANK", y)
    for (i in 0 until 4) lamp(app, i, y, Tuning.AMBER, isLit = match != null && match.table.targets[i].isDown)
    y += LAMP_ROW_SPACING
    lampLabel(app, "LAST CALL", y)
    for (i in 0 until Tuning.LAST_CALLS_FOR_MULTIBALL) {
        lamp(app, i, y, Tuning.MAGENTA, isLit = match != null && (i < match.lastCalls || match.isMultiballPending))
    }
    drawBonusLamps(app, match, y + LAMP_ROW_SPACING)
}

/** Draws the last three rows of lamps, from design y [top]: the multiplier, multiball and the ball saver. */
private fun drawBonusLamps(app: App, match: Match?, top: Float) {
    val blinkOn = (app.time.elapsedSeconds * 4f).toInt() % 2 == 0
    var y = top
    lampLabel(app, "BONUS X", y)
    for (i in 0 until Tuning.MAX_MULTIPLIER) lamp(app, i, y, Tuning.AMBER, isLit = match != null && i < match.multiplier)
    y += LAMP_ROW_SPACING
    lampLabel(app, "MULTIBALL", y)
    lamp(app, 0, y, Tuning.MAGENTA, isLit = match != null && (match.isMultiball || (match.isMultiballPending && blinkOn)))
    y += LAMP_ROW_SPACING
    lampLabel(app, "BALL SAVER", y)
    // It blinks for its last three seconds.
    lamp(app, 0, y, Tuning.CYAN, isLit = match != null && match.saverSeconds > 0f && (match.saverSeconds > 3f || blinkOn))
}

/** Draws the name of the row of lamps at design y [y]. */
private fun lampLabel(app: App, name: String, y: Float) {
    label(app, name, LEFT_PANEL_X + 24f, y - 6f, scale = 1.5f, color = Tuning.TEXT)
}

/** Draws lamp number [index] of a row at design y [y] in [color], with a halo when [isLit]. */
private fun lamp(app: App, index: Int, y: Float, color: Color, isLit: Boolean) {
    val art = app.game.art
    val x = LAMP_X + index * LAMP_SPACING
    if (isLit) sprite(app, art.glow, x, y, LAMP_SIZE * 2.6f, color.withAlpha(0.7f), layer = 3)
    sprite(app, art.lamp, x, y, LAMP_SIZE, if (isLit) color else Tuning.LAMP_OFF, layer = 4)
}

/** Draws the controls, in a block under the lamps. */
private fun drawControls(app: App) {
    val x = LEFT_PANEL_X + 24f
    var y = 408f
    label(app, "CONTROLS", x, y, scale = 1.5f, color = Tuning.HINT)
    for (line in CONTROLS) {
        y += 26f
        label(app, line.first, x, y, scale = 1.5f, color = Tuning.CYAN)
        label(app, line.second, x + 168f, y, scale = 1.5f, color = Tuning.TEXT)
    }
}

private val CONTROLS = listOf(
    "L SHIFT / Z" to "LEFT FLIPPER",
    "R SHIFT / /" to "RIGHT FLIPPERS",
    "SPACE / DOWN" to "HOLD: PLUNGER",
    "ESC / P" to "PAUSE",
    "F11" to "FULLSCREEN",
    "GAMEPAD" to "SHOULDERS, A",
)

// ---- The right panel -----------------------------------------------------------------------

/** The cantina behind the glass, and the rules under it. */
private fun drawRightPanel(app: App) {
    val art = app.game.art
    drawPanel(app, RIGHT_PANEL_X, Tuning.MAGENTA)
    val width = CANTINA_WIDTH
    val height = width / art.cantina.aspectRatio
    val x = RIGHT_PANEL_X + PANEL_WIDTH / 2f
    val top = PANEL_TOP + 14f
    rect(app, x - width / 2f - 4f, top - 4f, width + 8f, height + 8f, Color(0x000000FFu), layer = 2)
    sprite(app, art.cantina, x, top + height / 2f, width, Color.WHITE, layer = 3, height = height)
    // The sign's neon flickers now and then, as old tubes do.
    val seconds = app.time.elapsedSeconds
    if (sin(seconds * 13f) > 0.97f) rect(app, x - width / 2f, top, width, height * 0.22f, Color(0f, 0f, 0f, 0.2f), layer = 4)
    var lineY = top + height + 22f
    label(app, "HOW TO SCORE", RIGHT_PANEL_X + 24f, lineY, scale = 1.5f, color = Tuning.MAGENTA)
    for (line in RULES) {
        lineY += 20f
        label(app, line, RIGHT_PANEL_X + 24f, lineY, scale = 1.5f, color = Tuning.HINT)
    }
}

/** Width of the cantina picture in the right panel. */
private const val CANTINA_WIDTH = 350f

private val RULES = listOf(
    "TOP LANES  ALL 3 LIT: BONUS X",
    "DROP BANK  ALL 4: ADVANCE",
    "LEFT ORBIT  LAPS IN A ROW",
    "SAUCER  3 LAST CALLS: MULTIBALL",
)

// ---- Words over the table ------------------------------------------------------------------

/** Title scene RENDER system: darkens the table and asks for a start. */
fun drawTitle(app: App) {
    shadeTable(app)
    val middle = Playfield.CENTER_X
    // A darker band behind the name, so the bumper under it does not show through the letters.
    rect(app, Playfield.LEFT, 232f, Playfield.PLAYFIELD_RIGHT - Playfield.LEFT, 80f, TITLE_BAND, layer = 11)
    label(app, "THE LAST ORBIT", middle, 250f, scale = 3f, color = Tuning.CYAN, align = TextAlign.CENTER)
    label(app, "a klyph pinball table", middle, 290f, scale = 1.5f, color = Tuning.HINT, align = TextAlign.CENTER)
    if ((app.time.elapsedSeconds * 2f).toInt() % 2 == 0) {
        label(app, "PRESS SPACE TO PLAY", middle, 380f, scale = 2f, color = Tuning.AMBER, align = TextAlign.CENTER)
    }
    label(app, "Esc quits", middle, 420f, scale = 1.5f, color = Tuning.HINT, align = TextAlign.CENTER)
}

private val TITLE_BAND = Color(0x05030CE0u)

/** Pause scene RENDER system: darkens the frozen table. */
fun drawPause(app: App) {
    shadeTable(app)
    label(app, "PAUSED", Playfield.CENTER_X, 320f, scale = 3f, color = Tuning.TEXT, align = TextAlign.CENTER)
    label(app, "Esc or P to play on", Playfield.CENTER_X, 360f, scale = 1.5f, color = Tuning.HINT, align = TextAlign.CENTER)
}

/** Game over scene RENDER system: the score and the way on. */
fun drawGameOver(app: App) {
    val game = app.game
    shadeTable(app)
    label(app, "GAME OVER", Playfield.CENTER_X, 270f, scale = 3f, color = Tuning.MAGENTA, align = TextAlign.CENTER)
    val text = game.text
    text.clear()
    text.append("SCORE ")
    appendScore(text, app.match.score)
    label(app, text, Playfield.CENTER_X, 320f, scale = 2f, color = Tuning.AMBER, align = TextAlign.CENTER)
    if (app.scenes.current.elapsedSeconds >= Tuning.END_INPUT_DELAY) {
        label(app, "Space: play again   Esc: title", Playfield.CENTER_X, 380f, scale = 1.5f, color = Tuning.HINT, align = TextAlign.CENTER)
    }
}

/** Covers the table with a dark shade, under the words of a screen. */
private fun shadeTable(app: App) {
    rect(app, Playfield.LEFT - 8f, 0f, Playfield.RIGHT - Playfield.LEFT + 16f, Tuning.WINDOW_HEIGHT.toFloat(), Tuning.SHADE, layer = 10)
}

// ---- Drawing in design units ---------------------------------------------------------------

/** Draws a rectangle with its top-left corner at design point ([x], [y]). */
private fun rect(app: App, x: Float, y: Float, width: Float, height: Float, color: Color, layer: Int) {
    val cabinet = app.game.cabinet
    app.canvas.drawRect(cabinet.x(x), cabinet.y(y), cabinet.size(width), cabinet.size(height), color, layer = layer)
}

/** Draws [region] centred on design point ([x], [y]), [width] wide and [height] tall. */
private fun sprite(app: App, region: TextureRegion, x: Float, y: Float, width: Float, color: Color, layer: Int, height: Float = width) {
    val cabinet = app.game.cabinet
    app.canvas.drawSprite(region, cabinet.x(x), cabinet.y(y), cabinet.size(width), cabinet.size(height), color = color, layer = layer)
}

/** Draws [text] with the built-in font, its top at design y [y] and aligned on design x [x]. */
private fun label(app: App, text: CharSequence, x: Float, y: Float, scale: Float, color: Color, align: TextAlign = TextAlign.LEFT) {
    val cabinet = app.game.cabinet
    app.canvas.drawText(
        app.assets.defaultFont,
        text,
        x = cabinet.x(x),
        y = cabinet.y(y),
        color = color,
        scale = cabinet.size(scale),
        align = align,
        layer = 12,
    )
}
