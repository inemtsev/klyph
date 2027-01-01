package klyph.platform

/**
 * A file a frame capture is saved to: [path], and [requested], the path the capture was asked
 * for, when a line naming the file is printed once it is written, which is so for a file saved
 * under [Window.captureDirectory]; `null` prints nothing.
 */
internal class CaptureFile(val path: String, val requested: String?) {
    override fun toString(): String = "CaptureFile($path, requested=$requested)"
}

/**
 * The line a file saved under [Window.captureDirectory] prints once it is written:
 * `klyph: frame capture <path as asked for> saved to <full path>`. The Gradle plugin's phone run
 * task matches this text (its `CaptureLines`, whose tests read this file), so change both together.
 */
internal fun captureSavedLine(requested: String, path: String): String = "klyph: frame capture " + requested + " saved to " + path

/**
 * Returns the file a capture to [path] goes to: [path] itself when it is absolute or [directory]
 * is `null`, otherwise [path] under the folder [directory] returns, announced as [path].
 *
 * @throws FileException if [directory] cannot find its folder.
 */
internal fun captureFileOf(path: String, directory: (() -> String)?): CaptureFile =
    if (directory == null || Files.isAbsolute(path)) {
        CaptureFile(path, requested = null)
    } else {
        CaptureFile(directory() + path, requested = path)
    }

/**
 * Writes [png] to every one of [files] through [write], printing [captureSavedLine] through
 * [announce] for each announced file once it is written. A file that cannot be
 * written prints one line through [error] instead, and the others are still written.
 */
internal fun writeCaptureFiles(
    png: ByteArray,
    files: List<CaptureFile>,
    write: (path: String, bytes: ByteArray) -> Unit = Files::writeBytes,
    announce: (String) -> Unit = ::printLine,
    error: (String) -> Unit = ::printError,
) {
    for (file in files) {
        try {
            write(file.path, png)
        } catch (e: FileException) {
            error("klyph: frame capture failed: ${e.message}")
            continue
        }
        file.requested?.let { announce(captureSavedLine(it, file.path)) }
    }
}
