package klyph.platform

internal actual fun platformDecodeImage(bytes: ByteArray): Any {
    val size = IntArray(2)
    val result = Jni.decodeImage(bytes, size)
    if (result !is ByteArray) return result
    // The image keeps the decoded array: a copy would be a second sheet's worth of bytes to collect.
    return Image(size[0], size[1], result)
}

internal actual fun platformEncodePng(pixels: ByteArray, width: Int, height: Int): ByteArray? =
    Jni.encodePng(pixels, width, height)
