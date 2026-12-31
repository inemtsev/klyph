package klyph.platform

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What the JNI crossing itself could get wrong, and `FilesTest`, which runs on every target, cannot see. */
class FilesJvmTest {
    // Two bytes, three bytes and, for the last, four bytes of UTF-8, which two Chars of a String make.
    private val name = "klyph-jni-ünïcode-日本-🎮"
    private val folder = Files.basePath + name
    private val path = "$folder/$name.txt"
    private val moved = "$folder/moved-$name.txt"

    @AfterTest
    fun removeTestFiles() {
        Files.delete(path)
        Files.delete(moved)
        Files.delete(folder)
    }

    @Test
    fun aNonAsciiNameReachesTheDiskAsItIs() {
        val content = "content".encodeToByteArray()
        Files.writeBytes(path, content)
        // Java's own view of the disk: a round trip alone would pass with the name mangled both ways.
        assertEquals(listOf("$name.txt"), assertNotNull(File(folder).list()).toList())
        assertContentEquals(content, Files.readBytes(path))
        Files.move(path = path, destination = moved)
        assertContentEquals(content, File(moved).readBytes())
        assertTrue(Files.delete(moved))
    }

    @Test
    fun aMissingFilesErrorIsSdlsAndKeepsTheName() {
        val failure = assertFailsWith<FileException> { Files.readBytes(path) }
        val message = failure.message.orEmpty()
        val start = "File '$path' could not be read: "
        assertTrue(message.startsWith(start), message)
        // SDL names the path it could not open, so its text crossed back from C unharmed.
        assertTrue(name in message.removePrefix(start), message)
    }

    @Test
    fun sdlGivesABasePathThatEndsWithASeparator() {
        // The tests run with klyph.basePath set, so Files.basePath never asks SDL here.
        val path = assertNotNull(Jni.getBasePath()).decodeToString()
        assertTrue(path.endsWith(File.separatorChar), path)
    }
}
