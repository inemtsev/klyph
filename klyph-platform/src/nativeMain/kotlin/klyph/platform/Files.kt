package klyph.platform

import klyph.KlyphException
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.size_tVar
import sdl3.SDL_CreateDirectory
import sdl3.SDL_GetBasePath
import sdl3.SDL_GetError
import sdl3.SDL_GetPathInfo
import sdl3.SDL_GetPrefPath
import sdl3.SDL_LoadFile
import sdl3.SDL_RemovePath
import sdl3.SDL_RenamePath
import sdl3.SDL_SaveFile
import sdl3.SDL_free
import kotlin.experimental.ExperimentalNativeApi

/**
 * Reads, writes, moves and deletes whole files on disk. Relative paths resolve against [basePath], the directory that holds
 * the running executable, so assets shipped next to the game are found wherever it is started from.
 * Absolute paths are used as given.
 *
 * Has no sample because it needs a file on disk.
 */
public object Files {
    /**
     * Returns the directory that holds the running executable, ending with a path separator.
     * On an iPhone or iPad that is the app itself, which can be read but never written into, so
     * [writeBytes] fails for a relative path there.
     *
     * The value is read from SDL once and cached. When SDL cannot report it, which can happen
     * before [Sdl.init] on some platforms, the value is `"./"` and relative paths resolve against
     * the current working directory instead.
     */
    public val basePath: String by lazy { SDL_GetBasePath()?.toKString() ?: "./" }

    /**
     * Whether the system lets no program write under [basePath], whoever runs it. `true` on an
     * iPhone or iPad, where [basePath] is the installed app, and `false` everywhere else, although
     * a game installed into a system folder may be refused there as well.
     */
    @KlyphPlatformApi
    @OptIn(ExperimentalNativeApi::class)
    public val isBasePathReadOnly: Boolean = Platform.osFamily == OsFamily.IOS

    /**
     * Returns the directory called [name] in the place the system gives each user's programs to
     * keep their own files, creating it if it does not exist yet, ending with a path separator:
     * `~/Library/Application Support/<name>/` on macOS, the same place inside the app's own
     * container on an iPhone or iPad, `~/.local/share/<name>/` on Linux, or under `XDG_DATA_HOME`
     * when that is set, and `%APPDATA%\<name>\` on Windows.
     *
     * [name] is used as a directory name as given, so it must be one the file system accepts,
     * and an empty [name] is refused. When the system has no such place, or the directory cannot
     * be created there, the call fails with a [FileException].
     *
     * Has no sample because it creates a directory in the user's home.
     *
     * @throws IllegalArgumentException if [name] is empty.
     * @throws FileException if the system has no such place or the directory cannot be created.
     */
    @KlyphPlatformApi
    public fun userDirectoryOf(name: String): String {
        require(name.isNotEmpty()) { "User directory name is empty." }
        val path = SDL_GetPrefPath(null, name)
            ?: throw FileException("User directory '$name' could not be found or created: ${sdlErrorText()}.")
        try {
            return path.toKString()
        } finally {
            SDL_free(path)
        }
    }

    /**
     * Returns the contents of the file at [path].
     *
     * A relative [path] resolves against [basePath]; an absolute one is used as given.
     *
     * Has no sample because it needs a file on disk.
     *
     * @throws FileException if the file does not exist, cannot be read, or is larger than
     *   [Int.MAX_VALUE] bytes.
     */
    public fun readBytes(path: String): ByteArray = readBytesOrElse(
        path,
        onSuccess = { it },
        onFailure = { resolved, reason -> throw FileException("File '$resolved' could not be read: $reason.") },
    )

    /**
     * Returns the contents of the file at [path], or `null` when the file does not exist, cannot be
     * read, or is larger than [Int.MAX_VALUE] bytes.
     *
     * A relative [path] resolves against [basePath]; an absolute one is used as given.
     *
     * Has no sample because it needs a file on disk.
     */
    public fun readBytesOrNull(path: String): ByteArray? = readBytesOrElse(
        path,
        onSuccess = { it },
        onFailure = { _, _ -> null },
    )

    /**
     * Returns the contents of the file at [path] decoded as UTF-8. Malformed byte sequences become
     * the replacement character `U+FFFD`.
     *
     * A relative [path] resolves against [basePath]; an absolute one is used as given.
     *
     * Has no sample because it needs a file on disk.
     *
     * @throws FileException if the file does not exist, cannot be read, or is larger than
     *   [Int.MAX_VALUE] bytes.
     */
    public fun readText(path: String): String = readBytes(path).decodeToString()

    /**
     * Returns the contents of the file at [path] decoded as UTF-8, or `null` when the file does not
     * exist, cannot be read, or is larger than [Int.MAX_VALUE] bytes. Malformed byte sequences
     * become the replacement character `U+FFFD`.
     *
     * A relative [path] resolves against [basePath]; an absolute one is used as given.
     *
     * Has no sample because it needs a file on disk.
     */
    public fun readTextOrNull(path: String): String? = readBytesOrNull(path)?.decodeToString()

