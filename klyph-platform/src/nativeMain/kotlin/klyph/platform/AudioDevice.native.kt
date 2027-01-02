// The actual functions of AudioDevice.kt's expects, the callback SDL runs on its audio thread and the iOS category hint.
@file:OptIn(ExperimentalNativeApi::class)

package klyph.platform

import cnames.structs.SDL_AudioStream
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.Pinned
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pin
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import sdl3.SDL_AUDIO_DEVICE_DEFAULT_PLAYBACK
import sdl3.SDL_AUDIO_F32
import sdl3.SDL_AudioSpec
import sdl3.SDL_AudioStreamDevicePaused
import sdl3.SDL_DestroyAudioStream
import sdl3.SDL_HINT_AUDIO_CATEGORY
import sdl3.SDL_HINT_AUDIO_DEVICE_SAMPLE_FRAMES
import sdl3.SDL_OpenAudioDeviceStream
import sdl3.SDL_PauseAudioStreamDevice
import sdl3.SDL_PutAudioStreamData
import sdl3.SDL_ResumeAudioStreamDevice
import sdl3.SDL_SetHint
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.experimental.ExperimentalNativeApi

private const val CHANNELS = 2
private const val BYTES_PER_FRAME = CHANNELS * 4

/**
 * Returns the value of SDL's `SDL_HINT_AUDIO_CATEGORY` that selects [category] on [osFamily], or
 * `null` where SDL reads no such hint, which is everywhere but iOS.
 */
internal fun audioCategoryHintOrNull(category: AudioCategory, osFamily: OsFamily): String? {
    if (osFamily != OsFamily.IOS) return null
    return when (category) {
        AudioCategory.AMBIENT -> "ambient"
        AudioCategory.PLAYBACK -> "playback"
    }
}

@OptIn(ExperimentalAtomicApi::class)
internal actual fun platformOpenAudioStream(
    sampleRate: Int,
    bufferFrames: Int,
    category: AudioCategory,
    renderer: AudioRenderer,
    failure: AtomicReference<Throwable?>,
): Any {
    SDL_SetHint(SDL_HINT_AUDIO_DEVICE_SAMPLE_FRAMES, bufferFrames.toString())
    // SDL reads the category only as it opens or closes a device (UpdateAudioSession in
    // SDL_coreaudio.m) and, with no hint, picks playback mixed with other apps, which
    // Silent mode does not mute. So it is always set here, before the open.
    audioCategoryHintOrNull(category, Platform.osFamily)?.let { SDL_SetHint(SDL_HINT_AUDIO_CATEGORY, it) }
    val state = CallbackState(renderer, bufferFrames, failure)
    val stateRef = StableRef.create(state)
    val stream = memScoped {
        val spec = alloc<SDL_AudioSpec>()
        spec.format = SDL_AUDIO_F32
        spec.channels = CHANNELS
        spec.freq = sampleRate
        SDL_OpenAudioDeviceStream(SDL_AUDIO_DEVICE_DEFAULT_PLAYBACK, spec.ptr, audioCallback, stateRef.asCPointer())
    }
    if (stream == null) {
        val reason = sdlFailureMessage("SDL_OpenAudioDeviceStream")
        state.pinned.unpin()
        stateRef.dispose()
        return reason
    }
    return AudioStream(stream.toLong(), stateRef.asCPointer().toLong())
}

internal actual fun platformIsAudioStreamPaused(stream: Long): Boolean = SDL_AudioStreamDevicePaused(stream.toCPointer())

internal actual fun platformPauseAudioStream(stream: Long): Boolean = SDL_PauseAudioStreamDevice(stream.toCPointer())

internal actual fun platformResumeAudioStream(stream: Long): Boolean = SDL_ResumeAudioStreamDevice(stream.toCPointer())

internal actual fun platformCloseAudioStream(stream: Long, callbackState: Long) {
    val stateRef = callbackState.toCPointer<CPointed>()!!.asStableRef<CallbackState>()
    // SDL waits for a running callback before it destroys the stream, so nothing below can
    // race with the audio thread.
    SDL_DestroyAudioStream(stream.toCPointer())
    stateRef.get().pinned.unpin()
    stateRef.dispose()
}

/**
 * Called by SDL on its audio thread whenever the stream needs `additionalAmount` more bytes.
 * Nothing may escape into C, so every exception stops here.
 */
private val audioCallback = staticCFunction {
        userdata: COpaquePointer?, stream: CPointer<SDL_AudioStream>?, additionalAmount: Int, _: Int ->
    if (userdata != null && stream != null && additionalAmount > 0) {
        try {
            userdata.asStableRef<CallbackState>().get().fill(stream, additionalAmount)
        } catch (e: Throwable) {
            // fill already turns renderer failures into silence; this guards SDL itself.
        }
    }
}

/** What the audio thread sees: the renderer, a reusable output buffer, and the first failure. */
@OptIn(ExperimentalAtomicApi::class)
private class CallbackState(
    private val renderer: AudioRenderer,
    private val bufferFrames: Int,
    private val failure: AtomicReference<Throwable?>,
) {
    private val buffer = FloatArray(bufferFrames * CHANNELS)

    /** Pinned for the life of the device, so a callback allocates nothing to hand it to SDL. */
    val pinned: Pinned<FloatArray> = buffer.pin()

    /** Feeds [stream] at least [bytes] bytes, rendered in chunks of at most [bufferFrames]. */
    fun fill(stream: CPointer<SDL_AudioStream>, bytes: Int) {
        var remaining = (bytes + BYTES_PER_FRAME - 1) / BYTES_PER_FRAME
        val address = pinned.addressOf(0)
        while (remaining > 0) {
            val frames = minOf(remaining, bufferFrames)
            render(frames)
            SDL_PutAudioStreamData(stream, address, frames * BYTES_PER_FRAME)
            remaining -= frames
        }
    }

    private fun render(frames: Int) {
        if (failure.load() == null) {
            try {
                renderer.render(buffer, frames)
                return
            } catch (e: Throwable) {
                failure.compareAndSet(null, e)
            }
        }
        buffer.fill(0f, 0, frames * CHANNELS)
    }
}
