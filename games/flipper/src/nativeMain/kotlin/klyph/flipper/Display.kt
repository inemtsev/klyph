package klyph.flipper

import klyph.app.App
import klyph.app.deltaSeconds
import klyph.app.elapsedSeconds
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

// What the score display shows on each screen. Every function here clears the DotMatrix and writes
// one frame into it; the cabinet draws it afterwards. Big text is the font at scale 2, 12 dots a
// letter, so a big line holds 10 letters; small text holds 21.

/** How a message on the display moves. */
enum class DisplayEffect {
    /** The title is revealed from left to right. */
    WIPE,

    /** The title blinks. */
    FLASH,

    /** Dots twinkle all over the display around the text. */
    SPARKLE,

    /** A moon circles the display's edge, leaving a fading trail: the Last Call animation. */
    ORBIT,
}

/** A message the display shows over the score for a while: a big [title] and a small [detail] under it. */
class DisplayMessage {
    var title = ""
        private set
    var detail = ""
        private set
    var effect = DisplayEffect.WIPE
        private set

    /** Seconds since it was shown, and seconds it has left. */
    var age = 0f
        private set
    var secondsLeft = 0f
        private set

    val isShowing: Boolean get() = secondsLeft > 0f

    /** Shows [title] and [detail] for [seconds], replacing whatever was shown. */
    fun show(title: String, detail: String, seconds: Float, effect: DisplayEffect) {
        this.title = title
        this.detail = detail
        this.effect = effect
        age = 0f
        secondsLeft = seconds
    }

    /** Takes the message off the display. */
    fun clear() {
        secondsLeft = 0f
    }

    /** Moves the message's clock on by [dt] seconds. */
    fun advance(dt: Float) {
        age += dt
        secondsLeft -= dt
    }

    override fun toString(): String = "DisplayMessage(title=$title, left=$secondsLeft)"
}

/** Play scene LATE_UPDATE system: writes the game's frame into the display. */
fun Match.composeDisplay(app: App) {
    val display = game.display
    display.clear()
    message.advance(app.time.deltaSeconds)
    when {
        phase == MatchPhase.COUNTING_BONUS -> composeBonus(display)
        message.isShowing -> composeMessage(display, message, app.time.elapsedSeconds)
        else -> composeScore(display, app.time.elapsedSeconds)
    }
}

/** The score in big digits, and the ball and the bonus multiplier under it. */
private fun Match.composeScore(display: DotMatrix, seconds: Float) {
    val text = game.text
    text.clear()
    appendScore(text, score)
    display.writeCentred(text, y = 3, scale = 2)
    text.clear()
    if (isMultiball) {
        if (blink(seconds, 1.5f)) text.append("MULTIBALL")
    } else {
        text.append("BALL ").append(ballNumber)
    }
    display.write(text, x = 1, y = 24)
    text.clear()
    text.append("BONUS X").append(multiplier)
    display.writeRight(text, y = 24)
}

/** The bonus count after a drain: the multiplied total counting up. */
private fun Match.composeBonus(display: DotMatrix) {
    val text = game.text
    text.clear()
    text.append("BONUS X").append(multiplier)
    display.writeCentred(text, y = 2, scale = 2)
    text.clear()
    appendScore(text, bonusCounted)
    display.writeCentred(text, y = 22)
}

/** A message: its title big and its detail small, moving as its effect says. */
private fun composeMessage(display: DotMatrix, message: DisplayMessage, seconds: Float) {
    val age = message.age
    when (message.effect) {
        DisplayEffect.WIPE -> {
            val columns = (age * WIPE_SPEED).toInt()
            display.writeCentred(message.title, y = 3, scale = 2, visibleColumns = columns)
        }
        DisplayEffect.FLASH -> if (blink(age, 5f)) display.writeCentred(message.title, y = 3, scale = 2)
        DisplayEffect.SPARKLE -> {
            sparkle(display, seconds)
            display.writeCentred(message.title, y = 3, scale = 2)
        }
        DisplayEffect.ORBIT -> {
            orbit(display, age)
            display.writeCentred(message.title, y = 4, scale = 2)
        }
    }
    display.writeCentred(message.detail, y = 23, level = 0.85f)
}

/** Title screen LATE_UPDATE system: the table's name, and in turn how to start and the high score. */
fun composeAttract(app: App) {
    val game = app.game
    val display = game.display
    val seconds = app.time.elapsedSeconds
    display.clear()
    orbit(display, seconds)
    planets(display, seconds)
    display.writeCentred("THE LAST", y = 2, level = 0.9f)
    display.writeCentred("ORBIT", y = 10, scale = 2)
    val text = game.text
    text.clear()
    when ((seconds / 2.5f).toInt() % 3) {
        0 -> text.append(if (app.isTouch) "TAP TO PLAY" else "PRESS START")
        1 -> text.append("HIGH SCORE ").also { appendScore(it, game.highScore) }
        else -> text.append("LAST CALL AT THE BAR")
    }
    display.writeCentred(text, y = 25, level = 0.85f)
}

