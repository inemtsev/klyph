package klyph.platform

/**
 * Writes [message] and a line break to the standard error stream and flushes it, for warnings
 * that should not mix with a program's normal output on standard output.
 */
@KlyphPlatformApi
public fun printError(message: String) {
    platformPrintError(message)
}

/**
 * Writes [message] and a line break to the standard output stream and flushes it, so a tool
 * reading the program's output sees the line at once rather than when the program ends.
 */
internal fun printLine(message: String) {
    platformPrintLine(message)
}

/** Does the native work of [printError]. */
internal expect fun platformPrintError(message: String)

/** Does the native work of [printLine]. */
internal expect fun platformPrintLine(message: String)
