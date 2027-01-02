package klyph.platform

import java.io.PrintStream

// Through the JVM's own streams, which on Android reach logcat; C's stdout and stderr do not.
internal actual fun platformPrintError(message: String) {
    writeLine(System.err, message)
}

internal actual fun platformPrintLine(message: String) {
    writeLine(System.out, message)
}

/** Writes [message] and a newline to [stream] as UTF-8, whatever the stream's own encoding is, and flushes. */
private fun writeLine(stream: PrintStream, message: String) {
    val bytes = "$message\n".encodeToByteArray()
    stream.write(bytes, 0, bytes.size)
    stream.flush()
}
