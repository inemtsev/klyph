package klyph.platform

internal actual fun platformOpenVorbis(bytes: ByteArray): Any = describe(bytes, Jni::openVorbis)

internal actual fun platformProbeVorbis(bytes: ByteArray): Any = describe(bytes, Jni::probeVorbis)

/** Returns the [VorbisFile] that [read] finds in [bytes], or the reason it finds none as a [String]. */
private inline fun describe(bytes: ByteArray, read: (ByteArray, LongArray) -> Boolean): Any {
    val file = LongArray(5)
    if (!read(bytes, file)) return "it is not a valid Ogg Vorbis file (stb_vorbis error ${file[0]})"
    return VorbisFile(
        data = file[0],
        decoder = file[1],
        channels = file[2].toInt(),
        sampleRate = file[3].toInt(),
        frameCount = file[4],
    )
}

internal actual fun platformAllocateVorbisScratch(floats: Int): Long = Jni.allocateVorbisScratch(floats)

internal actual fun platformReadVorbis(
    decoder: Long,
    scratch: Long,
    scratchFrames: Int,
    channels: Int,
    output: FloatArray,
    destinationOffset: Int,
    frames: Int,
): Int = Jni.readVorbis(decoder, scratch, scratchFrames, channels, output, destinationOffset, frames)

internal actual fun platformRewindVorbis(decoder: Long) {
    Jni.rewindVorbis(decoder)
}

internal actual fun platformCloseVorbis(data: Long, decoder: Long, scratch: Long) {
    Jni.closeVorbis(data, decoder, scratch)
}
