package klyph.sandbox

import klyph.app.App
import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.runApp
import klyph.app.safeArea
import klyph.app.visibleArea
import klyph.event.KeyPressed
import klyph.event.WindowSafeAreaChanged
import klyph.math.Rect
import klyph.platform.Color
import klyph.platform.KeyCode
import klyph.platform.Sdl
import klyph.render.DesignSize
import klyph.render.DrawSpace
import klyph.render.ScaleMode
import klyph.text.TextAlign
import kotlin.math.abs
import kotlin.math.round

/** The design size of the scale-mode scene: small, so the scale of each mode is easy to read off a screenshot. */
private const val DESIGN_WIDTH = 320
private const val DESIGN_HEIGHT = 180

/** The spacing of the world grid in world units, which are design units at zoom 1. */
private const val GRID = 20f

/** The window size `AppConfig` opens without `KLYPH_WINDOW`, in points. */
private const val DEFAULT_WIDTH = 1280
private const val DEFAULT_HEIGHT = 720

private val DESIGN_COLOR = Color(red = 0.1f, green = 0.12f, blue = 0.3f)
private val GRID_COLOR = Color(red = 1f, green = 1f, blue = 1f, alpha = 0.15f)
private val DISC_COLOR = Color(red = 0.9f, green = 0.5f, blue = 0.2f)
private val FINGER_COLOR = Color(red = 1f, green = 0.85f, blue = 0.2f, alpha = 0.8f)

// The three rectangles, each outlined inside itself and thinner than the one around it, so where
// edges meet all three colours show side by side.
private val VISIBLE_COLOR = Color(red = 1f, green = 0.2f, blue = 0.8f)
private val SAFE_COLOR = Color(red = 0.2f, green = 1f, blue = 0.4f)
private val DESIGN_EDGE_COLOR = Color(red = 1f, green = 0.9f, blue = 0.2f)

/**
 * Returns the [ScaleMode] a `KLYPH_DESIGN` value names, `expand`, `fit`, `integer` or `stretch` in
 * any letter case, or `null` when it names none.
 */
internal fun scaleModeOrNull(value: String): ScaleMode? = ScaleMode.entries.firstOrNull { it.name.equals(value, ignoreCase = true) }

/**
 * Returns the window size a `KLYPH_WINDOW=<width>x<height>` value names in points, such as
 * `1024x576`, or `null` when it names none.
 */
internal fun windowSizeOrNull(value: String?): Pair<Int, Int>? {
    val match = value?.let { Regex("""(\d{1,5})x(\d{1,5})""").matchEntire(it) }
    val width = match?.groupValues?.get(1)?.toInt() ?: 0
    val height = match?.groupValues?.get(2)?.toInt() ?: 0
    return if (width > 0 && height > 0) width to height else null
}

/** Returns the design size of the scale-mode scene in [mode]. */
internal fun designSizeOf(mode: ScaleMode): DesignSize = DesignSize(DESIGN_WIDTH, DESIGN_HEIGHT, mode)

/**
 * Returns the sandbox's config before `AppConfig.fromEnvironment`: the plain one, or with
 * `KLYPH_DESIGN` the scale-mode scene's design size, and with `KLYPH_WINDOW` that window size.
 *
 * @throws IllegalArgumentException if `KLYPH_DESIGN` names no scale mode.
 */
internal fun sandboxConfig(): AppConfig {
    val design = Sdl.environmentVariable("KLYPH_DESIGN")?.ifEmpty { null }?.let { value ->
        requireNotNull(scaleModeOrNull(value)) { "KLYPH_DESIGN is '$value', which is none of expand, fit, integer and stretch." }
    }
    val window = windowSizeOrNull(Sdl.environmentVariable("KLYPH_WINDOW"))
    if (design == null && window == null) return AppConfig(title = "klyph sandbox")
    return AppConfig(
        title = "klyph sandbox: ${design ?: "points"}",
        width = window?.first ?: DEFAULT_WIDTH,
        height = window?.second ?: DEFAULT_HEIGHT,
        designSize = design?.let(::designSizeOf),
    )
}

/**
 * Runs the scale-mode scene with [config], whose design size [designSizeOf] made, drawn so that a
 * screenshot shows the mapping. The visible area is filled teal and outlined in magenta, 3 units
 * thick, the safe area, which is cut to the visible area, is outlined in green, 2 units thick, and the design rectangle is navy with a
 * yellow outline 1 unit thick and its corners labelled in screen space, a world
 * grid every 20 units and a disc of 80 units, round unless the mode stretches, are drawn through
 * the camera, which sits on the design rectangle's center at zoom 1, so the grid's lines meet the
 * outline's corners. A white cross in screen space marks the mouse and a red square through the
 * camera marks its world position; the two lie on each other in every mode. The top lines name
 * the mode and the window size in pixels, then the visible area, the safe area and the design
 * rectangle, each in its outline's colour. Escape quits.
 */
internal fun runDesignScene(config: AppConfig) {
    val mode = config.designSize!!.scaleMode
    runApp(config) {
        clearColor = Color(red = 0.05f, green = 0.3f, blue = 0.35f)
        addSystem(Phase.RENDER) { app -> drawDesignScene(app, mode) }
        addSystem(Phase.UPDATE) { app ->
            app.events.forEach<KeyPressed> { if (it.key == KeyCode.ESCAPE) app.quit() }
            app.events.forEach<WindowSafeAreaChanged> { println("Design scene: safe area ${it.safeArea}.") }
        }
        addSystem(Phase.STARTUP) { app ->
            println("Design scene: ${windowOf(app)}, visible ${app.window.visibleArea}, safe ${app.window.safeArea}, ${app.camera}.")
        }
    }
}

