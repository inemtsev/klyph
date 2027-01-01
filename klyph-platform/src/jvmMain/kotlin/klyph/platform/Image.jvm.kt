package klyph.platform

internal actual fun platformDecodeImage(bytes: ByteArray): Any {
    val size = IntArray(2)
    val result = Jni.decodeImage(bytes, size)
    if (result !is ByteArray) return result
    val image = Image(size[0], size[1])
    result.copyInto(image.pixels)
    return image
}

internal actual fun platformEncodePng(pixels: ByteArray, width: Int, height: Int): ByteArray? =
    Jni.encodePng(pixels, width, height)
