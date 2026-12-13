package klyph.app

import klyph.platform.FileException
import klyph.platform.Files

/**
 * Keeps the files a game saves between runs, such as a best score, the levels unlocked or the
 * settings a player chose. [runApp] makes one and systems reach it as [App.storage].
 *
 * Every path is relative to one folder that belongs to the game, with `/` between its parts, as in
 * `"progress.json"` or `"slots/1.json"`; folders on the way to a file are created when it is
 * written. Where the folder lies is the system's business: [AppConfig.storageName] names it and
 * [AppConfig.storageRoot] moves it. A path that is empty, starts at a root, holds a `\`, a `.` or
 * `..` part or an empty part, or ends in `.tmp` in any letter case, is refused, so a game can
 * neither read nor write outside its folder.
 *
 * A write replaces the file whole, and in one step: the new contents go into a file beside it
 * whose name ends in `.tmp`, which then takes the file's place. A game stopped in the middle of a
 * write, as a phone may stop one at any moment, finds the old file intact on its next run.
 *
 * The folder is found, and created when the system gives one out, at the first call that reads,
 * writes or deletes, so a game that never saves leaves nothing behind. When the system has no
 * such folder or it cannot be created, that call and every later one throws a [FileException],
 * except [readTextOrNull] and [readBytesOrNull], which return `null`.
 *
 * Not thread-safe; call it from systems only.
 *
 * @sample samples.app.Storages.storage
 */
public class Storage internal constructor(private val locate: () -> String) {
    /**
     * Creates a storage that keeps its files in the directory [root], which a test or a tool
     * passes in place of the folder the system gives a game. A relative [root] resolves against
     * the directory that holds the executable. The directory is created at the first write. An
     * empty [root] is refused.
     *
     * @throws IllegalArgumentException if [root] is empty.
     */
    public constructor(root: String) : this({ root }) {
        require(root.isNotEmpty()) { "Storage root is empty." }
        located = withSeparator(root)
    }

    private var located: String? = null

    /** The directory every path resolves under, ending with a path separator. Reading it finds the folder. */
    internal val root: String
        get() = located ?: withSeparator(locate()).also { located = it }

    /**
     * Returns the contents of the file at [path] decoded as UTF-8. Malformed byte sequences become
     * the replacement character `U+FFFD`.
     *
     * @throws IllegalArgumentException if [path] is not one a storage accepts.
     * @throws FileException if the file does not exist or cannot be read, or the game's folder
     *   cannot be found.
     *
     * @sample samples.app.Storages.readText
     */
    public fun readText(path: String): String = Files.readText(resolve(path))

    /**
     * Returns the contents of the file at [path] decoded as UTF-8 as [readText] does, or `null` if
     * the file does not exist or cannot be read, which includes a folder the system could not
     * give out. A game reads its saved state with it, since on its first run there is no file yet.
     *
     * @throws IllegalArgumentException if [path] is not one a storage accepts.
     *
     * @sample samples.app.Storages.readTextOrNull
     */
    public fun readTextOrNull(path: String): String? = resolveOrNull(path)?.let { Files.readTextOrNull(it) }

    /**
     * Returns the bytes of the file at [path] in a new array the caller owns.
     *
     * @throws IllegalArgumentException if [path] is not one a storage accepts.
     * @throws FileException if the file does not exist or cannot be read, or the game's folder
     *   cannot be found.
     *
     * @sample samples.app.Storages.readBytes
     */
    public fun readBytes(path: String): ByteArray = Files.readBytes(resolve(path))

    /**
     * Returns the bytes of the file at [path] as [readBytes] does, or `null` if the file does not
     * exist or cannot be read, which includes a folder the system could not give out.
     *
     * @throws IllegalArgumentException if [path] is not one a storage accepts.
     *
     * @sample samples.app.Storages.readBytes
     */
    public fun readBytesOrNull(path: String): ByteArray? = resolveOrNull(path)?.let { Files.readBytesOrNull(it) }

    /**
     * Writes [text] to the file at [path] encoded as UTF-8, creating the file or replacing it
     * whole, as [writeBytes] does with the encoded bytes.
     *
     * @throws IllegalArgumentException if [path] is not one a storage accepts.
     * @throws FileException if the file cannot be written, for example because the disk is full.
     *
     * @sample samples.app.Storages.readText
     */
    public fun writeText(path: String, text: String) {
        writeBytes(path, text.encodeToByteArray())
    }

