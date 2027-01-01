package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SdlTest {
    @Test
    fun negativeDelayThrows() {
        val e = assertFailsWith<IllegalArgumentException> { Sdl.delay(-1) }
        assertEquals("Delay -1 ms is negative.", e.message)
    }
}
