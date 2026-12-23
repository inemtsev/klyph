package klyph.topple

import klyph.app.Storage
import klyph.platform.FileException

// What is kept between runs, a line of text in a file each:
//
// - best.txt: the best score of a finished campaign. Every goblin has to fall, so the score differs
//   only by the stones left over, and the best score is the fewest stones over the three levels.
// - progress.txt: the score of each level cleared in the campaign the player is in, in order and
//   with a space between, such as "3500 4000". The level after the last of them is the one the
//   player is on; its stones are not kept, as a level is tried as often as it takes. There is no
//   file while the player is on the first level or once the last is cleared.
//
// A file that is missing or does not read so counts as nothing saved.

private const val BEST_SCORE_FILE = "best.txt"
private const val PROGRESS_FILE = "progress.txt"

/** Returns the saved best campaign score, or 0 when there is none. */
fun Storage.readBestScore(): Int = readTextOrNull(BEST_SCORE_FILE)?.trim()?.toIntOrNull()?.takeIf { it >= 0 } ?: 0

/** Saves [score] as the best campaign score, and prints one line instead of failing when the file cannot be written. */
fun Storage.writeBestScore(score: Int) {
    try {
        writeText(BEST_SCORE_FILE, score.toString())
    } catch (e: FileException) {
        println("Could not save the best score: ${e.message}")
    }
}

/** Returns the score of each level cleared in the saved campaign, in order, or an empty list when there is none. */
fun Storage.readProgress(): List<Int> {
    val words = readTextOrNull(PROGRESS_FILE)?.trim()?.split(' ') ?: return emptyList()
    val scores = words.mapNotNull { it.toIntOrNull() }
    val isCampaign = scores.size == words.size && scores.size < Levels.all.size &&
        scores.indices.all { stonesLeftOrNull(Levels.all[it], scores[it]) != null }
    return if (isCampaign) scores else emptyList()
}

/**
 * Saves the campaign whose score for each level is in [levelScores], 0 for one not cleared, or
 * removes the file when there is nothing to go on with: no level cleared yet, or all of them. Prints
 * one line instead of failing when the file cannot be written.
 */
fun Storage.writeProgress(levelScores: IntArray) {
    val cleared = levelScores.takeWhile { it > 0 }
    try {
        if (cleared.isEmpty() || cleared.size == levelScores.size) {
            delete(PROGRESS_FILE)
        } else {
            writeText(PROGRESS_FILE, cleared.joinToString(" "))
        }
    } catch (e: FileException) {
        println("Could not save the level reached: ${e.message}")
    }
}

/** Returns how many stones were left when [level] was cleared with [score], or `null` if no clear scores that. */
fun stonesLeftOrNull(level: Level, score: Int): Int? {
    val bonus = score - level.goblins.size * Tuning.GOBLIN_POINTS
    val stones = bonus / Tuning.STONE_BONUS
    // Clearing a level takes at least one throw.
    return if (bonus % Tuning.STONE_BONUS == 0 && stones in 0 until Tuning.STONES_PER_LEVEL) stones else null
}
