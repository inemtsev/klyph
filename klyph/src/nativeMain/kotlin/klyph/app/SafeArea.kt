package klyph.app

import klyph.math.Rect
import klyph.platform.Window
import klyph.render.ScreenMapping
import kotlin.math.max
import kotlin.math.min

/**
 * The part of the window that nothing covers, in the coordinates of `DrawSpace.SCREEN` and of the
 * mouse and fingers: points from the window's top-left corner, or design units from the design
 * rectangle's corner when the game sets `AppConfig.designSize`.
 *
 * On an iPhone or iPad it leaves out the camera housing, the rounded corners and the home
 * indicator, so it is smaller than the window and changes between portrait and landscape: in
 * landscape it loses a strip at the camera's side, and on most phones one at the other side too,
 * plus one at the bottom. On a desktop it is the whole window, `Rect(0, 0, width, height)`, except where the
 * system reports a covered strip, such as the one beside the camera of a Mac with a notch while
 * the window is in fullscreen.
 *
 * Draw the world and the background across the whole window, and keep what the player must read
 * or touch, such as the score and on-screen buttons, inside this rectangle. Without a design size
 * `DrawSpace.SCREEN` still starts at the window's corner, so a HUD adds [Rect.x] and [Rect.y] to
 * its positions itself. With a design size the engine fits the design rectangle inside the safe
 * area, so a HUD inside the design rectangle needs nothing from it, and this rectangle is the safe
 * area cut to `Window.visibleArea`, so it is always a place the game can draw. In
 * `ScaleMode.EXPAND` it reaches past the design rectangle wherever the window leaves room. In
 * `ScaleMode.FIT` and `ScaleMode.INTEGER`, whose bars show nothing, and in `ScaleMode.STRETCH`,
 * which stretches the design rectangle over the safe area exactly, it is the design rectangle;
 * only `Window.visibleArea` reaches past it in `STRETCH`, under the strips a phone covers. Each
 * read asks the system for the current area and returns a new [Rect], so read it once per frame,
 * in the system that draws the HUD.
 * [klyph.event.WindowSafeAreaChanged] is published when it changes, for a game that lays out its
 * HUD once per change instead.
 *
 * Reading it throws after the window has closed, and when the platform cannot report the area,
 * which does not happen for an open window.
 *
 * Has no sample that runs, because it needs a window. The sample is the guide's snippet from
 * "Placing a HUD", which is compiled but not run.
 *
 * @throws IllegalStateException if the window is closed.
 * @throws klyph.platform.SdlException if the platform cannot report the area.
 *
 * @sample samples.guide.TextCanvasAndOverlay.safeAreaHud
 */
public val Window.safeArea: Rect
    get() = mapSafeArea(
        left = safeAreaX, top = safeAreaY, width = safeAreaWidth, height = safeAreaHeight,
        scaleX = screenScaleX, scaleY = screenScaleY, offsetX = screenOffsetX, offsetY = screenOffsetY,
        isClipped = isSafeAreaClipped,
        clipX = visibleX, clipY = visibleY, clipWidth = visibleWidth, clipHeight = visibleHeight,
    ) { x, y, width, height -> Rect(x = x, y = y, width = width, height = height) }

/**
 * Calls [block] with the safe area of [left], [top], [width] by [height] window points in screen
 * units through this mapping, as `Window.safeArea` returns it once the engine has given the window
 * this mapping, and returns its result. Allocates nothing itself.
 */
internal inline fun <R> ScreenMapping.mapSafeArea(
    left: Int,
    top: Int,
    width: Int,
    height: Int,
    block: (x: Float, y: Float, width: Float, height: Float) -> R,
): R {
    val visible = visibleArea
    return mapSafeArea(
        left = left, top = top, width = width, height = height,
        scaleX = scaleX, scaleY = scaleY, offsetX = offsetX, offsetY = offsetY,
        isClipped = designSize != null,
        clipX = visible.x, clipY = visible.y, clipWidth = visible.width, clipHeight = visible.height,
        block = block,
    )
}

/**
 * Calls [block] with the safe area of [left], [top], [width] by [height] window points mapped into
 * screen units, a screen x being `pointX * scaleX + offsetX`, and, when [isClipped], cut to the
 * rectangle at ([clipX], [clipY]) of [clipWidth] by [clipHeight], and returns its result. A cut
 * that leaves nothing gives a rectangle of no width or height at the clip's nearest edge. The one
 * computation behind `Window.safeArea` and the published [klyph.event.WindowSafeAreaChanged], so
 * the two always agree.
 */
@Suppress("LongParameterList")
internal inline fun <R> mapSafeArea(
    left: Int,
    top: Int,
    width: Int,
    height: Int,
    scaleX: Float,
    scaleY: Float,
    offsetX: Float,
    offsetY: Float,
    isClipped: Boolean,
    clipX: Float,
    clipY: Float,
    clipWidth: Float,
    clipHeight: Float,
    block: (x: Float, y: Float, width: Float, height: Float) -> R,
): R {
    val x = left * scaleX + offsetX
    val y = top * scaleY + offsetY
    val mappedWidth = width * scaleX
    val mappedHeight = height * scaleY
    if (!isClipped) return block(x, y, mappedWidth, mappedHeight)
    val clipRight = clipX + clipWidth
    val clipBottom = clipY + clipHeight
    val cutLeft = min(max(x, clipX), clipRight)
    val cutTop = min(max(y, clipY), clipBottom)
    val cutRight = min(max(x + mappedWidth, cutLeft), clipRight)
    val cutBottom = min(max(y + mappedHeight, cutTop), clipBottom)
    return block(cutLeft, cutTop, cutRight - cutLeft, cutBottom - cutTop)
}

/**
 * The safe area last published, in screen units, so the engine publishes
 * [klyph.event.WindowSafeAreaChanged] only when the rectangle a game reads moved. Nothing is kept
 * before the first [changedOrNull].
 */
internal class SafeAreaState {
    // The rectangle last kept; NaN until the first [changedOrNull].
    private var keptX = Float.NaN
    private var keptY = Float.NaN
    private var keptWidth = Float.NaN
    private var keptHeight = Float.NaN

    /**
     * Keeps the rectangle at ([x], [y]), [width] by [height] screen units and returns it as a
     * [Rect] when it differs from the one kept, or returns `null` when it is the same. The first
     * call only keeps the rectangle, as the area at startup is not news. Allocates only when the
     * rectangle changed.
     */
    fun changedOrNull(x: Float, y: Float, width: Float, height: Float): Rect? {
        val isFirst = keptX.isNaN()
        val isSameCorner = x == keptX && y == keptY
        if (isSameCorner && width == keptWidth && height == keptHeight) return null
        keptX = x
        keptY = y
        keptWidth = width
        keptHeight = height
        return if (isFirst) null else Rect(x = x, y = y, width = width, height = height)
    }

    override fun toString(): String = "SafeAreaState(x=$keptX, y=$keptY, width=$keptWidth, height=$keptHeight)"
}
