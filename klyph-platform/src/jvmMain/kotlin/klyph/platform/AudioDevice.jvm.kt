// The actual functions of AudioDevice.kt's expects and the object SDL's audio thread calls through src/jvmMain/c/audio.c.
@file:OptIn(ExperimentalAtomicApi::class)

package klyph.platform

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

private const val CHANNELS = 2

// The category is SDL's hint for iOS, so nothing reads it here. What it means on Android is decided
// with the audio focus and Silent mode (issue 164).
internal actual fun platformOpenAudioStream(
    sampleRate: Int,
    bufferFrames: Int,
    category: AudioCategory,
    renderer: AudioRenderer,
    failure: AtomicReference<Throwable?>,
): Any {
    val callback = AudioCallback(renderer, bufferFrames, failure)
    val handles = LongArray(2)
    if (!Jni.openAudioStream(sampleRate, bufferFrames, callback, callback.buffer, handles)) {
        return sdlFailureMessage("SDL_OpenAudioDeviceStream")
    }
    return AudioStream(address = handles[0], callbackState = handles[1])
}

internal actual fun platformIsAudioStreamPaused(stream: Long): Boolean = Jni.isAudioStreamPaused(stream)

internal actual fun platformPauseAudioStream(stream: Long): Boolean = Jni.pauseAudioStream(stream)

internal actual fun platformResumeAudioStream(stream: Long): Boolean = Jni.resumeAudioStream(stream)

internal actual fun platformCloseAudioStream(stream: Long, callbackState: Long) {
    Jni.closeAudioStream(stream, callbackState)
}

/**
 * What the audio thread sees: the renderer, the array it fills, and the first failure. C holds one
 * for as long as the device is open and calls [render] for each block.
 */
internal class AudioCallback(
    private val renderer: AudioRenderer,
    bufferFrames: Int,
    private val failure: AtomicReference<Throwable?>,
) {
    /** Lives as long as the device, so a callback allocates nothing. C copies each block out of it. */
    val buffer: FloatArray = FloatArray(bufferFrames * CHANNELS)

    /**
     * Fills the first [frames] frames of [buffer], with silence once the renderer has failed. C
     * looks it up by this name and signature.
     *
     * The renderer's exceptions stop here and not in C, where keeping one takes a local reference
     * and a call back into Kotlin, either of which can fail right after an [OutOfMemoryError].
     */
    // Errors too: nothing may go on into SDL, and an exhausted stack is unwound by the catch.
    @Suppress("TooGenericExceptionCaught")
    fun render(frames: Int) {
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
