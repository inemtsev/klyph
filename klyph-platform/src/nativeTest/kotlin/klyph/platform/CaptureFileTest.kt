package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CaptureFileTest {
    private val saves = "/var/mobile/Containers/Data/Application/0000/Library/Application Support/game/"

    @Test
    fun withoutACaptureDirectoryNothingIsAnnounced() {
        val file = captureFileOf("shot.png", directory = null)
        assertEquals("shot.png", file.path)
        assertNull(file.requested)
    }

    @Test
    fun aRelativePathGoesUnderTheCaptureDirectoryAndIsAnnounced() {
        val file = captureFileOf("shots/a.png") { saves }
        assertEquals(saves + "shots/a.png", file.path)
        assertEquals("shots/a.png", file.requested)
    }

    @Test
    fun anAbsolutePathStaysAsItIsAndIsNotAnnounced() {
        var asked = false
        val file = captureFileOf("/tmp/a.png") {
            asked = true
            saves
        }
        assertEquals("/tmp/a.png", file.path)
        assertNull(file.requested)
        assertFalse(asked, "The capture directory was asked for an absolute path.")
    }

    @Test
    fun aDirectoryThatCannotBeFoundThrows() {
        assertFailsWith<FileException> { captureFileOf("a.png") { throw FileException("No folder.") } }
    }

    @Test
    fun onlyAnnouncedFilesThatWerePrintedAreAnnounced() {
        val written = mutableListOf<String>()
        val lines = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val files = listOf(
            CaptureFile("plain.png", requested = null),
            CaptureFile(saves + "broken.png", requested = "broken.png"),
            CaptureFile(saves + "shots/a.png", requested = "shots/a.png"),
        )
        writeCaptureFiles(
            png = byteArrayOf(1, 2, 3),
            files = files,
            write = { path, _ ->
                if (path.endsWith("broken.png")) throw FileException("Disk full.")
                written += path
            },
            announce = { lines += it },
            error = { errors += it },
        )
        assertEquals(listOf("plain.png", saves + "shots/a.png"), written)
        assertEquals(listOf("klyph: frame capture shots/a.png saved to ${saves}shots/a.png"), lines)
        assertEquals(listOf("klyph: frame capture failed: Disk full."), errors)
    }
}
