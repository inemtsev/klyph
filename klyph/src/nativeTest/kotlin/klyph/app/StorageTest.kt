package klyph.app

import klyph.platform.FileException
import klyph.platform.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StorageTest {
    private val storage = Storage("klyph-storage-test/")

    private val refused = listOf(
        "", "/abs.txt", "C:/abs.txt", "a\\b.txt", "../up.txt", "a/../b.txt", "./a.txt", "a//b.txt", "a/", "save.tmp",
    )

    @AfterTest
    fun clean() {
        val root = storage.root
        for (file in listOf("a.txt", "b.bin", "empty.bin", "slots/1.json", "slots/1.json.tmp", "a.txt.tmp")) {
            Files.delete(root + file)
        }
        Files.delete(root + "slots")
        Files.delete(root)
    }

    @Test
    fun textRoundTrips() {
        storage.writeText("a.txt", "héllo\n")
        assertEquals("héllo\n", storage.readText("a.txt"))
        assertEquals("héllo\n", storage.readTextOrNull("a.txt"))
    }

    @Test
    fun bytesRoundTrip() {
        storage.writeBytes("b.bin", byteArrayOf(0, 1, -1, 127))
        assertContentEquals(byteArrayOf(0, 1, -1, 127), storage.readBytes("b.bin"))
        assertContentEquals(byteArrayOf(0, 1, -1, 127), storage.readBytesOrNull("b.bin"))
        storage.writeBytes("empty.bin", byteArrayOf())
        assertContentEquals(byteArrayOf(), storage.readBytes("empty.bin"))
    }

    @Test
    fun fileInSubfolderRoundTrips() {
        storage.writeText("slots/1.json", "{}")
        assertEquals("{}", storage.readText("slots/1.json"))
    }

    @Test
    fun missingFileReadsAsNullOrThrows() {
        assertNull(storage.readTextOrNull("a.txt"))
        assertNull(storage.readBytesOrNull("b.bin"))
        assertFailsWith<FileException> { storage.readText("a.txt") }
        assertFailsWith<FileException> { storage.readBytes("b.bin") }
    }

    @Test
    fun secondWriteReplacesTheFirstAndLeavesNoTemporaryFile() {
        storage.writeText("a.txt", "a much longer first text")
        storage.writeText("a.txt", "second")
        assertEquals("second", storage.readText("a.txt"))
        assertNull(Files.readBytesOrNull(storage.root + "a.txt.tmp"))
    }

    @Test
    fun deleteReturnsTrueThenFalse() {
        storage.writeText("a.txt", "x")
        assertTrue(storage.delete("a.txt"))
        assertFalse(storage.delete("a.txt"))
        assertNull(storage.readTextOrNull("a.txt"))
    }

    @Test
    fun refusedPathsThrowFromEveryCall() {
        for (path in refused) {
            assertFailsWith<IllegalArgumentException>("'$path' readText") { storage.readText(path) }
            assertFailsWith<IllegalArgumentException>("'$path' readTextOrNull") { storage.readTextOrNull(path) }
            assertFailsWith<IllegalArgumentException>("'$path' readBytes") { storage.readBytes(path) }
            assertFailsWith<IllegalArgumentException>("'$path' readBytesOrNull") { storage.readBytesOrNull(path) }
            assertFailsWith<IllegalArgumentException>("'$path' writeText") { storage.writeText(path, "x") }
            assertFailsWith<IllegalArgumentException>("'$path' writeBytes") { storage.writeBytes(path, byteArrayOf()) }
            assertFailsWith<IllegalArgumentException>("'$path' delete") { storage.delete(path) }
        }
    }

    @Test
    fun isStoragePathAcceptsRelativeNames() {
        for (path in listOf("a.txt", "slots/1.json", "a/b/c", ".hidden", "a.tmp.txt")) {
            assertTrue(isStoragePath(path), path)
        }
        for (path in refused) {
            assertFalse(isStoragePath(path), "'$path'")
        }
    }

    @Test
    fun isStorageNameRefusesWhatAFolderCannotBe() {
        for (name in listOf("Squish", "My Game", "Topple_ The Game", "ünï", "a.b")) {
            assertTrue(isStorageName(name), name)
        }
        for (name in listOf("", "a/b", "a\\b", "a:b", "a*b", "a?b", "a\"b", "a<b", "a>b", "a|b", " x", "x ", "x.", "a\nb", "a\tb")) {
            assertFalse(isStorageName(name), "'$name'")
        }
    }

    @Test
    fun storageNameOfMakesAFolderNameOfATitle() {
        val cases = mapOf(
            "Squish" to "Squish",
            "Topple: The Game" to "Topple_ The Game",
            "  Roller.. " to "Roller",
            "???" to "___",
            "" to "klyph",
            "..." to "klyph",
            "Кубики 🎲" to "Кубики 🎲",
        )
        for ((title, name) in cases) {
            assertEquals(name, storageNameOf(title), "'$title'")
            assertTrue(isStorageName(storageNameOf(title)), "'$title'")
        }
    }

    @Test
    fun rootIsNeverEmptyAndEndsWithASeparator() {
        assertFailsWith<IllegalArgumentException> { Storage("") }
        assertEquals("some-folder/", Storage("some-folder").root)
        assertEquals("some-folder/", Storage("some-folder/").root)
        assertEquals("some-folder\\", Storage("some-folder\\").root)
    }

    @Test
    fun toStringNamesTheRootOnceKnown() {
        assertEquals("Storage(root=klyph-storage-test/)", storage.toString())
        // Not read or written: that would find the real user directory.
        assertEquals("Storage(not used yet)", storageOf(AppConfig(title = "x")).toString())
    }

    @Test
    fun storageOfUsesTheConfiguredRoot() {
        assertEquals("some-folder/", storageOf(AppConfig(storageRoot = "some-folder")).root)
    }
}
