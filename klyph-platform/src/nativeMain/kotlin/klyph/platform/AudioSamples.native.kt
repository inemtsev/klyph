package klyph.platform

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import sdl3.SDL_AUDIO_F32
import sdl3.SDL_AudioSpec
import sdl3.SDL_ConvertAudioSamples
import sdl3.SDL_IOFromConstMem
import sdl3.SDL_LoadWAV_IO
import sdl3.SDL_free

private const val BYTES_PER_FLOAT = 4

internal actual fun platformDecodeWav(bytes: ByteArray): Any = memScoped {
    val source = alloc<SDL_AudioSpec>()
    val sourceData = alloc<CPointerVar<UByteVar>>()
    val sourceLength = alloc<UIntVar>()
    val loaded = bytes.usePinned { pinned ->
        // closeio = true: SDL closes the stream on success and on failure.
        val io = SDL_IOFromConstMem(pinned.addressOf(0), bytes.size.convert()) ?: return sdlErrorText()
        SDL_LoadWAV_IO(io, true, source.ptr, sourceData.ptr, sourceLength.ptr)
    }
    if (!loaded) return sdlErrorText()
    val sourceBuffer = sourceData.value
    try {
        val channels = minOf(source.channels, 2)
        if (sourceLength.value == 0u || sourceBuffer == null) {
            return AudioSamples(channels, source.freq, FloatArray(0))
        }
        if (sourceLength.value > Int.MAX_VALUE.toUInt()) {
            return "it holds more than ${Int.MAX_VALUE} bytes of audio"
        }
        if (source.format == SDL_AUDIO_F32 && source.channels in 1..2) {
            return copyFloatSamples(sourceBuffer, sourceLength.value.toInt(), channels, source.freq)
        }
        val target = alloc<SDL_AudioSpec>()
        target.format = SDL_AUDIO_F32
        target.channels = channels
        target.freq = source.freq
        val targetData = alloc<CPointerVar<UByteVar>>()
        val targetLength = alloc<IntVar>()
        val converted = SDL_ConvertAudioSamples(
            source.ptr,
            sourceBuffer,
            sourceLength.value.toInt(),
            target.ptr,
            targetData.ptr,
            targetLength.ptr,
        )
        if (!converted) return sdlErrorText()
        val targetBuffer = targetData.value ?: return AudioSamples(channels, source.freq, FloatArray(0))
        try {
            copyFloatSamples(targetBuffer, targetLength.value, channels, source.freq)
        } finally {
            SDL_free(targetBuffer)
        }
    } finally {
        SDL_free(sourceBuffer)
    }
}

private fun copyFloatSamples(
    buffer: CPointer<UByteVar>,
    byteLength: Int,
    channels: Int,
    sampleRate: Int,
): AudioSamples {
    // Whole frames only, in case the converter ever hands back a partial one.
    val floats = byteLength / BYTES_PER_FLOAT / channels * channels
    val samples = FloatArray(floats)
    if (floats > 0) {
        samples.usePinned { pinned ->
            memcpy(pinned.addressOf(0), buffer, (floats.toLong() * BYTES_PER_FLOAT).convert())
        }
    }
    return AudioSamples(channels, sampleRate, samples)
}