    /**
     * Writes [bytes] to the file at [path], creating the file, and the folders on the way to it,
     * or replacing it whole. The file changes in one step, so a game stopped during the call
     * keeps the contents it had before. [bytes] is only read during the call and never retained.
     *
     * @throws IllegalArgumentException if [path] is not one a storage accepts.
     * @throws FileException if the file cannot be written, for example because the disk is full.
     *   The file then still has its old contents.
     *
     * @sample samples.app.Storages.readBytes
     */
    public fun writeBytes(path: String, bytes: ByteArray) {
        val target = resolve(path)
        val temporary = target + TEMPORARY_SUFFIX
        Files.writeBytes(temporary, bytes)
        try {
            Files.move(path = temporary, destination = target)
        } catch (e: FileException) {
            // The copy that was written is of no use; the file itself is untouched.
            try {
                Files.delete(temporary)
            } catch (ignored: FileException) {
                // The failed move is the one to report.
            }
            throw e
        }
    }

    /**
     * Removes the file at [path] and returns whether there was one, so a game can start over.
     * Returns `false` and changes nothing when there is no such file.
     *
     * @throws IllegalArgumentException if [path] is not one a storage accepts.
     * @throws FileException if the file is there and cannot be removed, or the game's folder
     *   cannot be found.
     *
     * @sample samples.app.Storages.delete
     */
    public fun delete(path: String): Boolean = Files.delete(resolve(path))

    /** Returns where the file at [path] lies, after checking [path] and finding the folder. */
    private fun resolve(path: String): String {
        checkPath(path)
        return root + path
    }

    /** Returns where the file at [path] lies as [resolve] does, or `null` when the folder cannot be found. */
    private fun resolveOrNull(path: String): String? {
        checkPath(path)
        return try {
            root + path
        } catch (ignored: FileException) {
            null
        }
    }

    private fun checkPath(path: String) {
        require(isStoragePath(path)) {
            "Storage path '$path' is not a relative path of names with '/' between them, or it ends in '$TEMPORARY_SUFFIX'."
        }
    }

    /**
     * Returns `Storage(root=/home/ada/.local/share/Squish/)` once the folder has been found, and
     * `Storage(not used yet)` before. The format may change.
     */
    override fun toString(): String = located?.let { "Storage(root=$it)" } ?: "Storage(not used yet)"

    private companion object {
        private fun withSeparator(root: String): String = if (root.endsWith('/') || root.endsWith('\\')) root else "$root/"
    }
}

/** What a file being written is called until it takes the place of the file it replaces. */
private const val TEMPORARY_SUFFIX: String = ".tmp"

/** The folder name of a game whose title leaves nothing a folder can be called. */
private const val FALLBACK_STORAGE_NAME: String = "klyph"

/** The characters no folder name may hold on at least one of the systems klyph runs on. */
private const val FORBIDDEN_NAME_CHARACTERS: String = "/\\:*?\"<>|"

/**
 * Returns whether [path] is one a [Storage] accepts: relative, of one or more names with `/`
 * between them, none of them empty, `.` or `..`, with no `\`, and not ending in `.tmp` in any
 * letter case, since many file systems take `SAVE.TMP` and `save.tmp` for one file.
 */
internal fun isStoragePath(path: String): Boolean =
    path.isNotEmpty() &&
        !Files.isAbsolute(path) &&
        '\\' !in path &&
        !path.endsWith(TEMPORARY_SUFFIX, ignoreCase = true) &&
        path.split('/').none { it.isEmpty() || it == "." || it == ".." }

/**
 * Returns whether [name] can be the name of a storage folder on every system klyph runs on: not
 * empty, holding none of `/ \ : * ? " < > |` and no control character, with no space at either
 * end and no dot at its end.
 */
internal fun isStorageName(name: String): Boolean =
    name.isNotEmpty() &&
        name.none { it in FORBIDDEN_NAME_CHARACTERS || it.isISOControl() } &&
        !name.first().isWhitespace() &&
        !name.last().isWhitespace() &&
        !name.endsWith('.')

/**
 * Returns the storage folder name a game titled [title] gets when it names none: the title with
 * each character [isStorageName] refuses replaced by `_`, without spaces at its ends or dots at
 * its end, or `klyph` when nothing is left.
 */
internal fun storageNameOf(title: String): String =
    title.map { if (it in FORBIDDEN_NAME_CHARACTERS || it.isISOControl()) '_' else it }
        .joinToString(separator = "")
        .trimEnd { it == '.' || it.isWhitespace() }
        .trimStart()
        .ifEmpty { FALLBACK_STORAGE_NAME }

/**
 * Returns the storage of an app run with [config]: in [AppConfig.storageRoot] when it is set,
 * else in the folder the system gives the game under [AppConfig.storageName], which is asked for
 * only when the storage is first used.
 */
internal fun storageOf(config: AppConfig): Storage {
    val root = config.storageRoot
    if (root != null) return Storage(root)
    val name = config.storageName ?: storageNameOf(config.title)
    return Storage { Files.userDirectoryOf(name) }
}
