package klyph.platform

import klyph.KlyphException

/**
 * Thrown when audio data cannot be decoded or a sound file cannot be opened. The message gives the
 * decoder's reason, or names the file when a loader wraps an earlier [AudioException] as [cause].
 */
public class AudioException(message: String, cause: Throwable? = null) : KlyphException(message, cause)
