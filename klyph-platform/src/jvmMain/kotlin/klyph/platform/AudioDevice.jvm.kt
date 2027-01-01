// One actual for each of AudioDevice.kt's expects.
package klyph.platform

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@OptIn(ExperimentalAtomicApi::class)
internal actual fun platformOpenAudioStream(
    sampleRate: Int,
    bufferFrames: Int,
    category: AudioCategory,
    renderer: AudioRenderer,
    failure: AtomicReference<Throwable?>,
): Any = jniNotYet()

internal actual fun platformIsAudioStreamPaused(stream: Long): Boolean = jniNotYet()

internal actual fun platformPauseAudioStream(stream: Long): Boolean = jniNotYet()

internal actual fun platformResumeAudioStream(stream: Long): Boolean = jniNotYet()

internal actual fun platformCloseAudioStream(stream: Long, callbackState: Long): Unit = jniNotYet()
