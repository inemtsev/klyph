package klyph.topple

import klyph.app.App
import klyph.app.Assets
import klyph.audio.MusicTrack
import klyph.audio.Sound
import klyph.entity.Entity
import klyph.platform.SamplerAddress
import klyph.platform.SamplerFilter
import klyph.render.TextureRegion
import klyph.render.asRegion
import kotlin.random.Random

// What the game keeps: the art and sounds, loaded once; the Game, which lasts the whole process;
// and the Round, the state of one try at one level.

/** The pictures the game draws, loaded or painted once at startup. */
class Art(
    val knight: TextureRegion,
    val knightCheering: TextureRegion,
    val slingshot: TextureRegion,
    val shot: TextureRegion,
    val goblin: TextureRegion,
    val goblinKnockedOut: TextureRegion,
    private val stoneBlock: TextureRegion,
    private val stoneSlab: TextureRegion,
    private val longPlank: TextureRegion,
    private val shortPlank: TextureRegion,
    val bolt: TextureRegion,
    val star: TextureRegion,
    val mountains: TextureRegion,
    val castle: TextureRegion,
    val clouds: List<TextureRegion>,
    val bush: TextureRegion,
    val tree: TextureRegion,
    val banner: TextureRegion,
    /** The stone block again, on a texture of its own that repeats, for the castle's walls and floors. */
    val wallTile: TextureRegion,
    val groundTile: TextureRegion,
    val sky: TextureRegion,
    val whitePixel: TextureRegion,
    val spark: TextureRegion,
) {
    /** Returns the picture of a piece of [kind], drawn flat at its own size. */
    fun pieceOf(kind: PieceKind): TextureRegion = when (kind) {
        PieceKind.STONE_BLOCK -> stoneBlock
        PieceKind.STONE_SLAB -> stoneSlab
        PieceKind.LONG_PLANK -> longPlank
        PieceKind.SHORT_PLANK -> shortPlank
    }

    override fun toString(): String = "Art(clouds=${clouds.size})"

    companion object {
        /**
         * Loads the generated sprites and paints the rest. The sprites are pixel art drawn at one
         * texel per world unit, so they are sampled with [SamplerFilter.NEAREST] and stay blocky
         * when the camera zooms in. Loaded with `region`, they are packed into one shared atlas
         * texture, so a whole level draws in a few calls.
         */
        fun load(assets: Assets): Art {
            val pixel = SamplerFilter.NEAREST
            return Art(
                knight = assets.region("knight.png", filter = pixel),
                knightCheering = assets.region("knight_cheer.png", filter = pixel),
                slingshot = assets.region("slingshot.png", filter = pixel),
                shot = assets.region("stone.png", filter = pixel),
                goblin = assets.region("goblin.png", filter = pixel),
                goblinKnockedOut = assets.region("goblin_ko.png", filter = pixel),
                stoneBlock = assets.region("block_stone.png", filter = pixel),
                stoneSlab = assets.region("block_stone_wide.png", filter = pixel),
                longPlank = assets.region("plank_long.png", filter = pixel),
                shortPlank = assets.region("plank_short.png", filter = pixel),
                bolt = assets.region("bolt.png", filter = pixel),
                star = assets.region("star.png", filter = pixel),
                mountains = assets.region("mountains.png", filter = pixel),
                castle = assets.region("castle_far.png", filter = pixel),
                clouds = listOf(assets.region("cloud1.png", filter = pixel), assets.region("cloud2.png", filter = pixel)),
                bush = assets.region("bush.png", filter = pixel),
                tree = assets.region("tree.png", filter = pixel),
                banner = assets.region("banner.png", filter = pixel),
                // A tiled sprite repeats a whole texture, so this copy gets one of its own.
                wallTile = assets.region("block_stone.png", filter = pixel, address = SamplerAddress.REPEAT),
                groundTile = assets.createTexture(paintGroundTile(GROUND_TEXELS), pixel, SamplerAddress.REPEAT).asRegion(),
                sky = assets.createTexture(paintSky()).asRegion(),
                whitePixel = assets.whitePixel,
                spark = assets.disc(6),
            )
        }

        /** The ground is drawn this many texels deep, from its grass down past the bottom of the view. */
        const val GROUND_TEXELS = 48
    }
}

