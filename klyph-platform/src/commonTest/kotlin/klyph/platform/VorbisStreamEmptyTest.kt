package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The tests of [VorbisStream] on empty data, which it refuses before any native call; the others are in `VorbisStreamTest`. */
class VorbisStreamEmptyTest {
    @Test
    fun openRefusesEmptyData() {
        val e = assertFailsWith<AudioException> { VorbisStream.open(byteArrayOf()) }
        assertEquals("Vorbis data could not be opened: data is empty.", e.message)
        assertNull(VorbisStream.openOrNull(byteArrayOf()))
    }

    @Test
    fun probeReportsEmptyData() {
        val reason = VorbisStream.probe(byteArrayOf(), onValid = { _, _, _ -> "valid" }, onInvalid = { it })
        assertEquals("data is empty", reason)
    }
}
