package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class SamplerAddressTest {
    @Test
    fun toStringIsTheName() {
        assertEquals(listOf("CLAMP", "REPEAT"), SamplerAddress.entries.map { it.toString() })
    }
}
