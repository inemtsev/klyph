package klyph.topple

import klyph.platform.Color
import klyph.platform.withAlpha
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Every tuning value of the game in one place. Distances are world units, and one world unit is one
 * texel of the pixel art: the camera's [CAMERA_ZOOM] draws it two design units across, which at the
 * window's own size is two by two points. Speeds are units per second,
 * angles are radians, and times are seconds unless they are a [Duration]. y points down, so
 * gravity is positive and a throw upwards has a negative vertical speed.
 */
object Tuning {
    /** The window's size in points, and the design size the screen text is laid out in. */
    const val WINDOW_WIDTH = 1280
    const val WINDOW_HEIGHT = 720

    /** The world is this tall, and a level this wide: two screens. The camera never shows past either. */
    const val WORLD_HEIGHT = 360f
    const val LEVEL_WIDTH = 1280f

    /** The level's solid tiles: the ground, and the castle walls and floors of some levels. */
    const val TILE = 16f
    const val GRID_COLUMNS = 80
    const val GRID_ROWS = 23

    /** The top of the ground, where everything starts standing. */
    const val GROUND_Y = 320f

    // Physics. Gravity is weaker than the engine's default, which suits a world drawn at
    // twice this size: here it makes a throw hang in the air long enough to watch.
    const val GRAVITY = 700f

    /** How fast motion dies away, per second: little, so a throw goes where the dotted arc says. */
    const val DAMPING = 0.05f

    /** How heavy each material is for its area. A thrown stone is far heavier than a block of its size. */
    const val STONE_DENSITY = 0.1f
    const val WOOD_DENSITY = 0.04f
    const val GOBLIN_DENSITY = 0.03f
    const val SHOT_DENSITY = 0.25f

    /**
     * A bolt snaps when it pulls harder than this many times the weight of a long plank. A tower
     * standing still asks almost nothing of its bolts, as its blocks rest on each other; a stone
     * hitting it asks many times this.
     */
    const val BOLT_STRENGTH = 30f

    // The sling.
    const val SLING_X = 104f

    /** Where the stone rests in the sling's pouch, between the tips of its fork. */
    const val POUCH_X = SLING_X
    const val POUCH_Y = 290f

    /** The tips of the fork, which the bands run from. */
    const val FORK_LEFT_X = SLING_X - 10f
    const val FORK_RIGHT_X = SLING_X + 10f
    const val FORK_Y = 287f

    /** A press this close to the pouch takes hold of it. */
    const val GRAB_RADIUS = 36f

    /** The farthest the pouch is pulled back, which throws at [MAX_SPEED]. */
    const val MAX_PULL = 48f

    /** A pull shorter than this share of [MAX_PULL] is let go of without a throw. */
    const val MIN_POWER = 0.15f

    const val MAX_SPEED = 900f

    /** Keys and gamepads: how fast the aim turns and how fast holding the button pulls back. */
    const val AIM_TURN_RATE = 1.2f
    const val PULL_RATE = 0.9f
    const val START_AIM_ANGLE = 0.6f
    const val MIN_AIM_ANGLE = -0.4f
    const val MAX_AIM_ANGLE = 1.45f

    /** The dotted arc: how far ahead it shows, and how many dots. */
    const val ARC_SECONDS = 1f
    const val ARC_DOTS = 20

    // The thrown stone.
    const val SHOT_RADIUS = 5.5f

    /** The stone's [klyph.physics.Material.rollingResistance], so a stone that lands rolls a little way and stops. */
    const val SHOT_ROLLING_RESISTANCE = 0.4f
    const val SHOT_SIZE = 12f

    /** A thrown stone slower than this for [SHOT_STILL_SECONDS] has stopped; after [SHOT_MAX_SECONDS] it is spent anyway. */
    const val SHOT_STILL_SPEED = 15f
    const val SHOT_STILL_SECONDS = 0.5f
    const val SHOT_MAX_SECONDS = 7f

    /** After a throw, how long at most to wait for the towers to come to rest before the next stone. */
    const val SETTLE_MAX_SECONDS = 3f
    const val SETTLE_MIN_SECONDS = 0.6f

    const val STONES_PER_LEVEL = 4

    // Goblins.
    const val GOBLIN_WIDTH = 18f
    const val GOBLIN_HEIGHT = 24f
    const val GOBLIN_BODY_WIDTH = 12f
    const val GOBLIN_BODY_HEIGHT = 22f

    /** A goblin tipped further than this, either way, is down: 70 degrees. */
    const val GOBLIN_TIP_ANGLE = 1.22f

    /** A goblin touching the ground this far below where it stood is down. */
    const val GOBLIN_DROP = 6f

    /** Below this y a body has fallen out of the world. */
    const val FALLEN_Y = 420f

    // Scoring.
    const val GOBLIN_POINTS = 500
    const val STONE_BONUS = 1000

    /** Seconds the level waits once the last goblin is down, or the last stone has settled, before its end screen. */
    const val CLEAR_DELAY_SECONDS = 1.6f
    const val FAIL_DELAY_SECONDS = 1f

