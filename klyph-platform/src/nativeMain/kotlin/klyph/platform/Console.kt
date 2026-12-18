package klyph.platform

import platform.posix.fflush
import platform.posix.fputs
import platform.posix.stderr
import platform.posix.stdout

/**
 * Writes [message] and a line break to the standard error stream and flushes it, for warnings
 * that should not mix with a program's normal output on standard output.
 */
@KlyphPlatformApi
public fun printError(message: String) {
    fputs(message + "\n", stderr)
    fflush(stderr)
}

/**
 * Writes [message] and a line break to the standard output stream and flushes it, so a tool
 * reading the program's output sees the line at once rather than when the program ends.
 */
internal fun printLine(message: String) {
    fputs(message + "\n", stdout)
    fflush(stdout)
}
