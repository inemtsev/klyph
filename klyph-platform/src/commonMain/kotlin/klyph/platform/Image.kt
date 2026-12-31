package klyph.platform

import klyph.KlyphException

/**
 * Thrown when image data cannot be decoded or encoded. The message gives the decoder's reason, or
 * names the file when a loader wraps an earlier [ImageException] as [cause].
 */
public class ImageException(message: String, cause: Throwable? = null) : KlyphException(message, cause)
