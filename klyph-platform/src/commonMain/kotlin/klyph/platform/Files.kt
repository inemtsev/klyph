package klyph.platform

import klyph.KlyphException

/**
 * Thrown when a file cannot be read or written. The message names the file and repeats the reason
 * SDL gives.
 */
public class FileException(message: String) : KlyphException(message)
