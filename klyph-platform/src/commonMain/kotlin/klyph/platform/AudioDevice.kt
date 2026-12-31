package klyph.platform

/**
 * Produces audio for an [AudioDevice]. klyph's mixer implements it.
 *
 * [render] runs on SDL's audio thread, not the thread that opened the device. It must not
 * allocate, block or wait on the main thread: a late buffer is heard as a click.
 */
@KlyphPlatformApi
public fun interface AudioRenderer {
    /**
     * Writes [frames] frames of stereo audio into the start of [output], interleaved left then
     * right, so `frames * 2` values in all. Every one of those values must be written; silence is
     * 0. [output] is reused between calls and holds at least [AudioDevice.bufferFrames] frames.
     */
    public fun render(output: FloatArray, frames: Int)
}

/**
 * How a game's sound gets along with the rest of an iPhone or iPad: whether Silent mode mutes it,
 * and what happens to music the player already had playing from another app.
 *
 * Silent mode is the phone's setting for staying quiet, turned on with the side switch, the Action
 * button or Control Center. The names are the ones iOS itself uses for these settings. A desktop
 * has neither, so there the value changes nothing.
 */
public enum class AudioCategory {
    /**
     * Silent mode mutes the game, and music the player already had on keeps playing under the
     * game's sound. The default, and right for most games: the game behaves like the phone's
     * other sounds and never stops the player's own music.
     */
    AMBIENT,

    /**
     * The game is heard even in Silent mode, for a game whose sound is part of play, such as a
     * rhythm game. Music the player already had on keeps playing, turned down for as long as the
     * game runs.
     */
    PLAYBACK,
}
