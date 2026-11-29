package klyph.flipper

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The score display: a grid of [COLUMNS] by [ROWS] amber dots, like the dot-matrix displays of
 * arcade pinball machines. The game clears it and writes into it every frame, and the cabinet
 * draws each dot at its brightness; nothing here draws.
 *
 * Text is written with [DotFont], 5 dots wide and 7 tall, at scale 1 or doubled at scale 2.
 */
class DotMatrix {
    private val brightness = FloatArray(COLUMNS * ROWS)

    /** Turns every dot off. */
    fun clear() {
        brightness.fill(0f)
    }

    /** Returns how bright the dot at ([x], [y]) is, from 0 for off to 1 for fully lit. */
    fun brightnessAt(x: Int, y: Int): Float = brightness[y * COLUMNS + x]

    /** Lights the dot at ([x], [y]) to [level], unless it is already brighter. Dots outside the grid are ignored. */
    fun light(x: Int, y: Int, level: Float = 1f) {
        if (x !in 0 until COLUMNS || y !in 0 until ROWS) return
        val i = y * COLUMNS + x
        if (level > brightness[i]) brightness[i] = level
    }

    /** Returns how many dots wide [text] is at [scale], with one dot between letters. */
    fun widthOf(text: CharSequence, scale: Int = 1): Int =
        if (text.isEmpty()) 0 else (text.length * (DotFont.WIDTH + 1) - 1) * scale

    /**
     * Writes [text] with its top-left corner at ([x], [y]) at [scale], each letter [DotFont.WIDTH]
     * by [DotFont.HEIGHT] dots times [scale], lighting only the first [visibleColumns] columns of
     * dots from [x], so a caller can wipe text in from the left.
     */
    fun write(text: CharSequence, x: Int, y: Int, scale: Int = 1, level: Float = 1f, visibleColumns: Int = COLUMNS) {
        for (index in text.indices) {
            val left = x + index * (DotFont.WIDTH + 1) * scale
            val rows = DotFont.rowsOf(text[index])
            for (row in 0 until DotFont.HEIGHT) {
                for (column in 0 until DotFont.WIDTH) {
                    val isLit = rows[row] and (1 shl (DotFont.WIDTH - 1 - column)) != 0
                    val dotX = left + column * scale
                    if (isLit && dotX - x < visibleColumns) lightBlock(dotX, y + row * scale, scale, level)
                }
            }
        }
    }

    /** Lights a square of [size] by [size] dots with its top-left corner at ([x], [y]). */
    private fun lightBlock(x: Int, y: Int, size: Int, level: Float) {
        for (dy in 0 until size) {
            for (dx in 0 until size) light(x + dx, y + dy, level)
        }
    }

    /** Writes [text] centred across the display with its top at [y]. */
    fun writeCentred(text: CharSequence, y: Int, scale: Int = 1, level: Float = 1f, visibleColumns: Int = COLUMNS) {
        write(text, (COLUMNS - widthOf(text, scale)) / 2, y, scale, level, visibleColumns)
    }

    /** Writes [text] with its right edge at the display's right edge less [margin], its top at [y]. */
    fun writeRight(text: CharSequence, y: Int, margin: Int = 1, scale: Int = 1, level: Float = 1f) {
        write(text, COLUMNS - margin - widthOf(text, scale), y, scale, level)
    }

    /** Lights the outline of a circle about ([centerX], [centerY]), [radius] dots round. */
    fun circle(centerX: Float, centerY: Float, radius: Float, level: Float = 1f) {
        val steps = (radius * 7f).toInt().coerceAtLeast(8)
        for (i in 0 until steps) {
            val angle = i * 2f * kotlin.math.PI.toFloat() / steps
            light((centerX + radius * cos(angle)).roundToInt(), (centerY + radius * sin(angle)).roundToInt(), level)
        }
    }

    override fun toString(): String = "DotMatrix(${COLUMNS}x$ROWS)"

    companion object {
        const val COLUMNS = 128
        const val ROWS = 32
    }
}

/**
 * A font of capital letters, digits and a little punctuation, 5 dots wide and 7 tall. Each glyph
 * is written as 7 rows of `#` for a lit dot and `.` for an unlit one; a character it lacks is
 * drawn as a blank.
 */
object DotFont {
    const val WIDTH = 5
    const val HEIGHT = 7

