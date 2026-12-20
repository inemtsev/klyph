package klyph.app

import klyph.math.Rect
import klyph.render.ScreenMapping

/**
 * The window's safe area as the system reports it now, in whole points from the window's top-left
 * corner. The frame loop reads it from the window; tests give their own.
 */
internal interface SafeAreaSource {
    /** Left edge of the safe area in points. */
    val safeAreaX: Int

    /** Top edge of the safe area in points. */
    val safeAreaY: Int

    /** Width of the safe area in points. */
    val safeAreaWidth: Int

    /** Height of the safe area in points. */
    val safeAreaHeight: Int
}

/**
 * The window's drawable size and density as the window events left them, with [screen] fitted to
 * them and to the safe area that [source] reports, and the safe area last published. [onRefit] runs
 * after every fit, for the frame loop to hand the new mapping to the camera and the window.
 *
 * The frame loop calls [resize], [changeDensity] and [refit] for each window event as it comes, in
 * whatever order the platform sends them, and [safeAreaChangeOrNull] once all of a frame's events
 * are in. So a frame publishes at most one [klyph.event.WindowSafeAreaChanged], with the rectangle
 * `Window.safeArea` returns after the last event, never one mapped through a fit that a later event
 * of the same frame replaces.
 */
internal class WindowState(
    private val screen: ScreenMapping,
    private val source: SafeAreaSource,
    pixelWidth: Int,
    pixelHeight: Int,
    pixelDensity: Float,
    private val onRefit: () -> Unit = {},
) {
    private val published = SafeAreaState()

    /** The window's drawable width in pixels, as the last resize reported it. */
    var pixelWidth: Int = pixelWidth
        private set

    /** The window's drawable height in pixels, as the last resize reported it. */
    var pixelHeight: Int = pixelHeight
        private set

    /** The window's pixel density [screen] was last fitted with. */
    var pixelDensity: Float = pixelDensity
        private set

    init {
        // The area at startup is not news.
        safeAreaChangeOrNull()
    }

    /**
     * Takes the drawable size of [pixelWidth] by [pixelHeight] pixels a resize reported and fits
     * [screen] to it. Returns whether [screen] was fitted again; see [refit].
     */
    fun resize(pixelWidth: Int, pixelHeight: Int): Boolean {
        this.pixelWidth = pixelWidth
        this.pixelHeight = pixelHeight
        return refit()
    }

    /**
     * Takes the pixel density [pixelDensity] and fits [screen] to it, as [refit] does, and returns
     * `true`, or returns `false` and does nothing when it is the density already kept, as the
     * platform also reports content scale changes that leave the density as it was.
     */
    fun changeDensity(pixelDensity: Float): Boolean {
        if (pixelDensity == this.pixelDensity) return false
        this.pixelDensity = pixelDensity
        refit()
        return true
    }

    /**
     * Fits [screen] to the kept size and density and to the safe area [source] reports now, as a
     * safe area change needs, runs [onRefit] and returns `true`; returns `false` and changes
     * nothing while the kept size is not positive, as a minimized window reports.
     */
    fun refit(): Boolean {
        if (pixelWidth <= 0 || pixelHeight <= 0) return false
        val area = Rect(
            x = source.safeAreaX.toFloat(),
            y = source.safeAreaY.toFloat(),
            width = source.safeAreaWidth.toFloat(),
            height = source.safeAreaHeight.toFloat(),
        )
        screen.update(pixelWidth, pixelHeight, pixelDensity, area)
        onRefit()
        return true
    }

    /**
     * Returns the safe area [source] reports now in screen units, as `Window.safeArea` returns it
     * through [screen], when it differs from the one this last returned or kept at the start, or
     * returns `null` when it is the same. Allocates only when it changed.
     */
    fun safeAreaChangeOrNull(): Rect? =
        screen.mapSafeArea(source.safeAreaX, source.safeAreaY, source.safeAreaWidth, source.safeAreaHeight) { x, y, width, height ->
            published.changedOrNull(x, y, width, height)
        }

    override fun toString(): String =
        "WindowState(pixels=${pixelWidth}x$pixelHeight, pixelDensity=$pixelDensity, published=$published)"
}
