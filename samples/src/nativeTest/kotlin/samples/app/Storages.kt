package samples.app

import klyph.app.Storage
import klyph.platform.FileException
import samples.Sample
import samples.assertPrints
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Storages {
    @Sample
    fun storage() {
        val storage = Storage("sample-storage/")
        // On the first run there is no file yet, so the best score starts at zero.
        val first = storage.readTextOrNull("best.txt")?.toIntOrNull() ?: 0
        assertPrints(first, "0")
        storage.writeText("best.txt", "4200")
        assertPrints(storage.readText("best.txt"), "4200")
        // A path that leaves the game's folder is refused.
        assertFailsWith<IllegalArgumentException> { storage.writeText("../best.txt", "1") }
        storage.delete("best.txt")
    }

    @Sample
    fun readText() {
        val storage = Storage("sample-storage-text/")
        storage.writeText("slots/1.json", """{"level":3}""")
        assertPrints(storage.readText("slots/1.json"), """{"level":3}""")
        assertFailsWith<FileException> { storage.readText("slots/2.json") }
        storage.delete("slots/1.json")
    }

    @Sample
    fun readTextOrNull() {
        val storage = Storage("sample-storage-text-or-null/")
        assertPrints(storage.readTextOrNull("settings.txt"), "null")
        storage.writeText("settings.txt", "volume=7")
        assertPrints(storage.readTextOrNull("settings.txt"), "volume=7")
        storage.delete("settings.txt")
    }

    @Sample
    fun readBytes() {
        val storage = Storage("sample-storage-bytes/")
        assertPrints(storage.readBytesOrNull("replay.bin"), "null")
        storage.writeBytes("replay.bin", byteArrayOf(1, 2, 3))
        assertPrints(storage.readBytes("replay.bin").toList(), "[1, 2, 3]")
        assertPrints(storage.readBytesOrNull("replay.bin")?.toList(), "[1, 2, 3]")
        storage.delete("replay.bin")
    }

    @Sample
    fun delete() {
        val storage = Storage("sample-storage-delete/")
        storage.writeText("progress.json", "{}")
        assertTrue(storage.delete("progress.json"))
        assertFalse(storage.delete("progress.json"))
    }
}
