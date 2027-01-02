package klyph.platform

/**
 * Decodes an Ogg Vorbis file held in memory a block at a time, for music that is too long to
 * decode up front. Open one with [VorbisStream.open], pull interleaved float frames with [read],
 * start over with [rewind], and [close] it to free the decoder.
 *
 * The stream keeps its own copy of the file in native memory, so the caller's array may be reused
 * once [open] returns.
 *
 * Threading: [open] and [close] run on the thread that owns the stream. Between them, [read] and
 * [rewind] may be called from one other thread at a time, such as the audio thread, and must not
 * be called from two threads at once. Call [close] only after that thread has stopped using the
 * stream.
 *
 * Has no sample because it needs an Ogg Vorbis file.
 */
public class VorbisStream private constructor(
    private val data: Long,
    private val decoder: Long,
    private val scratch: Long,
    private val scratchFrames: Int,
    /** Returns the number of interleaved channels in each frame, 1 or 2. */
    public val channels: Int,
    /** Returns the number of frames per second the file was encoded at. */
    public val sampleRate: Int,
    /** Returns the number of frames in the whole file, or 0 when the file does not record it. */
    public val frameCount: Long,
) : AutoCloseable {
    private var isClosed = false

    /**
     * Decodes up to [frames] frames into the start of [output], interleaved by channel, and returns
     * how many frames were written. Returns fewer than [frames] only at the end of the file, and 0
     * once the end has been reached.
     *
     * Allocates nothing, so it is safe on the audio thread.
     *
     * @throws IllegalArgumentException if [frames] is negative or [output] holds fewer than
     *   `frames * channels` values.
     * @throws IllegalStateException if the stream is closed.
     */
    public fun read(output: FloatArray, frames: Int): Int = readInto(output, destinationOffset = 0, frames)

    internal fun readInto(output: FloatArray, destinationOffset: Int, frames: Int): Int {
        require(frames >= 0) { "Frame count $frames is less than zero." }
        require(destinationOffset + frames.toLong() * channels <= output.size) {
            "Output of size ${output.size} cannot hold $frames frames of $channels channels at offset $destinationOffset."
        }
        check(!isClosed) { "Vorbis stream is closed." }
        if (frames == 0) return 0
        return platformReadVorbis(decoder, scratch, scratchFrames, channels, output, destinationOffset, frames)
    }

    /**
     * Moves back to the first frame, so the next [read] starts the file over.
     *
     * @throws IllegalStateException if the stream is closed.
     */
    public fun rewind() {
        check(!isClosed) { "Vorbis stream is closed." }
        platformRewindVorbis(decoder)
    }

    /**
     * Frees the decoder and the copy of the file. Calling it again does nothing.
     */
    override fun close() {
        if (isClosed) return
        isClosed = true
        platformCloseVorbis(data, decoder, scratch)
    }

    /** Returns the format as `VorbisStream(<channels> ch, <rate> Hz, <frames> frames)`. */
    override fun toString(): String = "VorbisStream($channels ch, $sampleRate Hz, $frameCount frames)"

    /** Holds the factory that opens an Ogg Vorbis file for streaming. */
    public companion object {
        /**
         * Opens the Ogg Vorbis file held in [bytes] for streaming. The stream copies [bytes], so the
         * caller may reuse the array.
         *
         * Has no sample because it needs an Ogg Vorbis file.
         *
         * @throws AudioException if [bytes] is empty, is not an Ogg Vorbis file, is corrupt, or has
         *   more than two channels.
         */
        public fun open(bytes: ByteArray): VorbisStream = openOrElse(
            bytes,
            onSuccess = { it },
            onFailure = { reason -> throw AudioException("Vorbis data could not be opened: $reason.") },
        )

        /**
         * Opens the Ogg Vorbis file held in [bytes] for streaming, or returns `null` when [bytes] is
         * empty, is not an Ogg Vorbis file, is corrupt, or has more than two channels. The stream
         * copies [bytes], so the caller may reuse the array.
         *
         * @sample samples.platform.Audio.openOrNull
         */
        public fun openOrNull(bytes: ByteArray): VorbisStream? = openOrElse(
            bytes,
            onSuccess = { it },
            onFailure = { null },
        )

        /**
         * Inspects the Ogg Vorbis header of [bytes] without copying the buffer to native memory or
         * allocating a decode scratch buffer. Calls [onValid] with the channel count, sample rate
         * and frame count when valid, or [onInvalid] with the failure reason.
         */
        @KlyphPlatformApi
        public fun <R> probe(
            bytes: ByteArray,
            onValid: (channels: Int, sampleRate: Int, frameCount: Long) -> R,
            onInvalid: (reason: String) -> R,
        ): R {
            if (bytes.isEmpty()) return onInvalid("data is empty")
            return when (val result = platformProbeVorbis(bytes)) {
                is VorbisFile -> {
                    val reason = unsupportedReasonOrNull(result)
                    if (reason != null) onInvalid(reason) else onValid(result.channels, result.sampleRate, result.frameCount)
                }
                else -> onInvalid(result as String)
            }
        }

        internal fun <R> openOrElse(
            bytes: ByteArray,
            onSuccess: (VorbisStream) -> R,
            onFailure: (reason: String) -> R,
        ): R {
            if (bytes.isEmpty()) return onFailure("data is empty")
            val result = platformOpenVorbis(bytes)
            val file = result as? VorbisFile ?: return onFailure(result as String)
            val reason = unsupportedReasonOrNull(file)
            if (reason != null) {
                platformCloseVorbis(file.data, file.decoder, scratch = 0L)
                return onFailure(reason)
            }
            val scratch = try {
                platformAllocateVorbisScratch(DEFAULT_SCRATCH_FRAMES * file.channels)
            } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
                // No stream exists yet to close them, and the likely failure is an OutOfMemoryError.
                platformCloseVorbis(file.data, file.decoder, scratch = 0L)
                throw e
            }
            val stream = VorbisStream(
                file.data,
                file.decoder,
                scratch,
                DEFAULT_SCRATCH_FRAMES,
                file.channels,
                file.sampleRate,
                file.frameCount,
            )
            return onSuccess(stream)
        }

        /** Returns why [file] cannot be streamed, or `null` when it is mono or stereo at a positive rate. */
        private fun unsupportedReasonOrNull(file: VorbisFile): String? = if (file.channels !in 1..2 || file.sampleRate <= 0) {
            "it has ${file.channels} channels at ${file.sampleRate} Hz, and only mono and stereo are supported"
        } else {
            null
        }

        private const val DEFAULT_SCRATCH_FRAMES = 4096
    }
}

