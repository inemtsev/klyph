package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class ScancodeTest {
    private val punctuation = listOf(
        Scancode.MINUS, Scancode.EQUALS, Scancode.LEFT_BRACKET, Scancode.RIGHT_BRACKET, Scancode.BACKSLASH,
        Scancode.SEMICOLON, Scancode.APOSTROPHE, Scancode.GRAVE, Scancode.COMMA, Scancode.PERIOD, Scancode.SLASH,
    )

    @Test
    fun theElevenPunctuationKeysAreDistinct() {
        assertEquals(11, punctuation.size)
        assertEquals(11, punctuation.map { it.code }.toSet().size)
    }

    @Test
    fun punctuationKeysHaveSdlsUsbHidValues() {
        assertEquals(56u, Scancode.SLASH.code)
        assertEquals(54u, Scancode.COMMA.code)
        assertEquals(55u, Scancode.PERIOD.code)
        assertEquals(45u, Scancode.MINUS.code)
    }
}
