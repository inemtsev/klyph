package klyph.platform

import klyph.KlyphException
import klyph.platform.sdl.SDL_GPU_TEXTUREFORMAT_B8G8R8A8_UNORM
import klyph.platform.sdl.SDL_GPU_TEXTUREFORMAT_B8G8R8A8_UNORM_SRGB
import klyph.platform.sdl.SDL_GPU_TEXTUREFORMAT_R8G8B8A8_UNORM
import klyph.platform.sdl.SDL_GPU_TEXTUREFORMAT_R8G8B8A8_UNORM_SRGB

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

/**
 * A frame read back from the GPU for the captures queued with [Window.capture]. Recorded by
 * [CommandBuffer.recordCaptureOrNull] into the frame's command buffer; once that buffer has been
 * submitted and its fence waited on, [save] writes the PNG files and frees the read-back memory.
 */
@KlyphPlatformApi
public class FrameCapture internal constructor(
    private val device: GpuDevice,
    private val buffer: TransferBuffer,
    private val width: Int,
    private val height: Int,
    private val format: TextureFormat,
    private val files: List<CaptureFile>,
) {
    private var isSaved = false

    /**
     * Writes the captured frame to every path queued for it, as a PNG file with every pixel
     * opaque, and frees the read-back memory. Call it once, after the command buffer the capture
     * was recorded into has been submitted with [CommandBuffer.submitAndAcquireFence] and
     * [GpuDevice.waitFor] has returned for that fence; earlier, the memory does not hold the
     * frame yet.
     *
     * Failures do not throw: a path that cannot be written, or a read-back that cannot be mapped,
     * prints one line to standard error through [printError], and the other paths are still
     * written. A file saved under [Window.captureDirectory] prints a line naming it to standard
     * output once it is written, as [Window.capture] describes.
     *
     * @throws IllegalStateException if the capture has already been saved.
     */
    public fun save() {
        check(!isSaved) { "Frame capture $this has already been saved." }
        isSaved = true
        try {
            val image = readImage()
            writeCaptureFiles(image.encodePng(), files)
        } catch (e: KlyphException) {
            printError("klyph: frame capture to ${files.joinToString { it.path }} failed: ${e.message}")
        } finally {
            platformReleaseTransferBuffer(device.address, buffer.address)
        }
    }

    /** Copies the read-back texels into a new image, turning BGRA into RGBA and making every pixel opaque. */
    private fun readImage(): Image {
        val image = Image(width, height)
        val pixels = image.pixels
        if (!platformReadTransferBuffer(device.address, buffer.address, pixels)) sdlFailure("SDL_MapGPUTransferBuffer")
        val swapRedBlue = format.isBgra8()
        for (i in pixels.indices step 4) {
            if (swapRedBlue) {
                val blue = pixels[i]
                pixels[i] = pixels[i + 2]
                pixels[i + 2] = blue
            }
            // The display ignores alpha, so the file shows what was presented.
            pixels[i + 3] = -1
        }
        return image
    }

    override fun toString(): String = "FrameCapture(${width}x$height, format=$format, paths=${files.map { it.path }})"
}

/**
 * Records a read-back of [texture] into this command buffer if [window] has captures queued with
 * [Window.capture], and returns it, or returns `null` and records nothing when none is queued.
 * Takes the queued captures off [window] either way.
 *
 * Call it after the frame's last render pass into [texture] has ended and before the buffer is
 * submitted; then submit with [CommandBuffer.submitAndAcquireFence], wait for the fence and call
 * [FrameCapture.save]. [texture] is [width] by [height] pixels in [format], which must be an 8-bit
 * RGBA or BGRA format such as the swapchain's or [TextureFormat.RGBA8]. When [texture] is the
 * swapchain texture last acquired for [window], the size SDL reported when it was acquired is read
 * back instead of [width] by [height], since the window may have changed size since. With no capture queued the call only checks the queue, so it costs nothing to make
 * every frame.
 *
 * A capture that cannot be recorded, because [format] is not supported or the read-back memory
 * cannot be allocated or copied, prints one line to standard error through [printError] and is dropped, and
 * the function returns `null`.
 */
@KlyphPlatformApi
public fun CommandBuffer.recordCaptureOrNull(
    device: GpuDevice,
    window: Window,
    texture: GpuTexture,
    width: Int,
    height: Int,
    format: TextureFormat,
): FrameCapture? {
    val files = window.takeQueuedCapturesOrNull() ?: return null
    val paths = files.joinToString { it.path }
    val isSwapchain = texture.address == window.swapchainAddress
    val captureWidth = if (isSwapchain) window.swapchainWidth else width
    val captureHeight = if (isSwapchain) window.swapchainHeight else height
    if (!format.isBgra8() && !format.isRgba8()) {
        printError("klyph: frame capture to $paths failed: $format is not an 8-bit RGBA or BGRA format.")
        return null
    }
    if (captureWidth <= 0 || captureHeight <= 0) {
        printError("klyph: frame capture to $paths failed: the frame is ${captureWidth}x$captureHeight pixels.")
        return null
    }
    val byteCount = (captureWidth.toLong() * captureHeight * 4).toUInt()
    val buffer = platformCreateDownloadBuffer(device.address, byteCount)
    if (buffer == 0L) {
        printError("klyph: frame capture to $paths failed: ${sdlFailureMessage("SDL_CreateGPUTransferBuffer")}")
        return null
    }
    val copy = try {
        beginCopyPass()
    } catch (e: SdlException) {
        platformReleaseTransferBuffer(device.address, buffer)
        printError("klyph: frame capture to $paths failed: ${e.message}")
        return null
    }
    platformDownloadTexture(copy.address, texture.address, captureWidth, captureHeight, buffer)
    copy.end()
    return FrameCapture(device, TransferBuffer(buffer), captureWidth, captureHeight, format, files)
}

private fun TextureFormat.isBgra8(): Boolean =
    raw == SDL_GPU_TEXTUREFORMAT_B8G8R8A8_UNORM ||
        raw == SDL_GPU_TEXTUREFORMAT_B8G8R8A8_UNORM_SRGB

private fun TextureFormat.isRgba8(): Boolean =
    raw == SDL_GPU_TEXTUREFORMAT_R8G8B8A8_UNORM ||
        raw == SDL_GPU_TEXTUREFORMAT_R8G8B8A8_UNORM_SRGB

/** Returns the address of a new download transfer buffer of [sizeInBytes] bytes, or 0 when SDL cannot allocate it. */
internal expect fun platformCreateDownloadBuffer(device: Long, sizeInBytes: UInt): Long

/** Records the read-back of the [width] by [height] texels of [texture] into [buffer], in the copy pass at [pass]. */
internal expect fun platformDownloadTexture(pass: Long, texture: Long, width: Int, height: Int, buffer: Long)

/** Copies the transfer buffer at [buffer] into all of [destination], and returns whether SDL could map it. */
internal expect fun platformReadTransferBuffer(device: Long, buffer: Long, destination: ByteArray): Boolean