    private val GLYPHS: Map<Char, String> = mapOf(
        'A' to ".###. #...# #...# ##### #...# #...# #...#",
        'B' to "####. #...# #...# ####. #...# #...# ####.",
        'C' to ".###. #...# #.... #.... #.... #...# .###.",
        'D' to "####. #...# #...# #...# #...# #...# ####.",
        'E' to "##### #.... #.... ####. #.... #.... #####",
        'F' to "##### #.... #.... ####. #.... #.... #....",
        'G' to ".###. #...# #.... #.### #...# #...# .####",
        'H' to "#...# #...# #...# ##### #...# #...# #...#",
        'I' to ".###. ..#.. ..#.. ..#.. ..#.. ..#.. .###.",
        'J' to "..### ...#. ...#. ...#. ...#. #..#. .##..",
        'K' to "#...# #..#. #.#.. ##... #.#.. #..#. #...#",
        'L' to "#.... #.... #.... #.... #.... #.... #####",
        'M' to "#...# ##.## #.#.# #.#.# #...# #...# #...#",
        'N' to "#...# #...# ##..# #.#.# #..## #...# #...#",
        'O' to ".###. #...# #...# #...# #...# #...# .###.",
        'P' to "####. #...# #...# ####. #.... #.... #....",
        'Q' to ".###. #...# #...# #...# #.#.# #..#. .##.#",
        'R' to "####. #...# #...# ####. #.#.. #..#. #...#",
        'S' to ".#### #.... #.... .###. ....# ....# ####.",
        'T' to "##### ..#.. ..#.. ..#.. ..#.. ..#.. ..#..",
        'U' to "#...# #...# #...# #...# #...# #...# .###.",
        'V' to "#...# #...# #...# #...# #...# .#.#. ..#..",
        'W' to "#...# #...# #...# #.#.# #.#.# #.#.# .#.#.",
        'X' to "#...# #...# .#.#. ..#.. .#.#. #...# #...#",
        'Y' to "#...# #...# .#.#. ..#.. ..#.. ..#.. ..#..",
        'Z' to "##### ....# ...#. ..#.. .#... #.... #####",
        '0' to ".###. #...# #..## #.#.# ##..# #...# .###.",
        '1' to "..#.. .##.. ..#.. ..#.. ..#.. ..#.. .###.",
        '2' to ".###. #...# ....# ...#. ..#.. .#... #####",
        '3' to "####. ....# ....# .###. ....# ....# ####.",
        '4' to "...#. ..##. .#.#. #..#. ##### ...#. ...#.",
        '5' to "##### #.... ####. ....# ....# #...# .###.",
        '6' to "..##. .#... #.... ####. #...# #...# .###.",
        '7' to "##### ....# ...#. ..#.. .#... .#... .#...",
        '8' to ".###. #...# #...# .###. #...# #...# .###.",
        '9' to ".###. #...# #...# .#### ....# ...#. .##..",
        '!' to "..#.. ..#.. ..#.. ..#.. ..#.. ..... ..#..",
        '?' to ".###. #...# ....# ...#. ..#.. ..... ..#..",
        '.' to "..... ..... ..... ..... ..... .##.. .##..",
        ',' to "..... ..... ..... ..... .##.. ..#.. .#...",
        ':' to "..... .##.. .##.. ..... .##.. .##.. .....",
        '-' to "..... ..... ..... ##### ..... ..... .....",
        '+' to "..... ..#.. ..#.. ##### ..#.. ..#.. .....",
        '/' to "....# ....# ...#. ..#.. .#... #.... #....",
        '\'' to "..#.. ..#.. .#... ..... ..... ..... .....",
        ' ' to "..... ..... ..... ..... ..... ..... .....",
    )

    private val BLANK = IntArray(HEIGHT)

    /**
     * Each glyph's rows as bit masks, the leftmost dot in the highest of the five bits, indexed by
     * the character's code so a lookup allocates nothing.
     */
    private val ROWS: Array<IntArray> = Array(128) { code ->
        val pattern = GLYPHS[code.toChar()] ?: return@Array BLANK
        val rows = pattern.split(' ')
        IntArray(HEIGHT) { row -> rows[row].fold(0) { bits, dot -> (bits shl 1) or (if (dot == '#') 1 else 0) } }
    }

    /** Returns the rows of [char]'s glyph as bit masks; small letters use the capitals, unknown characters are blank. */
    fun rowsOf(char: Char): IntArray {
        val code = char.uppercaseChar().code
        return if (code < ROWS.size) ROWS[code] else BLANK
    }
}