    // The camera.
    const val CAMERA_SMOOTHING = 5f

    /** Design units per world unit, so the design size shows the world's whole height. */
    const val CAMERA_ZOOM = WINDOW_HEIGHT / WORLD_HEIGHT

    /** How far above the world the camera may look: more than the tallest window shows. */
    const val SKY_HEADROOM = 10_000f

    /** At the start of a level the camera shows the castle this long, then eases back to the sling. */
    const val INTRO_SECONDS = 1.6f

    /** A hit between two blocks closing this fast, in units per second, shakes the camera and is heard. */
    const val THUD_SPEED = 200f
    const val THUD_GAP_SECONDS = 0.07f
    const val SHAKE_SECONDS = 0.3f
    const val SHAKE = 3f

    // Draw order of world sprites and canvas items, lowest first. The sky is drawn in the
    // background space, which lies under every layer.
    const val LAYER_CLOUDS = -90
    const val LAYER_MOUNTAINS = -80
    const val LAYER_CASTLE = -70
    const val LAYER_TREES = -40
    const val LAYER_WALLS = -20
    const val LAYER_BANNERS = -15
    const val LAYER_GROUND = -10
    const val LAYER_BLOCKS = 0
    const val LAYER_GOBLINS = 5
    const val LAYER_BOLTS = 6
    /** The knight stands behind the sling, so the stone he pulls back is never hidden by him. */
    const val LAYER_KNIGHT = 6
    const val LAYER_SLINGSHOT = 7
    const val LAYER_BACK_BAND = 8
    const val LAYER_SHOT = 9
    const val LAYER_FRONT_BAND = 10
    const val LAYER_ARC = 12
    const val LAYER_EFFECTS = 20

    val BAND_COLOR = Color(0x4A2A14FFu)
    val ARC_COLOR = Color(0xFFFFFFFFu)
    val WALL_TINT = Color(0xB8B4C8FFu)
    val SKY_TOP = Color(0x4C7BD9FFu)
    val SKY_BOTTOM = Color(0xBFE3F7FFu)

    // Effects.
    val POPUP_FADE: Duration = 700.milliseconds
    val POPUP_DELAY: Duration = 300.milliseconds
    const val POPUP_RISE = 30f
    const val POPUP_SCALE = 1f
    val KNOCKED_OUT_HOLD: Duration = 700.milliseconds
    val KNOCKED_OUT_FADE: Duration = 500.milliseconds
    val SPENT_SHOT_FADE: Duration = 400.milliseconds

    // Screen text, in design units from the design rectangle's top-left corner, with the built-in 8x8 font.
    const val TITLE_TEXT_SCALE = 9f
    const val BIG_TEXT_SCALE = 5f
    const val TEXT_SCALE = 3f
    const val SMALL_TEXT_SCALE = 2f
    const val LINE_SPACING = 36f
    const val HUD_MARGIN = 18f
    const val HUD_ICON = 24f

    /**
     * How far from the design rectangle's right edge the score ends while the pause button shows.
     * The button keeps a fixed size in points, so on a small phone, where a design unit is about
     * half a point, it and its touch target reach about this far in.
     */
    const val HUD_PAUSE_BUTTON_MARGIN = 150f
    const val TEXT_SHADOW_OFFSET = 3f
    val TEXT_SHADOW_COLOR = Color(0x1A1430CCu)
    val HINT_COLOR = Color(0xFFF3C0FFu)
    val TITLE_COLOR = Color(0xFFD23AFFu)
    val FAIL_COLOR = Color(0xFF7A5AFFu)
    val DIM_STAR = Color(0x30284080u)
    val PAUSE_SHADE = Color.BLACK.withAlpha(0.45f)
    val END_SHADE = Color(0x10142EA8u)
    val TITLE_SHADE = Color(0x10142E60u)
    val TITLE_BAND = Color(0x10142E90u)

    /** How long the end screens ignore presses, so a button still held does not skip them. */
    val END_INPUT_DELAY: Duration = 900.milliseconds

    val MUSIC_FADE: Duration = 1.seconds
    const val MUSIC_VOLUME = 0.55f
    const val QUIET_MUSIC_VOLUME = 0.2f

    /** Seed of the random source in autopilot mode, so smoke runs repeat. */
    const val AUTOPILOT_SEED = 7

    /** The autopilot waits this long with the stone in the sling, then pulls back for [AUTOPILOT_PULL_SECONDS]. */
    const val AUTOPILOT_WAIT_SECONDS = 0.4f
    const val AUTOPILOT_PULL_SECONDS = 0.6f

    /** How far the autopilot's aim and pull stray from its plan, at most, after its first try at a level. */
    const val AUTOPILOT_ANGLE_JITTER = 0.05f
    const val AUTOPILOT_POWER_JITTER = 0.04f

    /** How long the end screens wait before the autopilot goes on. */
    val AUTOPILOT_END_DELAY: Duration = 1500.milliseconds
}
