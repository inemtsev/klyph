package klyph.platform

import platform.posix.fflush
import platform.posix.fputs
import platform.posix.stderr
import platform.posix.stdout

internal actual fun platformPrintError(message: String) {
    fputs(message + "\n", stderr)
    fflush(stderr)
}

internal actual fun platformPrintLine(message: String) {
    fputs(message + "\n", stdout)
    fflush(stdout)
}
