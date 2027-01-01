package klyph.platform

import kotlin.test.Test
import kotlin.test.assertFailsWith

class AudioDeviceTest {
    @Test
    fun rejectsInvalidArguments() {
        val silence = AudioRenderer { output, frames -> output.fill(0f, 0, frames * 2) }
        assertFailsWith<IllegalArgumentException> { AudioDevice.openOrNull(0, 512, renderer = silence) }
        assertFailsWith<IllegalArgumentException> { AudioDevice.openOrNull(48000, 0, renderer = silence) }
        assertFailsWith<IllegalArgumentException> { AudioDevice.openOrNull(48000, 1_000_000, renderer = silence) }
    }
}
