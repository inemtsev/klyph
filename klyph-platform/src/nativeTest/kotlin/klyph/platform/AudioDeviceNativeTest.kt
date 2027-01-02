package klyph.platform

import sdl3.SDL_GetHint
import sdl3.SDL_HINT_AUDIO_CATEGORY
import sdl3.SDL_ResetHint
import kotlinx.cinterop.toKString
import kotlin.experimental.ExperimentalNativeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The tests of the category, a hint of SDL's that only the native build sets and that only cinterop can read back. */
@OptIn(ExperimentalNativeApi::class)
class AudioDeviceNativeTest {
    @Test
    fun categoryHintIsSetOnlyOnIos() {
        assertEquals("ambient", audioCategoryHintOrNull(AudioCategory.AMBIENT, OsFamily.IOS))
        assertEquals("playback", audioCategoryHintOrNull(AudioCategory.PLAYBACK, OsFamily.IOS))
        for (desktop in listOf(OsFamily.MACOSX, OsFamily.LINUX, OsFamily.WINDOWS)) {
            for (category in AudioCategory.entries) {
                assertNull(audioCategoryHintOrNull(category, desktop), "$category on $desktop")
            }
        }
    }

    @Test
    fun opensWithTheAmbientCategoryByDefault() = withDummyAudio {
        SDL_ResetHint(SDL_HINT_AUDIO_CATEGORY)
        try {
            val silence = AudioRenderer { output, frames -> output.fill(0f, 0, frames * 2) }
            assertNotNull(AudioDevice.openOrNull(sampleRate = 48000, bufferFrames = 512, renderer = silence)).close()
            // "ambient" on iOS; a desktop build leaves SDL's hints as they were.
            val hint = SDL_GetHint(SDL_HINT_AUDIO_CATEGORY)?.toKString()
            assertEquals(audioCategoryHintOrNull(AudioCategory.AMBIENT, Platform.osFamily), hint)
        } finally {
            // The hint is SDL's global state: the tests after this one start without it.
            SDL_ResetHint(SDL_HINT_AUDIO_CATEGORY)
        }
    }

    @Test
    fun opensWithTheCategoryAskedFor() = withDummyAudio {
        SDL_ResetHint(SDL_HINT_AUDIO_CATEGORY)
        try {
            val silence = AudioRenderer { output, frames -> output.fill(0f, 0, frames * 2) }
            val device = AudioDevice.openOrNull(
                sampleRate = 48000,
                bufferFrames = 512,
                category = AudioCategory.PLAYBACK,
                renderer = silence,
            )
            assertNotNull(device).close()
            val hint = SDL_GetHint(SDL_HINT_AUDIO_CATEGORY)?.toKString()
            assertEquals(audioCategoryHintOrNull(AudioCategory.PLAYBACK, Platform.osFamily), hint)
        } finally {
            SDL_ResetHint(SDL_HINT_AUDIO_CATEGORY)
        }
    }
}
