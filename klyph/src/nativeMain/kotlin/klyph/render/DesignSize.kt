package klyph.render

import klyph.math.Rect

/**
 * The size a game is designed for, [width] by [height] design units, which the engine scales to
 * fit the window's safe area, `Window.safeArea`, as [scaleMode] says. Set it once through `AppConfig.designSize`; it stays the same
 * while the game runs.
 *
 * With a design size, the game draws and reads positions in design units instead of window
 * points: [DrawSpace.SCREEN] and [DrawSpace.BACKGROUND], `Mouse.position`, the finger positions,
 * the mouse and finger events, `Window.visibleArea` and `Window.safeArea` all use them, and
 * `App.camera` at zoom 1 shows the design size, so one world unit is one design unit. Design point
 * (0, 0) is the top-left corner of the design rectangle, which sits in the middle of the safe area,
 * so a HUD placed inside [width] by [height] is on screen, clear of a phone's camera housing and
 * rounded corners, in every window and every mode. `Window.width` and `Window.height` stay in
 * points, and the debug overlay keeps its size in points.
 *
 * The engine draws at the window's full resolution and scales the drawing, so nothing is rendered
 * at the design size: text and sprites stay sharp in a large window. [visibleAreaOf] tells what a
 * window of a given size shows, without opening one.
 *
 * Two design sizes are equal when the width, the height and the scale mode are equal. [toString]
 * prints `DesignSize(width=640, height=360, scaleMode=EXPAND)`. A [width] or [height] that is not
 * positive is refused.
 *
 * @throws IllegalArgumentException if [width] or [height] is not positive.
 *
 * @sample samples.render.DesignSizes.expand
 */
public class DesignSize(
    /** Width of the design rectangle in design units, at least 1. */
    public val width: Int,
    /** Height of the design rectangle in design units, at least 1. */
    public val height: Int,
    /** How the design rectangle is scaled to the window; [ScaleMode.EXPAND] unless the game picks another. */
    public val scaleMode: ScaleMode = ScaleMode.EXPAND,
) {
    init {
        require(width > 0 && height > 0) { "Design size ${width}x$height is not positive." }
    }

    override fun equals(other: Any?): Boolean =
        other is DesignSize && width == other.width && height == other.height && scaleMode == other.scaleMode

    override fun hashCode(): Int = (31 * width + height) * 31 + scaleMode.hashCode()

    override fun toString(): String = "DesignSize(width=$width, height=$height, scaleMode=$scaleMode)"
}

/**
 * Names how a [DesignSize] is scaled to the window.
 *
 * Every mode but [STRETCH] keeps the design units square and puts the design rectangle in the
 * middle of the window's safe area, which is the middle of the window wherever nothing covers it.
 *
 * @sample samples.render.DesignSizes.modes
 */
public enum class ScaleMode {
    /**
     * Scales the design rectangle as large as it fits and, instead of bars, shows more of the world
     * along the axis on which the window is relatively longer than the design size: above and below
     * in a window taller than the design's shape, left and right in a wider one, and also on any
     * side where the window reaches past its safe area. The design size is
     * the least a player sees. The extra strips lie at negative coordinates and past the design size;
     * `Window.visibleArea` gives the whole visible rectangle. The world and [DrawSpace.BACKGROUND] fill the window, so a game
     * draws its backdrop over the visible area, not only the design size. The default, and the mode
     * for phones, whose screens run from 4:3 to 19.5:9.
     */
    EXPAND,

    /**
     * Scales the design rectangle as large as it fits and shows nothing else: black bars fill the
     * rest of the window on two sides, and nothing a game draws reaches them.
     */
    FIT,

    /**
     * Scales the design rectangle as [FIT] does, by the largest whole number of physical pixels
     * per design unit that fits, so pixel art stays crisp, with black bars around it. A window
     * smaller than the design size, which fits no whole number, scales down as [FIT] does.
     */
    INTEGER,

    /**
     * Stretches the design rectangle over the window's safe area, each axis by its own scale, so the
     * picture is distorted when the shapes differ. No bars. Where the safe area is the whole window,
     * as on a desktop, `Window.visibleArea` is the design rectangle itself. Where the safe area
     * leaves an edge of the window out, the world and [DrawSpace.BACKGROUND] still fill it, and the
     * visible area reaches past the design size on that side.
     */
    STRETCH,
}

/**
 * Returns the part of a window of [pixelWidth] by [pixelHeight] physical pixels that a game with
 * this design size sees, in design units, as `Window.visibleArea` gives it when nothing covers the
 * window, so for a whole window with no safe-area insets: the design rectangle in
 * [ScaleMode.FIT], [ScaleMode.INTEGER] and [ScaleMode.STRETCH], and in [ScaleMode.EXPAND] a
 * rectangle that reaches past it on the axis along which the window is relatively longer. Only the
 * pixel size counts, not the pixel density. Use it to test a layout for window shapes without a
 * window; a phone's insets move the design rectangle, which this does not show. A window size that
 * is not positive is refused.
 *
 * @throws IllegalArgumentException if [pixelWidth] or [pixelHeight] is not positive.
 *
 * @sample samples.render.DesignSizes.visibleAreaOf
 */
public fun DesignSize.visibleAreaOf(pixelWidth: Int, pixelHeight: Int): Rect {
    require(pixelWidth > 0 && pixelHeight > 0) { "Window size ${pixelWidth}x$pixelHeight pixels is not positive." }
    val area = Rect(0f, 0f, pixelWidth.toFloat(), pixelHeight.toFloat())
    // The visible area is worked out in pixels alone; the density only turns points into design units.
    return DesignFit(this, pixelWidth, pixelHeight, pixelDensity = 1f, fitArea = area).visibleArea
}
