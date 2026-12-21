package klyph.app

import klyph.math.Rect
import klyph.platform.Window
import klyph.render.DesignSize
import klyph.render.DrawSpace
import klyph.render.ScaleMode
import klyph.render.visibleAreaOf

/**
 * The part of the window a game sees, in the units it draws [DrawSpace.SCREEN] in, for a pause
 * dimmer or art that hugs the edge of the screen. A HUD belongs inside the design rectangle
 * instead: the visible area reaches the window's edges, where a phone's notch or rounded corners
 * may hide what is drawn.
 *
 * Without a design size it is the whole window in points, from (0, 0) to its size in points.
 * With `AppConfig.designSize` it is in design units. In [ScaleMode.EXPAND] it reaches past the
 * design rectangle along the axis on which the window is relatively longer than the design size,
 * at negative coordinates on one side, and on any side where the window reaches past its safe
 * area. In [ScaleMode.FIT] and [ScaleMode.INTEGER] it is the design rectangle itself, from (0, 0)
 * to the design size, the bars lying outside it. In
 * [ScaleMode.STRETCH] it is the design rectangle where the safe area is the whole window, and
 * reaches past it on a side the safe area leaves out. The engine updates it whenever the window's
 * size or safe area changes; each read returns a new [Rect].
 *
 * Has no sample that runs, because it needs a window. The sample is the guide's snippet from
 * "Placing a HUD", which is compiled but not run; [DesignSize.visibleAreaOf] computes the same
 * for a window size without one.
 *
 * @sample samples.guide.TextCanvasAndOverlay.hudAndDimmer
 */
public val Window.visibleArea: Rect
    get() = Rect(visibleX, visibleY, visibleWidth, visibleHeight)
