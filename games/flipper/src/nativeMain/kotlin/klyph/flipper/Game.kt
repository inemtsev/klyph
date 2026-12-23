package klyph.flipper

import klyph.app.App
import klyph.app.Assets
import klyph.app.Storage
import klyph.audio.MusicTrack
import klyph.audio.Sound
import klyph.platform.Color
import klyph.platform.FileException
import klyph.platform.Image
import klyph.platform.SamplerAddress
import klyph.platform.fillCircle
import klyph.render.TextureRegion
import klyph.render.asRegion
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The pictures the game draws. The generated art is loaded from `assets/` with `assets.region`,
 * which packs every file into one shared atlas texture; the two soft glows are painted in code.
 */
class Art(
    val playfield: TextureRegion,
    val cantina: TextureRegion,
    val ball: TextureRegion,
    val bumper: TextureRegion,
    val flipper: TextureRegion,
    val slingshot: TextureRegion,
    val targetUp: TextureRegion,
    val targetDown: TextureRegion,
    val saucer: TextureRegion,
    val lamp: TextureRegion,
    val plunger: TextureRegion,
    /** A round glow, white in the middle fading to nothing at the edge, tinted for lamps and flashes. */
    val glow: TextureRegion,
    /** A soft band, bright along its middle row, stretched along the neon tubes on the walls. */
    val tubeGlow: TextureRegion,
    /** One dot of the score display. */
    val dot: TextureRegion,
    /**
     * One cell of the score display, a dot with its share of the gap around it, in a texture that
     * repeats, so a single tiled quad draws the whole grid of unlit dots.
     */
    val dotCell: TextureRegion,
    val whitePixel: TextureRegion,
) {
    override fun toString(): String = "Art(playfield=$playfield)"

    companion object {
        fun load(assets: Assets): Art = Art(
            playfield = assets.region("playfield.jpg"),
            cantina = assets.region("cantina.png"),
            ball = assets.region("ball.png"),
            bumper = assets.region("bumper.png"),
            flipper = assets.region("flipper.png"),
            slingshot = assets.region("slingshot.png"),
            targetUp = assets.region("target_up.png"),
            targetDown = assets.region("target_down.png"),
            saucer = assets.region("saucer.png"),
            lamp = assets.region("lamp.png"),
            plunger = assets.region("plunger.png"),
            glow = assets.createTexture(paintGlow(64)).asRegion(),
            tubeGlow = assets.createTexture(paintTubeGlow(32)).asRegion(),
            dot = assets.disc(8),
            dotCell = assets.createTexture(paintDotCell(12), address = SamplerAddress.REPEAT).asRegion(),
            whitePixel = assets.whitePixel,
        )

        /**
         * Paints a cell [size] texels square holding a white disc in its middle, as wide as the
         * display's dots are against their spacing, and transparent around it.
         */
        private fun paintDotCell(size: Int): Image {
            val image = Image(size, size)
            val middle = size / 2f
            image.fillCircle(centerX = middle, centerY = middle, radius = middle * DOT_FILL, color = Color.WHITE)
            return image
        }

        /** Paints a white disc [size] texels across whose alpha falls from 1 in the middle to 0 at the rim. */
        private fun paintGlow(size: Int): Image {
            val image = Image(size, size)
            val middle = (size - 1) / 2f
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val dx = (x - middle) / middle
                    val dy = (y - middle) / middle
                    val fade = (1f - sqrt(dx * dx + dy * dy)).coerceIn(0f, 1f)
                    image[x, y] = Color(1f, 1f, 1f, fade * fade)
                }
            }
            return image
        }

        /** Paints a white band [height] texels tall, opaque along its middle and fading up and down. */
        private fun paintTubeGlow(height: Int): Image {
            val image = Image(4, height)
            val middle = (height - 1) / 2f
            for (y in 0 until height) {
                val d = (y - middle) / (middle / 2.5f)
                val alpha = exp(-d * d)
                for (x in 0 until 4) image[x, y] = Color(1f, 1f, 1f, alpha)
            }
            return image
        }
    }
}

/** The sound effects and the music, loaded once at startup. */
class Sounds(
    val flipper: Sound,
    val bumper: Sound,
    val sling: Sound,
    val target: Sound,
    val lane: Sound,
    val orbit: Sound,
    val saucerCatch: Sound,
    val saucerKick: Sound,
    val plungerPull: Sound,
    val launch: Sound,
    val saved: Sound,
    val drain: Sound,
    val tick: Sound,
    val multiball: Sound,
    val gameOver: Sound,
    val button: Sound,
    val music: MusicTrack,
) {
    override fun toString(): String = "Sounds(music=$music)"

    companion object {
        fun load(assets: Assets): Sounds = Sounds(
            flipper = assets.sound("flipper.wav"),
            bumper = assets.sound("bumper.wav"),
            sling = assets.sound("sling.wav"),
            target = assets.sound("target.wav"),
            lane = assets.sound("lane.wav"),
            orbit = assets.sound("orbit.wav"),
            saucerCatch = assets.sound("saucer_catch.wav"),
            saucerKick = assets.sound("saucer_kick.wav"),
            plungerPull = assets.sound("plunger_pull.wav"),
            launch = assets.sound("launch.wav"),
            saved = assets.sound("saved.wav"),
            drain = assets.sound("drain.wav"),
            tick = assets.sound("tick.wav"),
            multiball = assets.sound("multiball.wav"),
            gameOver = assets.sound("gameover.wav"),
            button = assets.sound("button.wav"),
            music = assets.musicTrack("music.ogg"),
        )
    }
}

/**
 * What lasts for the whole process, across every game: art, sounds, the controls, the score
 * display, the high score and the totals the exit line reports. It is an `App.resources`
 * resource, inserted at startup and read through [App.game]. One game of three balls is a
 * [Match]; the machine itself, its bodies and pictures, is the [Table].
 */
class Game(val art: Art, val sounds: Sounds, val isAutopilot: Boolean) {
    /** The autopilot's choices come from a fixed seed, so its runs repeat. */
    val random: Random = if (isAutopilot) Random(Tuning.AUTOPILOT_SEED) else Random.Default

    val controls = Controls()

    /** The autopilot's timers; unused unless [isAutopilot]. */
    val autopilot = Autopilot()

    val display = DotMatrix()

    /** Whether the title screen is up, so the table shows its idle lights instead of a game's. */
    var isAttract = true

    /** The best score of any finished game, saved between runs; under the autopilot, of this run only. */
    var highScore = 0

    // Totals over every game, for the line printed at exit and the autopilot's check.
    var gamesPlayed = 0
    var totalScore = 0
    var ballsDrained = 0
    var bumperHits = 0
    var lastCalls = 0
    var multiballs = 0

    /** Reused for text that changes every frame, so drawing it allocates no `String`. */
    val text = StringBuilder()

    private var isMusicOn = false

    /** Fades the music in, unless it is already playing. */
    fun startMusic(app: App) {
        if (isMusicOn) return
        app.audio.music.play(sounds.music, fadeIn = Tuning.MUSIC_FADE)
        app.audio.music.volume = Tuning.MUSIC_VOLUME
        isMusicOn = true
    }

    override fun toString(): String =
        "Game(high=$highScore, games=$gamesPlayed, drained=$ballsDrained, bumpers=$bumperHits, autopilot=$isAutopilot)"
}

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

/** The state of the whole process, inserted as a resource at startup. */
val App.game: Game get() = resources.get()
