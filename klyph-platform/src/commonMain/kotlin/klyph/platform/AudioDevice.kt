package klyph.platform

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * Produces audio for an [AudioDevice]. klyph's mixer implements it.
 *
 * [render] runs on SDL's audio thread, not the thread that opened the device. It must not
 * allocate, block or wait on the main thread: a late buffer is heard as a click.
 */
@KlyphPlatformApi
public fun interface AudioRenderer {
    /**
     * Writes [frames] frames of stereo audio into the start of [output], interleaved left then
     * right, so `frames * 2` values in all. Every one of those values must be written; silence is
     * 0. [output] is reused between calls and holds at least [AudioDevice.bufferFrames] frames.
     */
    public fun render(output: FloatArray, frames: Int)
}

/**
 * How a game's sound gets along with the rest of an iPhone or iPad: whether Silent mode mutes it,
 * and what happens to music the player already had playing from another app.
 *
 * Silent mode is the phone's setting for staying quiet, turned on with the side switch, the Action
 * button or Control Center. The names are the ones iOS itself uses for these settings. A desktop
 * has neither, so there the value changes nothing.
 */
public enum class AudioCategory {
    /**
     * Silent mode mutes the game, and music the player already had on keeps playing under the
     * game's sound. The default, and right for most games: the game behaves like the phone's
     * other sounds and never stops the player's own music.
     */
    AMBIENT,

    /**
     * The game is heard even in Silent mode, for a game whose sound is part of play, such as a
     * rhythm game. Music the player already had on keeps playing, turned down for as long as the
     * game runs.
     */
    PLAYBACK,
}

/**
 * The default playback device, fed with 32-bit float stereo frames at [sampleRate] by an
 * [AudioRenderer]. SDL converts to whatever the hardware wants and follows changes of the default
 * device by itself.
 *
 * On an iPhone or iPad SDL also handles the system taking the sound away, for a call, an alarm or
 * Siri: it stops asking for frames, so the renderer is not called and nothing in it runs ahead,
 * and it starts asking again when the interruption ends, or at the latest when the app is back in
 * front, since iOS does not always say when one ends. The renderer then carries on from where it
 * stopped. When headphones are plugged in or out, or a Bluetooth speaker comes or goes, the system
 * moves the sound to the new output and the renderer keeps being called. [isPaused] knows nothing
 * of either.
 *
 * Open one with [AudioDevice.open] after [Sdl.init] with [Subsystem.AUDIO]; it starts playing at
 * once. [close] it before [Sdl.quit].
 *
 * Threading: the renderer runs on SDL's audio thread. An exception it throws is caught there,
 * kept for [failureOrNull], and the device plays silence from then on, so a broken renderer
 * cannot crash the process. Every other function belongs to the thread that opened the device.
 *
 * Has no sample because it needs an audio device.
 */
