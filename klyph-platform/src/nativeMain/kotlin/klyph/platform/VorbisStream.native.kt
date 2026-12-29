package klyph.platform

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import vorbis.stb_vorbis
import vorbis.stb_vorbis_close
import vorbis.stb_vorbis_get_info
import vorbis.stb_vorbis_get_samples_float_interleaved
import vorbis.stb_vorbis_open_memory
import vorbis.stb_vorbis_seek_start
import vorbis.stb_vorbis_stream_length_in_samples

internal actual fun platformOpenVorbis(bytes: ByteArray): Any {
    val data = nativeHeap.allocArray<UByteVar>(bytes.size)
    bytes.usePinned { pinned -> memcpy(data, pinned.addressOf(0), bytes.size.convert()) }
    return memScoped {
        val error = alloc<IntVar>()
        val decoder = stb_vorbis_open_memory(data, bytes.size, error.ptr, null)
        if (decoder == null) {
            nativeHeap.free(data.rawValue)
            notVorbis(error.value)
        } else {
            describe(decoder, data = data.toLong(), handle = decoder.toLong())
        }
    }
}

internal actual fun platformProbeVorbis(bytes: ByteArray): Any = bytes.usePinned { pinned ->
    memScoped {
        val error = alloc<IntVar>()
        val decoder = stb_vorbis_open_memory(pinned.addressOf(0).reinterpret(), bytes.size, error.ptr, null)
        if (decoder == null) {
            notVorbis(error.value)
        } else {
            try {
                describe(decoder, data = 0L, handle = 0L)
            } finally {
                stb_vorbis_close(decoder)
            }
        }
    }
}

private fun notVorbis(error: Int): String = "it is not a valid Ogg Vorbis file (stb_vorbis error $error)"

/** Returns the [VorbisFile] of [decoder]'s header, carrying [data] and [handle] as its native handles. */
private fun describe(decoder: CPointer<stb_vorbis>, data: Long, handle: Long): VorbisFile {
    var channels = 0
    var sampleRate = 0
    stb_vorbis_get_info(decoder).useContents {
        channels = this.channels
        sampleRate = sample_rate.toInt()
    }
    return VorbisFile(data, handle, channels, sampleRate, stb_vorbis_stream_length_in_samples(decoder).toLong())
}

internal actual fun platformAllocateVorbisScratch(floats: Int): Long = nativeHeap.allocArray<FloatVar>(floats).toLong()

internal actual fun platformReadVorbis(
    decoder: Long,
    scratch: Long,
    scratchFrames: Int,
    channels: Int,
    output: FloatArray,
    destinationOffset: Int,
    frames: Int,
): Int {
    val vorbis = decoder.toCPointer<stb_vorbis>()
    val buffer = scratch.toCPointer<FloatVar>()!!
    var total = 0
    var outIndex = destinationOffset
    var reachedEnd = false
    while (total < frames && !reachedEnd) {
        val want = minOf(frames - total, scratchFrames)
        val got = stb_vorbis_get_samples_float_interleaved(vorbis, channels, buffer, want * channels)
        if (got <= 0) {
            reachedEnd = true
        } else {
            val samples = got * channels
            for (i in 0 until samples) output[outIndex + i] = buffer[i]
            outIndex += samples
            total += got
            if (got < want) reachedEnd = true
        }
    }
    return total
}

internal actual fun platformRewindVorbis(decoder: Long) {
    stb_vorbis_seek_start(decoder.toCPointer())
}

internal actual fun platformCloseVorbis(data: Long, decoder: Long, scratch: Long) {
    stb_vorbis_close(decoder.toCPointer())
    scratch.toCPointer<FloatVar>()?.let { nativeHeap.free(it.rawValue) }
    nativeHeap.free(data.toCPointer<UByteVar>()!!.rawValue)
}
