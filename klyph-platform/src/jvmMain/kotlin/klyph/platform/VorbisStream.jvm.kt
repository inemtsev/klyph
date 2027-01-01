package klyph.platform

internal actual fun platformOpenVorbis(bytes: ByteArray): Any = jniNotYet()

internal actual fun platformProbeVorbis(bytes: ByteArray): Any = jniNotYet()

internal actual fun platformAllocateVorbisScratch(floats: Int): Long = jniNotYet()

internal actual fun platformReadVorbis(
    decoder: Long,
    scratch: Long,
    scratchFrames: Int,
    channels: Int,
    output: FloatArray,
    destinationOffset: Int,
    frames: Int,
): Int = jniNotYet()

internal actual fun platformRewindVorbis(decoder: Long): Unit = jniNotYet()

internal actual fun platformCloseVorbis(data: Long, decoder: Long, scratch: Long): Unit = jniNotYet()
