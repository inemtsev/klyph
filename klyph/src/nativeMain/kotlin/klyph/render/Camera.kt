package klyph.render

import klyph.math.Rect
import klyph.math.Vec2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.time.Duration
import kotlin.time.DurationUnit

/**
 * A 2D view onto the world, centered on ([x], [y]) in world units.
 *
 * At [zoom] 1 one world unit is one screen unit on every display; at zoom 2 world units appear
 * twice as large. Screen coordinates are the units of `DrawSpace.SCREEN` and `Mouse.position`,
 * +y pointing down, the same orientation the world uses. Without a design size they are window
 * points with the origin at the top-left corner of the window. With `AppConfig.designSize` they are
 * design units with the origin at the corner of the design rectangle, and the camera's center
 * appears at the center of that rectangle, so at zoom 1 the camera shows the design size and, in
 * [ScaleMode.EXPAND], the extra strips around it. The renderer turns screen units into pixels, so a
 * game never multiplies by the pixel density.
 *
 * [rotation] is in radians, measured the same way as [klyph.entity.Transform.rotation]: a
 * positive rotation turns the camera clockwise, because y points down. The camera turns like an
 * entity with that rotation, so the world turns the opposite way, counter-clockwise, on screen,
 * and a sprite whose rotation equals the camera's appears upright. With a rotation of a quarter
 * turn, a point to the right of the camera in the world appears above the viewport center.
 *
 * [viewportWidth] and [viewportHeight] are the size of the drawing area in screen units. The
 * engine sets them from the window whenever it changes size; pass them to the constructor only for
 * a camera the engine does not drive. Without a design size the viewport is the window, and the
 * camera's center appears at its middle. With one the viewport is `Window.visibleArea`, and the
 * camera's center appears at the design rectangle's center, which is not the viewport's middle when
 * the visible area reaches further on one side than on the other. [visibleWidth], [visibleHeight],
 * [clampToBounds] and the renderer's culling all use the view as it really lies around the center.
 *
 * [bounds] keeps the view inside a rectangle of the world, such as a level's edges; see
 * [clampToBounds].
 *
 * [offsetX] and [offsetY] shift the view without moving the camera, such as one frame of a screen
 * shake: the view is centered on ([x] + [offsetX], [y] + [offsetY]). They are added after [follow]
 * and the clamp to [bounds], so the view can show past the bounds by the offset.
 *
 * [toString] prints the position, zoom, rotation, viewport and bounds, for example
 * `Camera(x=0.0, y=0.0, zoom=1.0, rotation=0.0, viewport=800.0x600.0, bounds=null)`, with
 * `, offsetX=6.0, offsetY=-4.0` before the closing parenthesis while either offset is not 0.
 *
 * @throws IllegalArgumentException if [zoom] is not a positive finite number, or if
 * [viewportWidth] or [viewportHeight] is not a positive finite number.
 *
 * @sample samples.render.Cameras.worldToScreen
 */
