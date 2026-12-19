package klyph.app

import klyph.event.Events
import klyph.event.WindowSafeAreaChanged
import klyph.math.Rect
import klyph.platform.Window
import klyph.render.ScreenMapping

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
 * area, so a HUD inside the design rectangle needs nothing from it; the safe area then reaches
 * past the design rectangle wherever the window leaves room, as `Window.visibleArea` does. Each
 * read asks the system for the current area and returns a new [Rect], so read it once per frame,
 * in the system that draws the HUD. [klyph.event.WindowSafeAreaChanged] is
 * published when it changes, for a game that lays out its HUD once per change instead.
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
    get() = Rect(
        x = safeAreaX * screenScaleX + screenOffsetX,
        y = safeAreaY * screenScaleY + screenOffsetY,
        width = safeAreaWidth * screenScaleX,
        height = safeAreaHeight * screenScaleY,
    )

/**
 * The window's safe area as the platform last reported it, in whole points: [left], [top],
 * [width] and [height]. It starts as the area the window had when the loop began, and
 * [changedOrNull] moves it on when a platform event reports another one. It also keeps the
 * rectangle last published in screen units, which [publishedChangeOrNull] moves on.
 */
internal class SafeAreaState(left: Int, top: Int, width: Int, height: Int) {
    // The rectangle last published, in screen units; NaN until the first [publishedChangeOrNull].
    private var publishedX = Float.NaN
    private var publishedY = Float.NaN
    private var publishedWidth = Float.NaN
    private var publishedHeight = Float.NaN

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

    /**
     * Returns the kept area in screen units through [screen] when it differs from the rectangle
     * last published, keeping it as published, or returns `null` when it is the same, so a game
     * hears of every change of the rectangle it reads, a new scale included, and of nothing else.
     * The first call only keeps the rectangle, as the area at startup is not news. Allocates only
     * when the rectangle changed.
     */
    fun publishedChangeOrNull(screen: ScreenMapping): Rect? {
        val x = screen.xOf(left.toFloat())
        val y = screen.yOf(top.toFloat())
        val width = width * screen.scaleX
        val height = height * screen.scaleY
        val isFirst = publishedX.isNaN()
        val isSameCorner = x == publishedX && y == publishedY
        if (isSameCorner && width == publishedWidth && height == publishedHeight) return null
        publishedX = x
        publishedY = y
        publishedWidth = width
        publishedHeight = height
        return if (isFirst) null else Rect(x = x, y = y, width = width, height = height)
    }

    /** Publishes [WindowSafeAreaChanged] into [events] when [publishedChangeOrNull] through [screen] returns a change. */
    fun publishChange(screen: ScreenMapping, events: Events) {
        publishedChangeOrNull(screen)?.let { events.publish(WindowSafeAreaChanged(it)) }
    }

    override fun toString(): String = "SafeAreaState(left=$left, top=$top, width=$width, height=$height)"
}
