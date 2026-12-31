package klyph.platform

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesTest {
    private val fileName = "klyph-files-test.txt"
    private val content = "héllo, klyph\n".encodeToByteArray()

    @AfterTest
    fun removeTestFile() {
        Files.delete(fileName)
    }

    @Test
    fun basePathEndsWithSeparator() {
        val last = Files.basePath.last()
        assertTrue(last == '/' || last == '\\', Files.basePath)
    }

    @Test
    fun isAbsoluteAcceptsRootsAndDrivesOnly() {
        assertTrue(Files.isAbsolute("/games/level.tmj"))
        assertTrue(Files.isAbsolute("\\games\\level.tmj"))
        assertTrue(Files.isAbsolute("C:/games/level.tmj"))
        assertFalse(Files.isAbsolute("levels/level.tmj"))
        assertFalse(Files.isAbsolute("1:/level.tmj"))
        assertFalse(Files.isAbsolute(""))
    }

    @Test
    fun readBytesOrNullReturnsNullForMissingFile() {
        assertNull(Files.readBytesOrNull("does-not-exist.bin"))
    }

    @Test
    fun readBytesThrowsForMissingFile() {
        val e = assertFailsWith<FileException> { Files.readBytes("does-not-exist.bin") }
        val message = e.message.orEmpty()
        assertTrue(message.startsWith("File '" + Files.basePath + "does-not-exist.bin' could not be read: "), message)
        assertTrue(message.endsWith("."), message)
    }

    @Test
    fun readTextOrNullReturnsNullForMissingFile() {
        assertNull(Files.readTextOrNull("does-not-exist.txt"))
    }

    @Test
    fun readTextThrowsForMissingFile() {
        assertFailsWith<FileException> { Files.readText("does-not-exist.txt") }
    }

    @Test
    fun readsFileRelativeToBasePath() {
        writeTestFile()
        assertContentEquals(content, Files.readBytes(fileName))
        assertContentEquals(content, Files.readBytesOrNull(fileName))
        assertEquals("héllo, klyph\n", Files.readText(fileName))
        assertEquals("héllo, klyph\n", Files.readTextOrNull(fileName))
    }

    @Test
    fun readsFileByAbsolutePath() {
        writeTestFile()
        assertContentEquals(content, Files.readBytes(Files.basePath + fileName))
    }

    @Test
    fun writeBytesCreatesAndReplacesFile() {
        Files.writeBytes(fileName, "old contents that are longer".encodeToByteArray())
        Files.writeBytes(fileName, content)
        assertContentEquals(content, Files.readBytes(fileName))
        Files.writeBytes(Files.basePath + fileName, byteArrayOf())
        assertContentEquals(byteArrayOf(), Files.readBytes(fileName))
    }

    @Test
    fun writeBytesCreatesMissingDirectories() {
        val outer = Files.basePath + "klyph-files-test-dir"
        val inner = "$outer/nested"
        try {
            Files.writeBytes("klyph-files-test-dir/nested/file.bin", content)
            assertContentEquals(content, Files.readBytes("klyph-files-test-dir/nested/file.bin"))
        } finally {
            Files.delete("$inner/file.bin")
            Files.delete(inner)
            Files.delete(outer)
        }
    }

    @Test
    fun writeBytesThrowsWhenParentIsAFile() {
        writeTestFile()
        val e = assertFailsWith<FileException> { Files.writeBytes("$fileName/file.bin", content) }
        val message = e.message.orEmpty()
        assertTrue(message.startsWith("File '" + Files.basePath + fileName + "/file.bin' could not be written: "), message)
        assertTrue(message.endsWith("."), message)
    }

    @Test
    fun writeTextRoundTripsThroughReadText() {
        Files.writeText(fileName, "héllo, klyph\n")
        assertEquals("héllo, klyph\n", Files.readText(fileName))
        assertContentEquals(content, Files.readBytes(fileName))
    }

    @Test
    fun deleteReportsWhetherThereWasAFile() {
        writeTestFile()
        assertTrue(Files.delete(fileName))
        assertNull(Files.readBytesOrNull(fileName))
        assertFalse(Files.delete(fileName))
    }

    @Test
    fun moveReplacesTheDestinationAndRemovesTheSource() {
        val destination = "klyph-files-test-moved.txt"
        try {
            writeTestFile()
            Files.writeText(destination, "old")
            Files.move(path = fileName, destination = destination)
            assertContentEquals(content, Files.readBytes(destination))
            assertNull(Files.readBytesOrNull(fileName))
            Files.move(path = destination, destination = fileName)
            assertContentEquals(content, Files.readBytes(fileName))
            assertNull(Files.readBytesOrNull(destination))
        } finally {
            Files.delete(destination)
        }
    }

    @Test
    fun moveThrowsForMissingSource() {
        assertFailsWith<FileException> { Files.move(path = "does-not-exist.bin", destination = fileName) }
    }

    @Test
    fun userDirectoryOfGivesADirectoryNamedAfterTheGame() {
        val name = "klyph-platform-test"
        val path = Files.userDirectoryOf(name)
        try {
            assertTrue(path.endsWith("/") || path.endsWith("\\"), path)
            assertTrue(name in path, path)
        } finally {
            Files.delete(path)
        }
        assertFailsWith<IllegalArgumentException> { Files.userDirectoryOf("") }
    }

    /** Writes [content] under the base path, by its absolute path. */
    private fun writeTestFile() {
        Files.writeBytes(Files.basePath + fileName, content)
    }
}
