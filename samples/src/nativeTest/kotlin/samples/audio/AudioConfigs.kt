package samples.audio

import klyph.audio.AudioConfig
import klyph.platform.AudioCategory
import samples.Sample
import samples.assertPrints
import kotlin.test.assertFailsWith

class AudioConfigs {
    @Sample
    fun audioConfig() {
        val config = AudioConfig(maxVoices = 64)
        assertPrints(config.maxVoices, "64")
        assertPrints(config.sampleRate, "48000")
        // On an iPhone, Silent mode mutes the game unless it asks for PLAYBACK.
        assertPrints(config.category, "AMBIENT")
        assertPrints(config, "AudioConfig(output=DEVICE, maxVoices=64, sampleRate=48000, bufferFrames=1024, category=AMBIENT)")
        assertPrints(AudioConfig(category = AudioCategory.PLAYBACK).category, "PLAYBACK")
        assertFailsWith<IllegalArgumentException> { AudioConfig(maxVoices = 0) }
    }
}
