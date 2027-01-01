package klyph.platform

internal actual fun platformDecodeImage(bytes: ByteArray): Any = jniNotYet()

internal actual fun platformEncodePng(pixels: ByteArray, width: Int, height: Int): ByteArray? = jniNotYet()
