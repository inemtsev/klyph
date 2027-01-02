package klyph.audio

import klyph.platform.AudioException
import klyph.platform.VorbisStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds

/**
 * A music track that is decoded a block at a time while it plays, ready for [Music.play].
 *
 * The track opens a new [PcmStream] through [open] each time it starts playing, so it can be played
 * again after it stops, and a long track costs little memory. Load an Ogg Vorbis file with
 * [MusicTrack.fromOgg] or `Assets.musicTrack`; for procedural music or another decoder, pass a function
 * that opens your own [PcmStream]. Every stream [open] returns must have [channels] channels at
 * [sampleRate].
 *
 * [channels] must be 1 or 2, [sampleRate] positive and [duration] not negative. Pass [channels]
 * and [sampleRate] by name.
 *
 * [toString] gives the duration, channels and rate, for example
 * `MusicTrack(duration=1m 32s, channels=2, sampleRate=44100)`.
 *
 * @throws IllegalArgumentException if [channels], [sampleRate] or [duration] is out of range.
 *
 * @sample samples.audio.MusicTracks.musicTrack
 */
public class MusicTrack(
    /**
     * How long the track plays from start to end, [Duration.INFINITE] for an endless stream, or
     * [Duration.ZERO] when the length is unknown. Only shown to callers; the stream decides when
     * the track ends.
     */
    public val duration: Duration,
    /** Number of interleaved channels: 1 for mono, 2 for stereo. */
    public val channels: Int,
    /** Frames per second of the track's data. */
    public val sampleRate: Int,
    private val open: () -> PcmStream,
) {
    init {
        require(channels == 1 || channels == 2) { "Channel count $channels is not 1 or 2." }
        require(sampleRate > 0) { "Sample rate $sampleRate is not positive." }
        require(!duration.isNegative()) { "Duration $duration is negative." }
    }

    /**
     * Opens a new stream at the start of the track. Main thread only; the caller closes it.
     *
     * @throws IllegalArgumentException if the stream's channels or sample rate differ from the track's.
     */
    internal fun openStream(): PcmStream {
        val stream = open()
        val matches = stream.channels == channels && stream.sampleRate == sampleRate
        if (!matches) stream.close()
        require(matches) {
            "Stream of $this has ${stream.channels} channels at ${stream.sampleRate} Hz, not $channels at $sampleRate Hz."
        }
        return stream
    }

    override fun toString(): String = "MusicTrack(duration=$duration, channels=$channels, sampleRate=$sampleRate)"

    /** Holds the factories that build a track from a file. */
    public companion object {
        /**
         * Returns a track that streams the Ogg Vorbis file held in [bytes], mono or stereo.
         *
         * The track keeps its own copy of [bytes], so the caller may reuse the array, and decodes
         * it a block at a time on the audio thread while it plays. Its [duration] is
         * [Duration.ZERO] when the file does not record its length.
         *
         * Has no sample because it needs an Ogg Vorbis file.
         *
         * @throws AudioException if [bytes] is empty, is not an Ogg Vorbis file, is corrupt, or has
         *   more than two channels.
         */
        public fun fromOgg(bytes: ByteArray): MusicTrack = VorbisStream.probe(
            bytes,
            onValid = { channels, sampleRate, frameCount -> trackOf(bytes.copyOf(), channels, sampleRate, frameCount) },
            onInvalid = { reason -> throw AudioException("Vorbis data could not be opened: $reason.") },
        )

        /**
         * Returns a track that streams the Ogg Vorbis file held in [bytes] as [fromOgg] does, or
         * `null` if [bytes] is empty, is not an Ogg Vorbis file, is corrupt, or has more than two
         * channels.
         *
         * @sample samples.audio.MusicTracks.fromOggOrNull
         */
        public fun fromOggOrNull(bytes: ByteArray): MusicTrack? = VorbisStream.probe(
            bytes,
            onValid = { channels, sampleRate, frameCount -> trackOf(bytes.copyOf(), channels, sampleRate, frameCount) },
            onInvalid = { null },
        )

        /** Returns a track over [data] with the probed format and length. */
        private fun trackOf(data: ByteArray, channels: Int, sampleRate: Int, frameCount: Long): MusicTrack {
            val duration = (frameCount * NANOS_PER_SECOND / sampleRate).nanoseconds
            return MusicTrack(duration, channels, sampleRate) { VorbisPcmStream(VorbisStream.open(data)) }
        }
    }
}

/** Adapts a [VorbisStream] to the [PcmStream] the mixer reads. */
internal class VorbisPcmStream(private val stream: VorbisStream) : PcmStream {
    override val channels: Int get() = stream.channels

    override val sampleRate: Int get() = stream.sampleRate

    override fun read(output: FloatArray, frames: Int): Int = stream.read(output, frames)

    override fun rewind() {
        stream.rewind()
    }

    override fun close() {
        stream.close()
    }

    override fun toString(): String = "VorbisPcmStream($stream)"
}
