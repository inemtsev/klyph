package klyph.app

import klyph.math.Rect
import klyph.platform.Window

/**
 * The part of the window that nothing covers, in points from the window's top-left corner, the
 * coordinates of `DrawSpace.SCREEN` and of the mouse and fingers.
 *
 * On an iPhone or iPad it leaves out the camera housing, the rounded corners and the home
 * indicator, so it is smaller than the window and changes between portrait and landscape: in
 * landscape it loses a strip at the camera's side, and on most phones one at the other side too,
 * plus one at the bottom. On a desktop it is the whole window, `Rect(0, 0, width, height)`, except where the
 * system reports a covered strip, such as the one beside the camera of a Mac with a notch while
 * the window is in fullscreen.
 *
 * Draw the world and the background across the whole window, and keep what the player must read
 * or touch, such as the score and on-screen buttons, inside this rectangle. `DrawSpace.SCREEN`
 * still starts at the window's corner, so a HUD adds [Rect.x] and [Rect.y] to its positions
 * itself. Each read asks the system for the current area and returns a new [Rect], so read it
 * once per frame, in the system that draws the HUD. [klyph.event.WindowSafeAreaChanged] is
 * published when it changes, for a game that lays out its HUD once per change instead.
 *
 * Reading it throws after the window has closed, and when the platform cannot report the area,
 * which does not happen for an open window.
 *
 * Has no sample that runs, because it needs a window. The sample is the guide's snippet from
 * "Keeping the HUD inside the safe area", which is compiled but not run.
 *
 * @throws IllegalStateException if the window is closed.
 * @throws klyph.platform.SdlException if the platform cannot report the area.
 *
 * @sample samples.guide.TextCanvasAndOverlay.safeAreaHud
 */
public val Window.safeArea: Rect
    get() = Rect(
        x = safeAreaX.toFloat(),
        y = safeAreaY.toFloat(),
        width = safeAreaWidth.toFloat(),
        height = safeAreaHeight.toFloat(),
    )

/**
 * The window's safe area as the engine last published it, in whole points: [left], [top],
 * [width] and [height]. It starts as the area the window had when the loop began, and
 * [changedOrNull] moves it on when a platform event reports another one.
 */
internal class SafeAreaState(left: Int, top: Int, width: Int, height: Int) {
    var left: Int = left
        private set
    var top: Int = top
        private set
    var width: Int = width
        private set
    var height: Int = height
        private set

    /**
     * Keeps the area at ([x], [y]), [width] by [height] points and returns it as a [Rect], or
     * returns `null` when it equals the area already kept, so a report that changes nothing
     * publishes nothing.
     */
    fun changedOrNull(x: Int, y: Int, width: Int, height: Int): Rect? {
        val same = x == left && y == top
        if (same && width == this.width && height == this.height) return null
        left = x
        top = y
        this.width = width
        this.height = height
        return Rect(x = x.toFloat(), y = y.toFloat(), width = width.toFloat(), height = height.toFloat())
    }

    override fun toString(): String = "SafeAreaState(left=$left, top=$top, width=$width, height=$height)"
}
