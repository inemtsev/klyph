package klyph.flipper

import klyph.platform.Color
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Every tuning value of the game in one place. Distances are world units, which are points when
 * the window is 1280 by 720, speeds are units per second, times are seconds unless they are a
 * [Duration], and angles are radians, positive clockwise on screen because y points down.
 */
object Tuning {
    const val WINDOW_WIDTH = 1280
    const val WINDOW_HEIGHT = 720

    // ---- Physics -----------------------------------------------------------------------------

    /**
     * Pull down the table. A real table leans back about 6.5 degrees, so the ball feels only a
     * ninth of the earth's pull: weaker than the engine's default of 1500, which suits a
     * platformer seen from the side. 900 keeps the ball quick but easy to follow.
     */
    const val GRAVITY = 900f

    /** Substeps a fixed step is cut into; 8 keeps the fast flippers and the hinges stiff. */
    const val SUBSTEPS = 8

    /** A rolling ball loses very little speed on a smooth playfield. */
    const val DAMPING = 0.05f

    // ---- The ball ----------------------------------------------------------------------------

    const val BALL_RADIUS = 9f
    const val BALLS_PER_GAME = 3

    /** Seconds a ball may sit almost still in the open before the machine nudges it free. */
    const val STUCK_SECONDS = 3f
    const val STUCK_SPEED = 12f
    const val NUDGE_SPEED = 420f

    // ---- Flippers ----------------------------------------------------------------------------

    /** The lower flippers, from the pivot's centre to the tip's, and the radius at each end. */
    const val FLIPPER_LENGTH = 54f
    const val FLIPPER_BASE_RADIUS = 9f
    const val FLIPPER_TIP_RADIUS = 3.5f

    /** The upper flipper is shorter. */
    const val UPPER_FLIPPER_LENGTH = 42f
    const val UPPER_FLIPPER_BASE_RADIUS = 8f

    /** How far below level a flipper rests, and how far it swings up from there. */
    const val FLIPPER_REST_ANGLE = 0.52f
    const val FLIPPER_SWING = 1.05f

    /** How fast the motor swings a flipper up and lets it back down, in radians per second. */
    const val FLIPPER_UP_SPEED = 32f
    const val FLIPPER_DOWN_SPEED = 16f

    /** The motor's strength: far more than a ball can resist, so a flipper never stalls. */
    const val FLIPPER_TORQUE = 2e9f

    /** Flippers are heavy next to the ball, so a falling ball barely pushes one down. */
    const val FLIPPER_DENSITY = 0.25f

    // ---- Plunger and gate --------------------------------------------------------------------

    /** How far the plunger pulls back, and how long a full pull takes. */
    const val PLUNGER_TRAVEL = 36f
    const val PLUNGER_PULL_SECONDS = 0.9f

    /** Launch speed at a full pull. About 1100 reaches the top of the table. */
    const val LAUNCH_SPEED = 1900f

    /** Below this share of a full pull, letting go launches nothing. */
    const val MIN_PULL = 0.1f

    /** The automatic launch of a saved or extra ball, as a share of a full pull. */
    const val AUTO_LAUNCH_PULL = 0.78f
    const val AUTO_LAUNCH_DELAY = 0.8f

    // ---- Kickers -----------------------------------------------------------------------------

    /** Speed a pop bumper throws the ball away at. */
    const val BUMPER_KICK = 820f
    const val SLING_KICK = 700f

    /** The saucer: how long it holds the ball, the slowest it lets go of, and the kick out. */
    const val SAUCER_HOLD = 2.5f
    const val SAUCER_CATCH_SPEED = 950f
    const val SAUCER_KICK = 640f

    /**
     * The kick's direction, right and a little down across the table, and how far either way a
     * kick may stray. Aimed at a flipper or a bumper, the ball came straight back into the saucer
     * every time, so the kick goes between them and varies.
     */
    const val SAUCER_KICK_ANGLE = 0.35f
    const val SAUCER_KICK_SPREAD = 0.3f
    const val SAUCER_COOLDOWN = 0.6f

    // ---- Rules -------------------------------------------------------------------------------

    const val BALL_SAVER_SECONDS = 10f

    /** A lap counts when the top orbit sensor follows the bottom one within this time. */
    const val ORBIT_WINDOW = 1.5f

    /** Laps closer together than this build a combo, each worth more. */
    const val ORBIT_COMBO_WINDOW = 8f

    const val TARGET_RESET_DELAY = 1f
    const val LAST_CALLS_FOR_MULTIBALL = 3
    const val MAX_MULTIPLIER = 5

    /** Seconds the skill shot stays lit after a launch. */
    const val SKILL_SHOT_SECONDS = 4f

    // ---- Scores ------------------------------------------------------------------------------

    const val BUMPER_SCORE = 100
    const val SLING_SCORE = 50
    const val LANE_SCORE = 500
    const val LANE_REPEAT_SCORE = 100
    const val LANE_BONUS = 1000
    const val TARGET_SCORE = 250
    const val TARGET_BONUS = 500
    const val BANK_SCORE = 5000
    const val BANK_BONUS = 5000
    const val ORBIT_SCORE = 1000
    const val SKILL_SHOT_SCORE = 5000
    const val LAST_CALL_SCORE = 10000
    const val MULTIBALL_SCORE = 25000

    /** The bonus count adds this share of the total per tick, every [BONUS_TICK] seconds. */
    const val BONUS_TICKS = 20
    const val BONUS_TICK = 0.05f
    const val BONUS_PAUSE = 1.2f

    // ---- Screens and sounds ------------------------------------------------------------------

    /** Seconds an end screen ignores presses, so a held flipper does not skip it. */
    const val END_INPUT_DELAY = 1.2f

    /** Seconds the autopilot waits on the game over screen before playing again. */
    const val AUTOPILOT_RETRY_DELAY = 3f

    const val AUTOPILOT_SEED = 7

    const val MUSIC_VOLUME = 0.45f
    const val PAUSED_MUSIC_VOLUME = 0.15f
    val MUSIC_FADE: Duration = 1500.milliseconds

    // ---- Draw order of world sprites, lowest first -------------------------------------------

    const val LAYER_PLAYFIELD = -100
    const val LAYER_INSERTS = -40
    const val LAYER_WALL_GLOW = -30
    const val LAYER_WALLS = -29
    const val LAYER_SAUCER = -20
    const val LAYER_TARGETS = -15
    const val LAYER_SLINGS = -12
    const val LAYER_PLUNGER = -10
    const val LAYER_FLIPPERS = -5
    const val LAYER_BALL = 0
    const val LAYER_BUMPERS = 2
    const val LAYER_FLASH = 5

    // ---- Colours -----------------------------------------------------------------------------

    val CABINET = Color(0x0B0716FFu)
    val PANEL = Color(0x150D26FFu)
    val CYAN = Color(0x3DF2FFFFu)
    val MAGENTA = Color(0xFF3DD8FFu)
    val AMBER = Color(0xFFB238FFu)
    val DOT_LIT = Color(0xFFA524FFu)
    val DOT_DARK = Color(0x2A1606FFu)
    val LAMP_OFF = Color(0x3A3550FFu)
    val TEXT = Color(0xE6E0FFFFu)
    val HINT = Color(0x9A90C0FFu)
    val SHADE = Color(0x05030C90u)
}
