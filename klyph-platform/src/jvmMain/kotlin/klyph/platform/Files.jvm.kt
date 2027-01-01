package klyph.platform

internal actual fun platformBasePathOrNull(): String? = jniNotYet()

internal actual fun platformIsBasePathReadOnly(): Boolean = jniNotYet()

internal actual fun platformUserDirectoryOrNull(name: String): String? = jniNotYet()

internal actual fun platformLoadFile(path: String): Any = jniNotYet()

internal actual fun platformSaveFile(path: String, bytes: ByteArray): Boolean = jniNotYet()

internal actual fun platformPathExists(path: String): Boolean = jniNotYet()

internal actual fun platformRemovePath(path: String): Boolean = jniNotYet()

internal actual fun platformRenamePath(from: String, to: String): Boolean = jniNotYet()

internal actual fun platformCreateDirectory(path: String): Unit = jniNotYet()