@KlyphPlatformApi
@OptIn(ExperimentalAtomicApi::class)
public class AudioDevice private constructor(
    private val address: Long,
    private val callbackState: Long,
    private val failure: AtomicReference<Throwable?>,
    /** Returns the frame rate the renderer produces at. SDL resamples it to the device's own rate. */
    public val sampleRate: Int,
    /** Returns the largest number of frames the renderer is asked for in one call. */
    public val bufferFrames: Int,
) : AutoCloseable {
    private var isClosed = false

    /**
     * Returns `true` while playback is paused by [pause], and after [close].
     */
    public val isPaused: Boolean
        get() = isClosed || platformIsAudioStreamPaused(address)

    /**
     * Returns the first exception the renderer threw on the audio thread, or `null` when it has
     * thrown none. Once it is set, the device plays silence until it is closed.
     */
    public fun failureOrNull(): Throwable? = failure.load()

    /**
     * Stops calling the renderer and plays silence until [resume]. Does nothing when already
     * paused.
     *
     * @throws IllegalStateException if the device is closed.
     * @throws SdlException if SDL cannot pause the device.
     */
    public fun pause() {
        check(!isClosed) { "Audio device is closed." }
        if (!platformPauseAudioStream(address)) sdlFailure("SDL_PauseAudioStreamDevice")
    }

    /**
     * Starts calling the renderer again after [pause]. Does nothing when already playing.
     *
     * @throws IllegalStateException if the device is closed.
     * @throws SdlException if SDL cannot resume the device.
     */
    public fun resume() {
        check(!isClosed) { "Audio device is closed." }
        if (!platformResumeAudioStream(address)) sdlFailure("SDL_ResumeAudioStreamDevice")
    }

    /**
     * Stops playback and releases the device. When it returns, the renderer is no longer running
     * and will not be called again. Calling it again does nothing.
     */
    override fun close() {
        if (isClosed) return
        isClosed = true
        platformCloseAudioStream(address, callbackState)
    }

    /** Returns the format as `AudioDevice(<rate> Hz, <frames> frames)`, with `closed` once closed. */
    override fun toString(): String =
        "AudioDevice($sampleRate Hz, $bufferFrames frames${if (isClosed) ", closed" else ""})"

    /** Holds the factory that opens the playback device. */
    public companion object {
        /** The largest [bufferFrames] accepted; about 1.4 s at 48 kHz. */
        private const val MAX_BUFFER_FRAMES = 65536

        /**
         * Opens the default playback device for float stereo at [sampleRate] frames per second and
         * starts playing at once, calling [renderer] on SDL's audio thread for at most
         * [bufferFrames] frames at a time. Pass the `Int` parameters by name.
         *
         * [bufferFrames] is also passed to SDL as the device buffer size it should use, which sets
         * the latency. SDL may pick a different size, and ignores the request when the hardware
         * device is already open. [sampleRate] must be positive and [bufferFrames] in 1..65536.
         *
         * On iOS [category] decides whether Silent mode mutes the sound and how it mixes with the
         * player's own music; a desktop ignores it. SDL sets the phone up for it as the device
         * opens, so it holds until the device is closed.
         *
         * Has no sample because it needs an audio device.
         *
         * @throws IllegalArgumentException if [sampleRate] is not positive or [bufferFrames] is
         *   outside 1..65536.
         * @throws SdlException if there is no playback device, the audio subsystem is not started,
         *   or SDL cannot open or start the device.
         */
        public fun open(
            sampleRate: Int,
            bufferFrames: Int,
            category: AudioCategory = AudioCategory.AMBIENT,
            renderer: AudioRenderer,
        ): AudioDevice =
            when (val result = openOrReason(sampleRate, bufferFrames, category, renderer)) {
                is AudioDevice -> result
                else -> throw SdlException(result as String)
            }

        /**
         * Opens the default playback device like [open], or returns `null` when there is no
         * playback device, the audio subsystem is not started, or SDL cannot open or start the
         * device.
         *
         * Has no sample because it needs an audio device.
         *
         * @throws IllegalArgumentException if [sampleRate] is not positive or [bufferFrames] is
         *   outside 1..65536.
         */
        public fun openOrNull(
            sampleRate: Int,
            bufferFrames: Int,
            category: AudioCategory = AudioCategory.AMBIENT,
            renderer: AudioRenderer,
        ): AudioDevice? =
            openOrReason(sampleRate, bufferFrames, category, renderer) as? AudioDevice

        /** Returns the open [AudioDevice], or the [SdlException] message for the failure as a [String]. */
        private fun openOrReason(sampleRate: Int, bufferFrames: Int, category: AudioCategory, renderer: AudioRenderer): Any {
            require(sampleRate > 0) { "Sample rate $sampleRate is not positive." }
            require(bufferFrames in 1..MAX_BUFFER_FRAMES) {
                "Buffer size $bufferFrames frames is outside 1..$MAX_BUFFER_FRAMES."
            }
            val failure = AtomicReference<Throwable?>(null)
            val result = platformOpenAudioStream(sampleRate, bufferFrames, category, renderer, failure)
            val stream = result as? AudioStream ?: return result
            val device = AudioDevice(stream.address, stream.callbackState, failure, sampleRate, bufferFrames)
            // Devices opened this way start paused.
            if (!platformResumeAudioStream(stream.address)) {
                val reason = sdlFailureMessage("SDL_ResumeAudioStreamDevice")
                device.close()
                return reason
            }
            return device
        }
    }
}

/**
 * A playback stream SDL opened, still paused. [address] is the stream and [callbackState] what its callback on the audio
 * thread works with, both native handles.
 */
internal class AudioStream(val address: Long, val callbackState: Long) {
    override fun toString(): String = "AudioStream($address)"
}

/**
 * Opens the default playback device for float stereo at [sampleRate], paused, with a callback that has [renderer] render
 * at most [bufferFrames] frames at a time and keeps the first exception it throws in [failure]. Returns an
 * [AudioStream], or the [SdlException] message for the failure as a [String], with nothing left allocated.
 */
@OptIn(ExperimentalAtomicApi::class)
internal expect fun platformOpenAudioStream(
    sampleRate: Int,
    bufferFrames: Int,
    category: AudioCategory,
    renderer: AudioRenderer,
    failure: AtomicReference<Throwable?>,
): Any

/** Returns whether the stream's device is paused. */
internal expect fun platformIsAudioStreamPaused(stream: Long): Boolean

/** Pauses the stream's device. Returns `false` when SDL cannot. */
internal expect fun platformPauseAudioStream(stream: Long): Boolean

/** Resumes the stream's device. Returns `false` when SDL cannot. */
internal expect fun platformResumeAudioStream(stream: Long): Boolean

/** Destroys [stream], after any callback that is running, and then releases [callbackState]. */
internal expect fun platformCloseAudioStream(stream: Long, callbackState: Long)
