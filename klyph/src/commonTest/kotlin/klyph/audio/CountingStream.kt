package klyph.audio

/** A stream of constant frames that counts how often it is closed and rewound. */
internal class CountingStream(
    override val channels: Int = 2,
    override val sampleRate: Int = 48_000,
    private val frames: Int = Int.MAX_VALUE,
    private val value: Float = 1f,
) : PcmStream {
    var closes = 0
    var rewinds = 0
    private var position = 0

    override fun read(output: FloatArray, frames: Int): Int {
        val count = minOf(frames, this.frames - position)
        output.fill(value, 0, count * channels)
        position += count
        return count
    }

    override fun rewind() {
        rewinds++
        position = 0
    }

    override fun close() {
        closes++
    }
}