    /**
     * Writes [bytes] to the file at [path], creating the file or replacing its contents. A
     * directory on the way to the file that does not exist yet is created first, parents included.
     *
     * A relative [path] resolves against [basePath]; an absolute one is used as given. On an
     * iPhone or iPad [basePath] is the app itself, which cannot be written into, so a relative
     * [path] fails there. [bytes] is only read during the call and never retained.
     *
     * Has no sample because it writes a file to disk.
     *
     * @throws FileException if the file cannot be created or written, for example because a part
     *   of its path is a file rather than a directory.
     */
    public fun writeBytes(path: String, bytes: ByteArray) {
        val resolved = resolve(path)
        createParentDirectory(resolved)
        val saved = if (bytes.isEmpty()) {
            SDL_SaveFile(resolved, null, 0u)
        } else {
            bytes.usePinned { SDL_SaveFile(resolved, it.addressOf(0), bytes.size.convert()) }
        }
        if (!saved) throw FileException("File '$resolved' could not be written: ${sdlErrorText()}.")
    }

    /**
     * Writes [text] to the file at [path] encoded as UTF-8, creating the file or replacing its
     * contents, as [writeBytes] does with the encoded bytes.
     *
     * Has no sample because it writes a file to disk.
     *
     * @throws FileException if the file cannot be created or written.
     */
    public fun writeText(path: String, text: String) {
        writeBytes(path, text.encodeToByteArray())
    }

    /**
     * Removes the file at [path], or the directory if it is empty, and returns whether there was
     * one to remove. Returns `false` and changes nothing when nothing can be found at [path].
     *
     * A relative [path] resolves against [basePath]; an absolute one is used as given.
     *
     * Has no sample because it needs a file on disk.
     *
     * @throws FileException if what is at [path] cannot be removed, for example a directory that
     *   still holds files.
     */
    public fun delete(path: String): Boolean {
        val resolved = resolve(path)
        if (!SDL_GetPathInfo(resolved, null)) return false
        if (!SDL_RemovePath(resolved)) throw FileException("File '$resolved' could not be deleted: ${sdlErrorText()}.")
        return true
    }

    /**
     * Moves the file at [path] to [destination], replacing a file already there in one step, so a
     * reader finds either the old file or the new one and never a part of one. Both must be on
     * the same disk. Pass both by name.
     *
     * Relative paths resolve against [basePath]; absolute ones are used as given.
     *
     * Has no sample because it needs a file on disk.
     *
     * @throws FileException if there is no file at [path] or it cannot be moved to [destination].
     */
    @KlyphPlatformApi
    public fun move(path: String, destination: String) {
        val from = resolve(path)
        val to = resolve(destination)
        if (!SDL_RenamePath(from, to)) throw FileException("File '$from' could not be moved to '$to': ${sdlErrorText()}.")
    }

    /**
     * Returns whether [path] starts at a root: a leading slash or backslash, or a drive letter
     * followed by a colon, as in `C:`. Such a path is used as given; any other path is relative
     * and resolves against [basePath].
     */
    public fun isAbsolute(path: String): Boolean =
        path.startsWith('/') ||
            path.startsWith('\\') ||
            (path.length >= 2 && path[1] == ':' && path[0].isLetter())

    override fun toString(): String = "Files"
}

private inline fun <R> readBytesOrElse(
    path: String,
    onSuccess: (ByteArray) -> R,
    onFailure: (resolved: String, reason: String) -> R,
): R {
    val resolved = resolve(path)
    val bytes = memScoped {
        val size = alloc<size_tVar>()
        val data = SDL_LoadFile(resolved, size.ptr)
            ?: return onFailure(resolved, sdlErrorText())
        try {
            if (size.value > Int.MAX_VALUE.toULong()) {
                return onFailure(resolved, "it is larger than ${Int.MAX_VALUE} bytes")
            }
            // readBytes(0) is fine: SDL returns a valid, empty buffer for an empty file.
            data.reinterpret<ByteVar>().readBytes(size.value.toInt())
        } finally {
            SDL_free(data)
        }
    }
    return onSuccess(bytes)
}

/**
 * Creates the directory that holds the file at the [resolved] path, and its missing parents,
 * when the path names one. A failure is left to the write that follows, which reports it.
 */
private fun createParentDirectory(resolved: String) {
    val separator = resolved.indexOfLast { it == '/' || it == '\\' }
    if (separator <= 0) return
    val parent = resolved.substring(0, separator)
    // "C:" alone is a drive, not a directory to create.
    if (parent.length == 2 && parent[1] == ':') return
    SDL_CreateDirectory(parent)
}

/** Returns [path] as given when it is absolute, and under [Files.basePath] otherwise. */
private fun resolve(path: String): String = if (Files.isAbsolute(path)) path else Files.basePath + path

/**
 * Thrown when a file cannot be read or written. The message names the file and repeats the reason
 * SDL gives.
 */
public class FileException(message: String) : KlyphException(message)
