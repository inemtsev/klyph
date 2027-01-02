package klyph.platform

internal actual fun platformDecodeWav(bytes: ByteArray): Any {
    val format = IntArray(2)
    return when (val result = Jni.decodeWav(bytes, format)) {
        null -> sdlErrorText()
        is FloatArray -> AudioSamples(channels = format[0], sampleRate = format[1], result)
        else -> result
    }
}
