package klyph.platform

/**
 * Names a folder, ending with a separator, to use as `Files.basePath` instead of SDL's. For the
 * engine's JVM tests: a JVM's program is `java`, so SDL answers with the JDK's own folder, which
 * they cannot write to. Nothing sets it on Android.
 */
private const val BASE_PATH_PROPERTY = "klyph.basePath"

internal actual fun platformBasePathOrNull(): String? =
    System.getProperty(BASE_PATH_PROPERTY) ?: Jni.getBasePath()?.decodeToString()

// The JVM target is Android's, where the program is an installed package that nothing can write
// into. Where a game's relative files land there is decided with storage and assets (issue 163).
internal actual fun platformIsBasePathReadOnly(): Boolean = true

internal actual fun platformUserDirectoryOrNull(name: String): String? = Jni.getPrefPath(cString(name))?.decodeToString()

internal actual fun platformLoadFile(path: String): Any = Jni.loadFile(cString(path)) ?: sdlErrorText()

internal actual fun platformSaveFile(path: String, bytes: ByteArray): Boolean = Jni.saveFile(cString(path), bytes)

internal actual fun platformPathExists(path: String): Boolean = Jni.getPathInfo(cString(path))

internal actual fun platformRemovePath(path: String): Boolean = Jni.removePath(cString(path))

internal actual fun platformRenamePath(from: String, to: String): Boolean = Jni.renamePath(cString(from), cString(to))

internal actual fun platformCreateDirectory(path: String) {
    Jni.createDirectory(cString(path))
}
