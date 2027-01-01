package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AudioSamplesTest {
    @Test
    fun toFloatArrayCopiesInterleavedSamples() {
        val source = floatArrayOf(0.1f, -0.1f, 0.5f, -0.5f)
        val samples = AudioSamples(source, channels = 2, sampleRate = 48000)
        val copy = samples.toFloatArray()
        assertEquals(source.toList(), copy.toList())
        copy[0] = 9f
        assertEquals(0.1f, samples[0, 0])
        assertEquals(0.1f, samples.toFloatArray()[0])
    }

    @Test
    fun constructorCopiesAndValidates() {
        val source = floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f)
        val samples = AudioSamples(source, channels = 2, sampleRate = 48000)
        source[0] = 9f
        assertEquals(0.1f, samples[0, 0])
        assertEquals(0.4f, samples[1, 1])
        assertEquals(2, samples.frameCount)
        assertFailsWith<IllegalArgumentException> { AudioSamples(FloatArray(3), channels = 2, sampleRate = 48000) }
        assertFailsWith<IllegalArgumentException> { AudioSamples(FloatArray(3), channels = 3, sampleRate = 48000) }
        assertFailsWith<IllegalArgumentException> { AudioSamples(FloatArray(3), channels = 1, sampleRate = 0) }
    }

    @Test
    fun getThrowsOutOfBounds() {
        val samples = AudioSamples(FloatArray(4), channels = 2, sampleRate = 48000)
        assertFailsWith<IndexOutOfBoundsException> { samples[2, 0] }
        assertFailsWith<IndexOutOfBoundsException> { samples[-1, 0] }
        val e = assertFailsWith<IndexOutOfBoundsException> { samples[0, 2] }
        assertEquals("Sample at frame 0, channel 2 is out of bounds for 2 frames of 2 channels.", e.message)
    }

    @Test
    fun decodeRefusesEmptyData() {
        val e = assertFailsWith<AudioException> { AudioSamples.decode(byteArrayOf()) }
        assertEquals("Audio data could not be decoded: data is empty.", e.message)
        assertNull(AudioSamples.decodeOrNull(byteArrayOf()))
    }

    @Test
    fun decodeRefusesAnUnknownHeader() {
        val garbage = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
        val e = assertFailsWith<AudioException> { AudioSamples.decode(garbage) }
        assertEquals("Audio data could not be decoded: it is neither a WAV nor an Ogg Vorbis file.", e.message)
        assertNull(AudioSamples.decodeOrNull(garbage))
        // Too short to hold a header.
        assertNull(AudioSamples.decodeOrNull(byteArrayOf(1)))
    }

    @Test
    fun toStringShowsFormat() {
        assertEquals("AudioSamples(1 ch, 44100 Hz, 3 frames)", AudioSamples(FloatArray(3), 1, 44100).toString())
    }
}
