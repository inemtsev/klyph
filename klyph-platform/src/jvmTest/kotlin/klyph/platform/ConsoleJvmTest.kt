package klyph.platform

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals

class ConsoleJvmTest {
    @Test
    fun linesAreWrittenAsUtf8ToTheirStream() {
        val out = ByteArrayOutputStream()
        val errors = ByteArrayOutputStream()
        val formerOut = System.out
        val formerErrors = System.err
        try {
            // Streams of another encoding, which the lines must not go through.
            System.setOut(PrintStream(out, false, "US-ASCII"))
            System.setErr(PrintStream(errors, false, "US-ASCII"))
            platformPrintLine("héllo 🎮")
            platformPrintError("wrong: ü")
        } finally {
            System.setOut(formerOut)
            System.setErr(formerErrors)
        }
        assertEquals("héllo 🎮\n", out.toByteArray().decodeToString())
        assertEquals("wrong: ü\n", errors.toByteArray().decodeToString())
    }
}
