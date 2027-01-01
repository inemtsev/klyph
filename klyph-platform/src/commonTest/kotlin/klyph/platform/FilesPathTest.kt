package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The tests of [Files] that finish before any native call; those that touch the disk are in `FilesTest`. */
class FilesPathTest {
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
    fun userDirectoryOfAnEmptyNameThrows() {
        val e = assertFailsWith<IllegalArgumentException> { Files.userDirectoryOf("") }
        assertEquals("User directory name is empty.", e.message)
    }
}