/** Pause scene LATE_UPDATE system: "PAUSED" over the score. */
fun composePaused(app: App) {
    val game = app.game
    val display = game.display
    display.clear()
    display.writeCentred("PAUSED", y = 3, scale = 2)
    val hint = if (app.isTouch) "TAP TO PLAY ON" else "ESC TO PLAY ON"
    if (blink(app.time.elapsedSeconds, 1.5f)) display.writeCentred(hint, y = 23, level = 0.85f)
}

/** Game over scene LATE_UPDATE system: the final score, then the high score. */
fun composeGameOver(app: App) {
    val game = app.game
    val match = app.match
    val display = game.display
    val seconds = app.time.elapsedSeconds
    display.clear()
    sparkle(display, seconds)
    display.writeCentred("GAME OVER", y = 3, scale = 2)
    val text = game.text
    text.clear()
    if ((seconds / 2f).toInt() % 2 == 0) {
        text.append("SCORE ")
        appendScore(text, match.score)
    } else {
        text.append("HIGH ")
        appendScore(text, game.highScore)
    }
    display.writeCentred(text, y = 23)
}

/** Appends [value] to [text] with a comma between each group of three digits: 1,234,567. */
fun appendScore(text: StringBuilder, value: Int) {
    var divisor = 1
    while (divisor <= value / 1000) divisor *= 1000
    text.append(value / divisor)
    var rest = value % divisor
    divisor /= 1000
    while (divisor >= 1) {
        val group = rest / divisor
        text.append(',')
        if (group < 100) text.append('0')
        if (group < 10) text.append('0')
        text.append(group)
        rest %= divisor
        divisor /= 1000
    }
}

/** Returns `true` for the first half of each of [timesPerSecond] blinks a second. */
private fun blink(seconds: Float, timesPerSecond: Float): Boolean = (seconds * timesPerSecond * 2f).toInt() % 2 == 0

/**
 * Twinkles a scatter of dots, a new scatter twelve times a second. The dots are picked by a
 * small hash of their place and the moment rather than a random source, so it allocates nothing
 * and looks the same in every run.
 */
private fun sparkle(display: DotMatrix, seconds: Float) {
    val moment = (seconds * 12f).toInt()
    for (y in 0 until DotMatrix.ROWS) {
        for (x in 0 until DotMatrix.COLUMNS) {
            val hash = (x * 73856093) xor (y * 19349663) xor (moment * 83492791)
            if ((hash ushr 3) % 37 == 0) display.light(x, y, 0.35f)
        }
    }
}

/** Sends a moon round the display's edge, one lap every two seconds, with a trail behind it. */
private fun orbit(display: DotMatrix, seconds: Float) {
    val laps = seconds / 2f
    val trail = 24
    for (i in 0 until trail) lightEdge(display, laps - i * 0.004f, 1f - i / trail.toFloat())
}

/** Draws a small planet at each end of the display, each with a moon going round it. */
private fun planets(display: DotMatrix, seconds: Float) {
    val pulse = 0.5f + 0.5f * sin(seconds * 3f)
    display.circle(6f, 15.5f, 3.5f, 0.3f + 0.4f * pulse)
    display.circle(121f, 15.5f, 3.5f, 0.3f + 0.4f * (1f - pulse))
    val angle = seconds * 2f * PI.toFloat()
    display.light((6f + 5.5f * cos(angle)).toInt(), (15.5f + 2f * sin(angle)).toInt(), 0.9f)
    display.light((121f - 5.5f * cos(angle)).toInt(), (15.5f - 2f * sin(angle)).toInt(), 0.9f)
}

/** Lights the dot at [laps] round the edge of the display, clockwise from the top-left corner, to [level]. */
private fun lightEdge(display: DotMatrix, laps: Float, level: Float) {
    val width = DotMatrix.COLUMNS - 1
    val height = DotMatrix.ROWS - 1
    val perimeter = 2 * (width + height)
    val d = ((laps - floor(laps)) * perimeter).toInt()
    when {
        d < width -> display.light(d, 0, level)
        d < width + height -> display.light(width, d - width, level)
        d < 2 * width + height -> display.light(width - (d - width - height), height, level)
        else -> display.light(0, height - (d - 2 * width - height), level)
    }
}

/** How many dots a second a wipe reveals. */
private const val WIPE_SPEED = 260f