public class Camera(
    /** Horizontal world position of the viewport center. */
    public var x: Float = 0f,
    /** Vertical world position of the viewport center. */
    public var y: Float = 0f,
    zoom: Float = 1f,
    /**
     * Rotation of the camera in radians, as in [klyph.entity.Transform.rotation]: positive turns
     * the camera clockwise, because y points down, so the world turns counter-clockwise on screen.
     */
    public var rotation: Float = 0f,
    viewportWidth: Float = 1f,
    viewportHeight: Float = 1f,
) {
    /**
     * Scale from world units to screen units: at 1 one world unit is one point, or one design unit
     * with a design size, and at 2 world units appear twice as large.
     *
     * @throws IllegalArgumentException if set to a value that is not a positive finite number.
     */
    public var zoom: Float = zoom
        set(value) {
            requireZoom(value)
            field = value
        }

    /** Width of the viewport in screen units. Set by the engine from the window. */
    public var viewportWidth: Float = viewportWidth
        internal set(value) {
            requireViewport(value, "width")
            field = value
        }

    /** Height of the viewport in screen units. Set by the engine from the window. */
    public var viewportHeight: Float = viewportHeight
        internal set(value) {
            requireViewport(value, "height")
            field = value
        }

    /**
     * The world rectangle the view must stay inside, or `null`, the default, for no limit.
     *
     * [clampToBounds] moves the camera so that the visible area, [visibleWidth] by
     * [visibleHeight] around ([x], [y]), lies inside it, and centers the camera on the rectangle
     * along an axis where the view is larger than the rectangle. [lookAt] and [follow] clamp right
     * away, and the engine clamps `App.camera` once more just before it draws each frame, so
     * writing [x], [y] or [zoom] directly is cheap and still never shows outside the bounds.
     * Rotation is ignored: a rotated view is clamped as if it were upright.
     */
    public var bounds: Rect? = null

    /**
     * Horizontal shift of the view in world units, 0 by default. The view is centered on
     * ([x] + [offsetX], [y] + [offsetY]), and [worldToScreen], [screenToWorld] and the renderer
     * all use that point. The shift sits on top of the camera's position, never in it: [lookAt],
     * [follow] and [clampToBounds] read and write [x] and [y] alone, and nothing clamps the offset
     * to [bounds], so the view can show past the bounds by the offset. It is measured along the
     * world's axes whatever the [rotation].
     *
     * Both offsets keep their value until the game changes them or a scene transition applies: at
     * the end of a frame that pushes, pops or replaces a scene, the engine sets the offsets of
     * `App.camera` to 0 before the scene's `onEnter` action runs, so a scene pushed over a shaking
     * one, or uncovered by a pop, is drawn centered. To shake the view, set [offsetX] and [offsetY]
     * to a new small value every frame while the shake lasts, and back to 0 when it ends. [follow]
     * keeps easing toward its target meanwhile, and nothing has to be taken out of [x] and [y]
     * first. Any system may set the offset, because the engine reads it when it draws the frame.
     * `Mouse.worldPosition`, computed at INPUT through [screenToWorld], includes the offset too, so
     * during a shake the cursor points at the world point it is really over, which moves with the
     * view.
     *
     * @sample samples.render.Cameras.offset
     */
    public var offsetX: Float = 0f

    /** Vertical shift of the view in world units, 0 by default; see [offsetX]. */
    public var offsetY: Float = 0f

    /**
     * The screen x of the viewport's left edge: 0 without a design size, and where the visible area
     * begins, often left of the design rectangle, with one. Set by the engine with the viewport.
     */
    internal var viewportX: Float = 0f

    /** The screen y of the viewport's top edge, as [viewportX] is its left edge. */
    internal var viewportY: Float = 0f

    /**
     * How far right of the viewport's middle, in screen units, the camera's center appears: 0
     * without a design size, and with one the design rectangle's center less the middle of an
     * uneven visible area. Set by the engine with the viewport.
     */
    internal var centerShiftX: Float = 0f

    /** How far below the viewport's middle the camera's center appears, as [centerShiftX] is across. */
    internal var centerShiftY: Float = 0f

    init {
        requireZoom(zoom)
        requireViewport(viewportWidth, "width")
        requireViewport(viewportHeight, "height")
    }

    override fun toString(): String {
        val state = "Camera(x=$x, y=$y, zoom=$zoom, rotation=$rotation, viewport=${viewportWidth}x$viewportHeight, bounds=$bounds"
        return if (offsetX == 0f && offsetY == 0f) "$state)" else "$state, offsetX=$offsetX, offsetY=$offsetY)"
    }
}

private fun requireZoom(zoom: Float) {
    require(zoom > 0f && zoom.isFinite()) { "Camera zoom $zoom is not a positive finite number." }
}

private fun requireViewport(size: Float, axis: String) {
    require(size > 0f && size.isFinite()) { "Viewport $axis $size is not a positive finite number." }
}

/** The screen x at which the camera's center, ([Camera.x] + [Camera.offsetX], ...), appears. */
internal val Camera.screenCenterX: Float
    get() = viewportX + viewportWidth * 0.5f + centerShiftX

/** The screen y at which the camera's center appears. */
internal val Camera.screenCenterY: Float
    get() = viewportY + viewportHeight * 0.5f + centerShiftY

/**
 * The world x at the middle of the viewport, offsets included, around which the view reaches
 * [visibleWidth] / 2 on either side: the camera's center when the view is even around it, as it
 * is without a design size. Allocates nothing.
 */
internal val Camera.viewCenterX: Float
    get() {
        if (centerShiftX == 0f && centerShiftY == 0f) return x + offsetX
        val vx = -centerShiftX / zoom
        val vy = -centerShiftY / zoom
        return x + offsetX + cos(rotation) * vx - sin(rotation) * vy
    }

