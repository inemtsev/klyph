package klyph.audio

import klyph.platform.AudioCategory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class AudioConfigTest {
    @Test
    fun silentModeMutesTheGameByDefault() {
        assertEquals(AudioCategory.AMBIENT, AudioConfig().category)
    }

    @Test
    fun categoryCountsInEquality() {
        val playback = AudioConfig(category = AudioCategory.PLAYBACK)
        assertNotEquals(AudioConfig(), playback)
        assertEquals(AudioConfig(category = AudioCategory.PLAYBACK), playback)
        assertEquals(AudioConfig(category = AudioCategory.PLAYBACK).hashCode(), playback.hashCode())
        assertEquals(
            "AudioConfig(output=DEVICE, maxVoices=32, sampleRate=48000, bufferFrames=1024, category=PLAYBACK)",
            playback.toString(),
        )
    }
}
