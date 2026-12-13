package klyph.squish

import klyph.app.App
import klyph.app.Assets
import klyph.app.Storage
import klyph.audio.MusicTrack
import klyph.audio.Sound
import klyph.entity.Entity
import klyph.platform.Color
import klyph.platform.FileException
import klyph.platform.Image
import klyph.platform.fillCircle
import klyph.math.degrees
import klyph.render.TextureRegion
import klyph.render.asRegion
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.time.Duration

/** The textures the game draws, loaded or drawn once at startup. */
class Art(
    val ant: TextureRegion,
    val ladybug: TextureRegion,
    val caterpillar: TextureRegion,
    val cake: TextureRegion,
    val watermelon: TextureRegion,
    val swatter: TextureRegion,
    /** A white blob with drops around it, tinted by the kind of bug squished on it. */
    val splat: TextureRegion,
    /** A small white disc that droplets and crumbs are drawn from, tinted by their emitter. */
    val droplet: TextureRegion,
) {
    fun bug(kind: BugKind): TextureRegion = when (kind) {
        BugKind.ANT -> ant
        BugKind.LADYBUG -> ladybug
        BugKind.CATERPILLAR -> caterpillar
    }

    fun food(kind: FoodKind): TextureRegion = when (kind) {
        FoodKind.CAKE -> cake
        FoodKind.WATERMELON -> watermelon
    }

    override fun toString(): String = "Art(swatter=$swatter)"

    companion object {
        fun load(assets: Assets): Art = Art(
            ant = assets.region("ant.png"),
            ladybug = assets.region("ladybug.png"),
            caterpillar = assets.region("caterpillar.png"),
            cake = assets.region("cake.png"),
            watermelon = assets.region("watermelon.png"),
            swatter = assets.region("swatter.png"),
            splat = assets.createTexture(splatImage(Tuning.SPLAT_TEXELS)).asRegion(),
            droplet = assets.disc(Tuning.DROPLET_TEXELS),
        )
    }
}

/** The sound effects and the music the game plays, loaded once at startup. */
class Sounds(
    val squish: Sound,
    val munch: Sound,
    val start: Sound,
    val end: Sound,
    val music: MusicTrack,
) {
    override fun toString(): String = "Sounds(music=$music)"

    companion object {
        fun load(assets: Assets): Sounds = Sounds(
            squish = assets.sound("squish.wav"),
            munch = assets.sound("munch.wav"),
            start = assets.sound("start.wav"),
            end = assets.sound("end.wav"),
            music = assets.musicTrack("music.ogg"),
        )
    }
}

/**
 * What lasts for the whole process, across every scene and every round: art, sounds, the cursor,
 * the best score and the totals the exit line reports. It is an `App.resources` resource, inserted
 * at startup and read through [App.game]. The state of one round lives in [Round].
 */
class Game(val art: Art, val sounds: Sounds, val isAutopilot: Boolean) {
    val random: Random = if (isAutopilot) Random(Tuning.AUTOPILOT_SEED) else Random.Default

    /** Picks squish pitches. Kept apart from [random] so sound leaves the autopilot's runs unchanged. */
    val soundRandom: Random = Random.Default

    val controls = Controls()

    /** Score of the last round that ended. */
    var lastScore = 0

    /** Best score of every round, kept in the game's save folder as `best.txt` unless the autopilot plays. */
    var bestScore = 0

    /** Bugs squished over every round, for the line printed at exit. */
    var totalSquished = 0

    /** Rounds played to the end, for the line printed at exit. */
    var roundsPlayed = 0

    /** When the end screen appeared, so it can ignore early presses and the autopilot can play again. */
    var endedAt: Duration = Duration.ZERO

    /** Seconds left of the swatter's slap; it is drawn squashed while this is above zero. */
    var slapTimer = 0f

    /** Seconds until the autopilot may swat again. */
    var autopilotCooldown = 0f