/** The world y at the middle of the viewport, offsets included, as [viewCenterX] is across. */
internal val Camera.viewCenterY: Float
    get() {
        if (centerShiftX == 0f && centerShiftY == 0f) return y + offsetY
        val vx = -centerShiftX / zoom
        val vy = -centerShiftY / zoom
        return y + offsetY + sin(rotation) * vx + cos(rotation) * vy
    }

/**
 * Returns the screen position, in the units of `DrawSpace.SCREEN` with +y down, at which the
 * [world] point appears through this camera, its [Camera.offsetX] and [Camera.offsetY] included.
 *
 * [screenToWorld] is the inverse.
 *
 * @sample samples.render.Cameras.worldToScreen
 */
public fun Camera.worldToScreen(world: Vec2): Vec2 {
    val c = cos(rotation)
    val s = sin(rotation)
    val dx = world.x - (x + offsetX)
    val dy = world.y - (y + offsetY)
    return Vec2(
        screenCenterX + zoom * (c * dx + s * dy),
        screenCenterY + zoom * (c * dy - s * dx),
    )
}

/**
 * Returns the world point that appears at the [screen] position, in the units of
 * `DrawSpace.SCREEN` with +y down, through this camera, its [Camera.offsetX] and [Camera.offsetY]
 * included.
 *
 * [worldToScreen] is the inverse.
 *
 * @sample samples.render.Cameras.worldToScreen
 */
public fun Camera.screenToWorld(screen: Vec2): Vec2 {
    val c = cos(rotation)
    val s = sin(rotation)
    val vx = (screen.x - screenCenterX) / zoom
    val vy = (screen.y - screenCenterY) / zoom
    return Vec2(x + offsetX + c * vx - s * vy, y + offsetY + s * vx + c * vy)
}

/**
 * Moves the camera so that the world point ([x], [y]) is at the center of the viewport, or as
 * close to it as [Camera.bounds] allows.
 *
 * Zoom and rotation are unchanged.
 *
 * @sample samples.render.Cameras.lookAt
 */
public fun Camera.lookAt(x: Float, y: Float) {
    this.x = x
    this.y = y
    clampToBounds()
}

/**
 * Moves the camera part of the way toward the world point ([x], [y]), so that called every frame
 * it eases after a moving target: the further away the target, the faster the camera moves.
 *
 * Over [delta] the camera covers `1 - exp(-smoothing * delta)` of the distance left, where
 * [smoothing] is a rate per second, at least 0. The result depends only on the time that passed,
 * not on the frame rate: at a smoothing of 5 the camera covers about 99% of a still target's
 * distance within a second, at 0 it stays put, and at [Float.POSITIVE_INFINITY] it jumps there as
 * [lookAt] does. The camera then clamps to [Camera.bounds]. Pass `App.time.delta` as [delta] from
 * a `LATE_UPDATE` system, after the target has moved. Pass [smoothing] and [delta] by name; ([x],
 * [y]) may go by position, as in `follow(ship.x, ship.y, smoothing = 5f, delta = app.time.delta)`.
 *
 * The camera follows the point it is given, not an entity. An `Interpolated` entity is drawn
 * between its last two fixed steps rather than at its `Transform`, so follow its
 * [klyph.entity.drawnPositionOf], the place its picture is at, or it judders against the scenery on
 * a display faster than the fixed rate. [Camera.offsetX] and [Camera.offsetY] play no part in the
 * move.
 *
 * @throws IllegalArgumentException if [smoothing] is negative or `NaN`, or [delta] is negative.
 *
 * @sample samples.render.Cameras.follow
 */
public fun Camera.follow(x: Float, y: Float, smoothing: Float, delta: Duration) {
    require(smoothing >= 0f) { "Smoothing $smoothing is not a rate of at least zero." }
    require(!delta.isNegative()) { "Delta $delta is negative." }
    val seconds = delta.toDouble(DurationUnit.SECONDS).toFloat()
    // An infinite rate over no time is a jump: the target is reached as soon as any time is asked for.
    val amount = if (smoothing == Float.POSITIVE_INFINITY) 1f else 1f - exp(-smoothing * seconds)
    this.x += (x - this.x) * amount
    this.y += (y - this.y) * amount
    clampToBounds()
}

