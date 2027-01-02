package klyph.platform

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The tests of [AudioDevice] that open one, on SDL's dummy driver. */
@OptIn(ExperimentalAtomicApi::class)
class AudioPlaybackTest {
    @Test
    fun rendersOnTheAudioThread() = withDummyAudio {
        val calls = AtomicInt(0)
        val device = AudioDevice.openOrNull(sampleRate = 48000, bufferFrames = 512) { output, frames ->
            for (i in 0..<frames * 2) output[i] = 0.25f
            calls.incrementAndFetch()
        }
        assertNotNull(device, "The dummy driver should always open.")
        device.use {
            assertEquals(48000, it.sampleRate)
            assertEquals(512, it.bufferFrames)
            assertTrue(!it.isPaused)
            waitFor { calls.load() > 0 }
            assertTrue(calls.load() > 0, "The renderer was never called.")
            assertNull(it.failureOrNull())
            it.pause()
            assertTrue(it.isPaused)
            it.resume()
            assertTrue(!it.isPaused)
        }
        assertTrue(device.isPaused)
        assertFailsWith<IllegalStateException> { device.resume() }
        device.close()
    }

    @Test
    fun keepsTheFirstRendererFailure() = withDummyAudio {
        val calls = AtomicInt(0)
        val device = AudioDevice.open(sampleRate = 44100, bufferFrames = 256) { _, _ ->
            throw IllegalStateException("Renderer failure ${calls.incrementAndFetch()}.")
        }
        device.use {
            waitFor { it.failureOrNull() != null }
            assertEquals("Renderer failure 1.", it.failureOrNull()?.message)
            // After a failure the renderer is not called again.
            Sdl.delay(50)
            assertEquals(1, calls.load())
        }
    }

    @Test
    fun absurdRateDoesNotCrash() = withDummyAudio {
        val silence = AudioRenderer { output, frames -> output.fill(0f, 0, frames * 2) }
        AudioDevice.openOrNull(Int.MAX_VALUE, 1, renderer = silence)?.close()
        AudioDevice.openOrNull(1, 65536, renderer = silence)?.close()
    }

    @Test
    fun returnsNullWithoutTheAudioSubsystem() {
        val silence = AudioRenderer { output, frames -> output.fill(0f, 0, frames * 2) }
        assertNull(AudioDevice.openOrNull(48000, 512, renderer = silence))
        val e = assertFailsWith<SdlException> { AudioDevice.open(48000, 512, renderer = silence) }
        assertTrue(e.message.orEmpty().startsWith("SDL_OpenAudioDeviceStream failed: "), e.message)
    }

    @Test
    fun playsPausesAndClosesTenTimes() = withDummyAudio {
        repeat(10) { round ->
            val calls = AtomicInt(0)
            val device = AudioDevice.open(sampleRate = 48000, bufferFrames = 512) { output, frames ->
                output.fill(0f, 0, frames * 2)
                calls.incrementAndFetch()
            }
            // About 300 ms, a block being 10.7 ms.
            waitFor { calls.load() >= 28 }
            assertTrue(calls.load() >= 28, "Round $round played ${calls.load()} blocks.")
            device.pause()
            val paused = calls.load()
            Sdl.delay(30)
            assertEquals(paused, calls.load(), "Round $round played on after the pause.")
            device.resume()
            waitFor { calls.load() > paused }
            assertTrue(calls.load() > paused, "Round $round did not play on after the resume.")
            assertNull(device.failureOrNull())
            device.close()
            val closed = calls.load()
            Sdl.delay(30)
            assertEquals(closed, calls.load(), "Round $round played on after the close.")
        }
    }

    @Test
    fun closeWaitsForTheRendererThatIsRunning() = withDummyAudio {
        var caught = 0
        repeat(CLOSE_ROUNDS) { round ->
            val entered = AtomicInt(0)
            val left = AtomicInt(0)
            val device = AudioDevice.open(sampleRate = 48000, bufferFrames = 64) { output, frames ->
                entered.incrementAndFetch()
                Sdl.delay(2)
                output.fill(0f, 0, frames * 2)
                left.incrementAndFetch()
            }
            // Closed during the first, second or third block, most often while the renderer sleeps.
            waitFor(pollMillis = 0) { entered.load() > round % 3 }
            if (left.load() < entered.load()) caught++
            device.close()
            val calls = entered.load()
            assertEquals(calls, left.load(), "Round $round was closed under a running renderer.")
            Sdl.delay(3)
            assertEquals(calls, entered.load(), "Round $round rendered after the close.")
        }
        println("AudioPlaybackTest: closed during a render in $caught of $CLOSE_ROUNDS rounds.")
        assertTrue(caught > 0, "No round was closed during a render.")
    }

    /** Asks for [condition] every [pollMillis] for up to about two seconds. */
    private inline fun waitFor(pollMillis: Int = 10, condition: () -> Boolean) {
        val start = TimeSource.Monotonic.markNow()
        while (!condition() && start.elapsedNow() < 2.seconds) Sdl.delay(pollMillis)
    }

    private companion object {
        const val CLOSE_ROUNDS = 200
    }
}
