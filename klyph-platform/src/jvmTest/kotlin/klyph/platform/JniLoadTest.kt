package klyph.platform

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The parts of the JNI layer that need no native library. */
class JniLoadTest {
    @Test
    fun aMissingLibrarySaysWhatToDo() {
        val cause = UnsatisfiedLinkError("no klyphjni in java.library.path")
        val asked = mutableListOf<String>()
        val failure = assertFailsWith<UnsatisfiedLinkError> {
            loadJniLibrary { name ->
                asked += name
                throw cause
            }
        }
        assertEquals(listOf("klyphjni"), asked)
        assertSame(cause, failure.cause)
        val message = failure.message.orEmpty()
        assertTrue("no klyphjni in java.library.path" in message, message)
        assertTrue("libklyphjni.so and libSDL3.so" in message, message)
        assertTrue(":klyph-platform:compileJniHost" in message, message)
    }

    @Test
    fun textGoesToCAsUtf8EndedByAZero() {
        assertContentEquals(byteArrayOf(0), cString(""))
        assertContentEquals(byteArrayOf(0x61, 0xC3.toByte(), 0xA9.toByte(), 0), cString("aé"))
        // One character outside the 16 bits of a Char: four bytes, not the two triples of JNI's "modified" UTF-8.
        assertContentEquals(byteArrayOf(0xF0.toByte(), 0x9F.toByte(), 0x8E.toByte(), 0xAE.toByte(), 0), cString("🎮"))
    }
}