/** The sound effects and the music, loaded once at startup. */
class Sounds(
    val stretch: Sound,
    val launch: Sound,
    val hitStone: Sound,
    val hitWood: Sound,
    val boltSnap: Sound,
    val goblinDown: Sound,
    val levelClear: Sound,
    val levelFailed: Sound,
    val button: Sound,
    val music: MusicTrack,
) {
    override fun toString(): String = "Sounds(music=$music)"

    companion object {
        fun load(assets: Assets): Sounds = Sounds(
            stretch = assets.sound("stretch.wav"),
            launch = assets.sound("launch.wav"),
            hitStone = assets.sound("hit_stone.wav"),
            hitWood = assets.sound("hit_wood.wav"),
            boltSnap = assets.sound("bolt_snap.wav"),
            goblinDown = assets.sound("goblin_down.wav"),
            levelClear = assets.sound("level_clear.wav"),
            levelFailed = assets.sound("level_failed.wav"),
            button = assets.sound("button.wav"),
            music = assets.musicTrack("music.ogg"),
        )
    }
}

/**
 * What lasts for the whole process, across every scene and every level: the art, sounds and
 * controls, which level is being played, the score of each level in this campaign, the best
 * campaign score, and the
 * totals the exit line reports. It is an `App.resources` resource, inserted at startup and read
 * through [App.game]. The state of one try at a level lives in [Round].
 */
class Game(val art: Art, val sounds: Sounds, val isAutopilot: Boolean) {
    val random: Random = if (isAutopilot) Random(Tuning.AUTOPILOT_SEED) else Random.Default

    val controls = Controls()

    /** The level being played, from 0. */
    var levelIndex = 0

    val level: Level get() = Levels.all[levelIndex]

    /** The score and the stars of each level cleared in this campaign; 0 for one not cleared yet. */
    val levelScores = IntArray(Levels.all.size)
    val levelStars = IntArray(Levels.all.size)

    val campaignScore: Int get() = levelScores.sum()

    var bestScore = 0

    /** The level this campaign goes on at, from 0: the first one not cleared, or the number of levels when all are. */
    val nextLevelIndex: Int get() = levelScores.indexOf(0).let { if (it >= 0) it else levelScores.size }

    /**
     * Whether this campaign has a level cleared and another still to clear, whether it began in this
     * run or was saved by an earlier one. The title screen then goes on with it, and it is what
     * [writeProgress] saves; before the first level is cleared there is nothing to go on with.
     */
    val isCampaignUnderWay: Boolean get() = nextLevelIndex in 1 until Levels.all.size

    /** The total of the last campaign played to its end, or 0 before one has been. */
    var lastCampaignScore = 0

    /** Totals over every try, for the line printed at exit and the autopilot's check. */
    var goblinsDefeated = 0
    var levelsCleared = 0
    var levelsFailed = 0

    /** How many tries the autopilot has made at the current level, so each retry aims a little differently. */
    var autopilotTries = 0

    private var isMusicOn = false

    /** Reused for screen text that changes every frame, so drawing it allocates no `String`. */
    val text = StringBuilder()

    /** Starts a new campaign at level 1. */
    fun startCampaign() {
        levelIndex = 0
        levelScores.fill(0)
        levelStars.fill(0)
        autopilotTries = 0
    }

    /** Goes on with this campaign at the first level not cleared yet. */
    fun continueCampaign() {
        levelIndex = nextLevelIndex
    }

