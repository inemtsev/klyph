package klyph.platform

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memcpy
import stb.stbi_failure_reason
import stb.stbi_image_free
import stb.stbi_load_from_memory
import stb.stbi_write_png_to_func

internal actual fun platformDecodeImage(bytes: ByteArray, channels: Int): Any = memScoped {
    val width = alloc<IntVar>()
    val height = alloc<IntVar>()
    val fileChannels = alloc<IntVar>()
    val decoded = bytes.usePinned { pinned ->
        stbi_load_from_memory(
            pinned.addressOf(0).reinterpret(),
            bytes.size,
            width.ptr,
            height.ptr,
            fileChannels.ptr,
            channels,
        )
    } ?: return stbi_failure_reason()?.toKString() ?: "unknown format"
    try {
        val image = Image(width.value, height.value)
        image.pixels.usePinned { pinned ->
            memcpy(pinned.addressOf(0), decoded, image.pixels.size.convert())
        }
        image
    } finally {
        stbi_image_free(decoded)
    }
}

internal actual fun platformEncodePng(pixels: ByteArray, width: Int, height: Int): ByteArray? {
    val sink = PngSink()
    val ref = StableRef.create(sink)
    try {
        val written = pixels.usePinned { pinned ->
            stbi_write_png_to_func(
                staticCFunction { context: COpaquePointer?, data: COpaquePointer?, size: Int ->
                    context!!.asStableRef<PngSink>().get().append(data!!, size)
                },
                ref.asCPointer(),
                width,
                height,
                4,
                pinned.addressOf(0),
                width * 4,
            )
        }
        if (written == 0) return null
    } finally {
        ref.dispose()
    }
    return sink.toByteArray()
}

/** Collects the bytes stb_image_write hands to its write callback; it may call it more than once. */
private class PngSink {
    private var bytes = ByteArray(0)
    private var size = 0

    fun append(data: COpaquePointer, count: Int) {
        if (count <= 0) return
        if (size + count > bytes.size) bytes = bytes.copyOf(maxOf(size + count, bytes.size * 2))
        bytes.usePinned { pinned -> memcpy(pinned.addressOf(size), data, count.convert()) }
        size += count
    }

    fun toByteArray(): ByteArray = bytes.copyOf(size)

    override fun toString(): String = "PngSink(size=$size)"
}