/** Returns the window's drawable size in pixels and its density, as the design size is fitted to them. */
private fun windowOf(app: App): String = "window ${app.window.pixelWidth}x${app.window.pixelHeight} px at ${app.window.pixelDensity}"

private fun drawDesignScene(app: App, mode: ScaleMode) {
    val canvas = app.canvas
    val visible = app.window.visibleArea
    val width = DESIGN_WIDTH.toFloat()
    val height = DESIGN_HEIGHT.toFloat()
    val white = app.assets.whitePixel
    canvas.drawRect(x = 0f, y = 0f, width = width, height = height, color = DESIGN_COLOR, space = DrawSpace.BACKGROUND)
    // The world grid, through the camera, wider than any visible area.
    for (i in -10..26) canvas.drawRect(x = i * GRID, y = -200f, width = 0.5f, height = 580f, color = GRID_COLOR, space = DrawSpace.WORLD)
    for (j in -10..19) canvas.drawRect(x = -200f, y = j * GRID, width = 720f, height = 0.5f, color = GRID_COLOR, space = DrawSpace.WORLD)
    val disc = app.assets.disc(80)
    canvas.drawSprite(disc, x = width / 2, y = height / 2, width = 80f, height = 80f, color = DISC_COLOR, space = DrawSpace.WORLD)
    val safe = app.window.safeArea
    outline(app, visible, VISIBLE_COLOR, thickness = 3f, layer = 1)
    outline(app, safe, SAFE_COLOR, thickness = 2f, layer = 2)
    outline(app, Rect(0f, 0f, width, height), DESIGN_EDGE_COLOR, thickness = 1f, layer = 3)
    val font = app.assets.defaultFont
    canvas.drawText(font, "0,0", x = 4f, y = 4f)
    canvas.drawText(font, "$DESIGN_WIDTH,$DESIGN_HEIGHT", x = width - 4f, y = height - 12f, align = TextAlign.RIGHT)
    canvas.drawText(font, "$mode  ${windowOf(app)}", x = width / 2, y = 20f, align = TextAlign.CENTER)
    canvas.drawText(font, "visible ${textOf(visible)}", x = width / 2, y = 32f, color = VISIBLE_COLOR, align = TextAlign.CENTER)
    canvas.drawText(font, "safe ${textOf(safe)}", x = width / 2, y = 44f, color = SAFE_COLOR, align = TextAlign.CENTER)
    val designText = "design 0,0 ${DESIGN_WIDTH}x$DESIGN_HEIGHT"
    canvas.drawText(font, designText, x = width / 2, y = 56f, color = DESIGN_EDGE_COLOR, align = TextAlign.CENTER)
    // The mouse: a white cross in screen space and a red square at its world position, which lie on each other.
    val mouse = app.input.mouse
    canvas.drawRect(x = mouse.position.x - 6f, y = mouse.position.y - 0.5f, width = 12f, height = 1f, color = Color.WHITE, layer = 2)
    canvas.drawRect(x = mouse.position.x - 0.5f, y = mouse.position.y - 6f, width = 1f, height = 12f, color = Color.WHITE, layer = 2)
    canvas.drawSprite(
        white, x = mouse.worldPosition.x, y = mouse.worldPosition.y, width = 4f, height = 4f,
        color = Color(red = 1f, green = 0.2f, blue = 0.2f), space = DrawSpace.WORLD, layer = 1,
    )
    for (finger in app.input.fingers) {
        canvas.drawSprite(app.assets.disc(16), x = finger.position.x, y = finger.position.y, color = FINGER_COLOR)
    }
}

/** Draws the outline of [rect], in screen units, [thickness] units thick inside it, in [layer]. */
private fun outline(app: App, rect: Rect, color: Color, thickness: Float, layer: Int) {
    val canvas = app.canvas
    val (x, y) = rect.x to rect.y
    canvas.drawRect(x = x, y = y, width = rect.width, height = thickness, color = color, layer = layer)
    canvas.drawRect(x = x, y = y + rect.height - thickness, width = rect.width, height = thickness, color = color, layer = layer)
    canvas.drawRect(x = x, y = y, width = thickness, height = rect.height, color = color, layer = layer)
    canvas.drawRect(x = x + rect.width - thickness, y = y, width = thickness, height = rect.height, color = color, layer = layer)
}

/** Returns [rect] as `x,y wxh` in whole screen units, one decimal where it is not whole. */
private fun textOf(rect: Rect): String = "${numberOf(rect.x)},${numberOf(rect.y)} ${numberOf(rect.width)}x${numberOf(rect.height)}"

/** Returns [value] with no decimals when it is whole and one otherwise. */
private fun numberOf(value: Float): String {
    val tenths = round(value * 10f).toInt()
    val sign = if (tenths < 0) "-" else ""
    val size = abs(tenths)
    return if (size % 10 == 0) "$sign${size / 10}" else "$sign${size / 10}.${size % 10}"
}