    /**
     * Takes up the campaign an earlier run saved: [scores] are those of the levels it cleared, in
     * order, as [readProgress] returns them, and the level after them is next. An empty list leaves
     * a campaign with no level cleared.
     */
    fun restoreCampaign(scores: List<Int>) {
        for ((index, score) in scores.withIndex()) {
            levelScores[index] = score
            levelStars[index] = starsFor(checkNotNull(stonesLeftOrNull(Levels.all[index], score)))
        }
    }

    /** Fades the music in, unless it is already on. */
    fun startMusic(app: App) {
        if (isMusicOn) return
        app.audio.music.play(sounds.music, fadeIn = Tuning.MUSIC_FADE)
        app.audio.music.volume = Tuning.MUSIC_VOLUME
        isMusicOn = true
    }

    override fun toString(): String =
        "Game(level=${levelIndex + 1}, score=$campaignScore, goblins=$goblinsDefeated, autopilot=$isAutopilot)"
}

/** Where a try at a level is. */
enum class RoundState {
    /** The camera shows the castle, then comes back to the sling. */
    INTRO,

    /** A stone sits in the sling, and the player aims. */
    AIMING,

    /** The stone is in the air or rolling. */
    FLYING,

    /** The stone has stopped; the towers come to rest before the next stone. */
    SETTLING,

    /** Every goblin is down: the level's end screen follows in a moment. */
    CLEARED,

    /** The stones ran out with goblins left: the fail screen follows in a moment. */
    FAILED,
}

/**
 * The sling's pull: which way it aims, as an angle above the horizon, how far it is pulled back,
 * from 0 to 1, and whether it is being pulled at all.
 */
class Sling {
    var angle = Tuning.START_AIM_ANGLE
    var power = 0f
    var isPulling = false

    /** Whether the pull is the mouse's, which places the pouch itself, rather than keys or a gamepad's. */
    var isHeldByMouse = false

    override fun toString(): String = "Sling(angle=$angle, power=$power, pulling=$isPulling)"
}

/**
 * The state of one try at a level, from the play scene's entry to its end screen. The play scene
 * inserts a new one each time it enters, so every try starts fresh, and reads it through [App.round].
 */
class Round(val game: Game, val level: Level) {
    var state = RoundState.INTRO

    /** Seconds spent in the current [state]. */
    var stateSeconds = 0f

    var stonesLeft = Tuning.STONES_PER_LEVEL
    var goblinsLeft = level.goblins.size
    var goblinsDown = 0

    /** Points for goblins this try; the stones left are added when the level is cleared. */
    var score = 0

    val sling = Sling()

    /** The stone in the air, or `null` while none is. */
    var shot: Entity? = null

    /** The hardest a bolt pulled while the level settled at its start, and since the last throw began. */
    var restingBoltForce = 0f
    var peakBoltForce = 0f

    /** Seconds of camera shake left, and seconds until another thud may sound. */
    var shake = 0f
    var thudCooldown = 0f

    /** Which of the level's planned throws the autopilot makes next, and how far it means to pull. */
    var autopilotThrow = 0
    var targetPower = 0f

    /** Bonus for the stones left, set when the level is cleared. */
    val stoneBonus: Int get() = if (state == RoundState.CLEARED) stonesLeft * Tuning.STONE_BONUS else 0

    /** Stars for a cleared level, as [starsFor] counts them. */
    val stars: Int get() = if (state == RoundState.CLEARED) starsFor(stonesLeft) else 0

    /** Moves the try on to [next], starting its clock again. */
    fun enter(next: RoundState) {
        state = next
        stateSeconds = 0f
    }

    override fun toString(): String = "Round(level=${level.number}, state=$state, stones=$stonesLeft, goblins=$goblinsLeft)"
}

/** The state of the whole process, inserted as a resource at startup. */
val App.game: Game get() = resources.get()

/** The state of the try being played, inserted as a resource each time the play scene enters. */
val App.round: Round get() = resources.get()
