package klyph.flipper

import klyph.math.Vec2
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Where everything on the table is, in world units. The window is 1280 by 720 world units: the
 * table stands in the middle from x 455 to 820, its plunger lane on the right edge, with the
 * score display on the left and the cantina on the right.
 *
 * Numbers to keep in mind: the ball is 18 units across, the lane for the plunger is 27 wide, and
 * the left and right halves of the lower table mirror each other about [CENTER_X].
 */
object Playfield {
    /** Inner faces of the outer walls, and the bottom edge. */
    const val LEFT = 455f
    const val RIGHT = 820f
    const val BOTTOM = 720f

    /** The rounded top: a half circle over the full width. */
    const val ARC_CENTER_X = (LEFT + RIGHT) / 2f
    const val ARC_CENTER_Y = 200f
    const val ARC_RADIUS = (RIGHT - LEFT) / 2f
    const val ARC_SEGMENTS = 32

    /** The wall between the playfield and the plunger lane: its centre line and its top. */
    const val LANE_WALL_X = 790f
    const val LANE_WALL_TOP = 225f
    const val LANE_WALL_THICKNESS = 6f

    /** The playfield proper runs from [LEFT] to the lane wall's left face. */
    const val PLAYFIELD_RIGHT = LANE_WALL_X - LANE_WALL_THICKNESS / 2f
    const val CENTER_X = (LEFT + PLAYFIELD_RIGHT) / 2f

    /** The middle of the plunger lane, between the lane wall's right face and [RIGHT]. */
    const val PLUNGER_X = (LANE_WALL_X + LANE_WALL_THICKNESS / 2f + RIGHT) / 2f
    const val PLUNGER_REST_Y = 672f
    const val PLUNGER_WIDTH = 22f
    const val PLUNGER_HEIGHT = 10f

    /** Where a served ball appears: just over the plunger. */
    const val SERVE_Y = PLUNGER_REST_Y - PLUNGER_HEIGHT / 2f - Tuning.BALL_RADIUS - 1f

    /**
     * The one-way gate at the top of the plunger lane: a flap hinged at its right end that a ball
     * coming up pushes open and a ball coming down rolls off.
     */
    const val GATE_HINGE_X = RIGHT - 1f
    const val GATE_HINGE_Y = 212f
    const val GATE_LENGTH = 27f
    const val GATE_REST_ANGLE = -0.26f
    /** How far the gate opens: nearly upright against the outer wall, out of the launched ball's way. */
    const val GATE_OPEN = 1.75f

    /** The lower flippers' pivots. */
    const val LEFT_FLIPPER_X = 560f
    const val FLIPPER_Y = 628f
    val RIGHT_FLIPPER_X = mirror(LEFT_FLIPPER_X)

    /** The upper flipper on the right, aimed across the table at the saucer. */
    const val UPPER_FLIPPER_X = 772f
    const val UPPER_FLIPPER_Y = 418f

    /**
     * The left slingshot: a right triangle with its vertical edge against the left wall and its
     * long edge, the rubber that kicks, facing up and right. The right one mirrors it.
     */
    const val SLING_TOP_Y = 450f
    const val SLING_BOTTOM_Y = 580f
    const val SLING_INNER_X = 458f
    const val SLING_OUTER_X = 530f

    /** The pop bumpers' centres and radius. */
    val BUMPERS = listOf(Vec2(590f, 200f), Vec2(665f, 195f), Vec2(628f, 262f))
    const val BUMPER_RADIUS = 17f

    /** The top rollover lanes: the posts between them, and the sensors in them. */
    val LANE_POSTS = listOf(567f, 612f, 657f, 702f)
    const val LANE_POST_TOP = 92f
    const val LANE_POST_BOTTOM = 120f
    const val LANE_SENSOR_Y = 108f
    const val LANE_LAMP_Y = 140f

    /** The drop target bank on the right: four targets in a column, facing left. */
    const val TARGET_X = 781f
    val TARGET_YS = listOf(266f, 288f, 310f, 332f)
    const val TARGET_WIDTH = 8f
    const val TARGET_HEIGHT = 18f

    /** The left orbit: a lane between the left wall and an inner wall, with a sensor at each end. */
    const val ORBIT_WALL_X = 490f
    const val ORBIT_WALL_TOP = 238f
    const val ORBIT_WALL_BOTTOM = 410f
    const val ORBIT_X = (LEFT + ORBIT_WALL_X - 3f) / 2f
    const val ORBIT_ENTRY_Y = 392f
    const val ORBIT_TOP_Y = 252f

    /** The Last Call saucer. */
    const val SAUCER_X = 522f
    const val SAUCER_Y = 330f
    const val SAUCER_RADIUS = 8f

    /** The drain: a sensor across the bottom, under the flippers. */
    const val DRAIN_Y = 704f

    /** Returns [x] mirrored about the middle of the playfield, from a left-side part to its right twin. */
    fun mirror(x: Float): Float = 2f * CENTER_X - x

    /** Returns the x of the point at [angle] on the top arc's inner face, 0 being straight right. */
    fun arcX(angle: Float, radius: Float = ARC_RADIUS): Float = ARC_CENTER_X + radius * cos(angle)

    /** Returns the y of the point at [angle] on the top arc's inner face; y grows down, so the top is at 3/2 pi. */
    fun arcY(angle: Float, radius: Float = ARC_RADIUS): Float = ARC_CENTER_Y + radius * sin(angle)

    /** The angle where the arc starts on the left, going over the top to the right at [ARC_END]. */
    val ARC_START = PI.toFloat()
    val ARC_END = 2f * PI.toFloat()
}