/**
 * Moves the camera part of the way toward [target] as [follow] with two coordinates does. Pass
 * [smoothing] and [delta] by name.
 *
 * @throws IllegalArgumentException if [smoothing] is negative or `NaN`, or [delta] is negative.
 *
 * @sample samples.render.Cameras.follow
 */
public fun Camera.follow(target: Vec2, smoothing: Float, delta: Duration) {
    follow(target.x, target.y, smoothing, delta)
}

/**
 * Moves the camera the least distance that puts its visible area inside [Camera.bounds], and does
 * nothing while the bounds are `null`.
 *
 * Along each axis where the visible area, [visibleWidth] or [visibleHeight], is wider than the
 * bounds, the view is centered on the bounds instead, so it shows the whole of them with the same
 * margin on both sides. With a design size whose visible area reaches further on one side of the
 * camera's center than on the other, the clamp uses each side's own reach, so the view can reach
 * every edge of the bounds. Rotation is ignored. [lookAt] and [follow] call it, and so does
 * the engine before it draws each frame; call it after writing [Camera.x], [Camera.y] or
 * [Camera.zoom] directly to read the clamped position in the same frame.
 *
 * @sample samples.render.Cameras.bounds
 */
public fun Camera.clampToBounds() {
    val bounds = bounds ?: return
    val halfWidth = visibleWidth * 0.5f
    val halfHeight = visibleHeight * 0.5f
    val shiftX = centerShiftX / zoom
    val shiftY = centerShiftY / zoom
    x = clampAxis(x, halfWidth + shiftX, halfWidth - shiftX, bounds.x, bounds.width)
    y = clampAxis(y, halfHeight + shiftY, halfHeight - shiftY, bounds.y, bounds.height)
}

/**
 * Returns [position] moved so that the view, reaching [before] below it and [after] above it, lies
 * within [size] from [start], or so that the view's middle is the range's middle when the view is
 * wider.
 */
private fun clampAxis(position: Float, before: Float, after: Float, start: Float, size: Float): Float {
    if (before + after >= size) return start + size * 0.5f + (before - after) * 0.5f
    return position.coerceIn(start + before, start + size - after)
}

/**
 * Width of the visible world area in world units: [Camera.viewportWidth] divided by
 * [Camera.zoom].
 *
 * Rotation is ignored, so for a rotated camera this is the width of the view along the camera's
 * own axes, not of the world-aligned box around it.
 *
 * @sample samples.render.Cameras.visibleWidth
 */
public val Camera.visibleWidth: Float
    get() = viewportWidth / zoom

/**
 * Height of the visible world area in world units: [Camera.viewportHeight] divided by
 * [Camera.zoom].
 *
 * Rotation is ignored, so for a rotated camera this is the height of the view along the camera's
 * own axes, not of the world-aligned box around it.
 *
 * @sample samples.render.Cameras.visibleWidth
 */
public val Camera.visibleHeight: Float
    get() = viewportHeight / zoom

/**
 * Writes the camera's view-projection matrix into the first 16 elements of [destination],
 * column-major, mapping world positions to clip space.
 *
 * The matrix translates by the negated position plus offset, rotates by the negated rotation,
 * scales by the zoom and then applies the orthographic projection of the viewport in points,
 * centered with +y down, so it agrees with [worldToScreen]. It is the projection without a design
 * size; with one, `DesignFit.writeWorldProjection` composes the view with the design mapping.
 * Clip space has no unit, so the pixel density cancels: the render pass's viewport covers the target in pixels and the same matrix
 * fills it on every display. Allocates nothing.
 */
internal fun Camera.writeProjection(destination: FloatArray) {
    require(destination.size >= 16) { "Projection destination size ${destination.size} is less than 16." }
    val c = cos(rotation)
    val s = sin(rotation)
    val a = 2f * zoom / viewportWidth
    val b = 2f * zoom / viewportHeight
    val centerX = x + offsetX
    val centerY = y + offsetY
    // clipX = a * (c * dx + s * dy), clipY = -b * (c * dy - s * dx), with d = world - center.
    destination.fill(0f, 0, 16)
    destination[0] = a * c
    destination[1] = b * s
    destination[4] = a * s
    destination[5] = -b * c
    destination[10] = 1f
    destination[12] = -a * (c * centerX + s * centerY)
    destination[13] = -b * (s * centerX - c * centerY)
    destination[15] = 1f
}