/**
 * What stb_vorbis found in an Ogg Vorbis file. [data] is the native copy of the file and [decoder] the open decoder over
 * it, both 0 when nothing was kept open.
 */
internal class VorbisFile(
    val data: Long,
    val decoder: Long,
    val channels: Int,
    val sampleRate: Int,
    val frameCount: Long,
) {
    override fun toString(): String = "VorbisFile($channels ch, $sampleRate Hz, $frameCount frames)"
}

/**
 * Copies [bytes], which is not empty, into native memory and opens a decoder over the copy. Returns a [VorbisFile], or
 * the reason as a [String] when it is not an Ogg Vorbis file, with nothing left allocated.
 */
internal expect fun platformOpenVorbis(bytes: ByteArray): Any

/**
 * Reads the header of [bytes], which is not empty, without copying it. Returns a [VorbisFile] with nothing kept open, or
 * the reason as a [String] when it is not an Ogg Vorbis file.
 */
internal expect fun platformProbeVorbis(bytes: ByteArray): Any

/** Returns native memory for [floats] samples, which [platformReadVorbis] decodes into first. */
internal expect fun platformAllocateVorbisScratch(floats: Int): Long

/**
 * Decodes up to [frames] frames of [channels] channels through [scratch], which holds [scratchFrames] frames, into
 * [output] from [destinationOffset], and returns how many it wrote. Allocates nothing.
 */
internal expect fun platformReadVorbis(
    decoder: Long,
    scratch: Long,
    scratchFrames: Int,
    channels: Int,
    output: FloatArray,
    destinationOffset: Int,
    frames: Int,
): Int

/** Moves [decoder] back to the first frame. */
internal expect fun platformRewindVorbis(decoder: Long)

/** Closes [decoder] and frees [data] and, unless it is 0, [scratch]. */
internal expect fun platformCloseVorbis(data: Long, decoder: Long, scratch: Long)