    /** Whether the music was last started rather than stopped. */
    private var isMusicOn = false

    /** Reused for screen text that changes every frame, so drawing it allocates no `String`. */
    val text = StringBuilder()

    /** Reused for the bugs under the swatter, so a swat allocates no list. */
    val hits = ArrayList<Entity>()

    /** Fades the music in, unless it is already on. */
    fun startMusic(app: App) {
        if (isMusicOn) return
        app.audio.music.play(sounds.music, fadeIn = Tuning.MUSIC_FADE)
        isMusicOn = true
    }

    override fun toString(): String =
        "Game(best=$bestScore, squished=$totalSquished, rounds=$roundsPlayed, autopilot=$isAutopilot)"
}

/** Why a round ended. */
enum class RoundEnd { TIME_UP, FOOD_EATEN }

/**
 * The state of one round, from the play scene's entry to the end screen: the food, the score, the
 * clock and the spawn timer. The play scene inserts a new one each time it enters, so every round
 * starts fresh, and reads it through [App.round].
 */
class Round(val game: Game, val food: List<Entity>) {
    var score = 0

    /** Seconds played; the clock stops while paused because the play scene's systems do. */
    var elapsed = 0f

    /** Seconds until the next bug comes. */
    var spawnTimer = Tuning.FIRST_SPAWN_DELAY

    /** Set once the time is up or the food is gone; the play scene then shows the end screen. */
    var endOrNull: RoundEnd? = null

    val secondsLeft: Float get() = (Tuning.ROUND_SECONDS - elapsed).coerceAtLeast(0f)

    /** How far into the round, from 0 at the start to 1 when the time is up. */
    val progress: Float get() = (elapsed / Tuning.ROUND_SECONDS).coerceIn(0f, 1f)

    override fun toString(): String = "Round(score=$score, elapsed=$elapsed, end=$endOrNull)"
}

/** The state of the whole process, inserted as a resource at startup. */
val App.game: Game get() = resources.get()

/** The state of the round being played, inserted as a resource each time the play scene enters. */
val App.round: Round get() = resources.get()

/**
 * Returns a white splat [size] texels across: a round blob with smaller drops around it, at
 * fixed angles so every run draws the same splat.
 */
private fun splatImage(size: Int): Image {
    val half = size / 2f
    val image = Image(size, size)
    image.fillCircle(centerX = half, centerY = half, radius = size * 0.3f, color = Color.WHITE)
    for (i in 0 until SPLAT_DROPS.size / 2) {
        val angle = SPLAT_DROPS[2 * i].degrees
        val radius = SPLAT_DROPS[2 * i + 1] * size
        // Every drop touches the image's edge, so the larger ones sit closer to the blob.
        val distance = half - radius - 1f
        image.fillCircle(
            centerX = half + distance * cos(angle),
            centerY = half + distance * sin(angle),
            radius = radius,
            color = Color.WHITE,
        )
    }
    return image
}

/** Angle in degrees and radius as a share of the image of each drop around the splat's blob. */
private val SPLAT_DROPS = floatArrayOf(10f, 0.09f, 75f, 0.06f, 130f, 0.11f, 200f, 0.07f, 250f, 0.1f, 315f, 0.08f, 345f, 0.05f)

/** Returns the best score saved in `best.txt`, or 0 when the file is missing or does not hold a whole number of at least 0. */
fun Storage.readBestScore(): Int = readTextOrNull(BEST_SCORE_FILE)?.trim()?.toIntOrNull()?.takeIf { it >= 0 } ?: 0

/** Saves [score] as the best score in `best.txt`, and prints one line instead of failing when the file cannot be written. */
fun Storage.writeBestScore(score: Int) {
    try {
        writeText(BEST_SCORE_FILE, score.toString())
    } catch (e: FileException) {
        println("Could not save the best score: ${e.message}")
    }
}

private const val BEST_SCORE_FILE = "best.txt"
