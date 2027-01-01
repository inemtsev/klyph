// The actual functions of the frame capture expects in FrameCapture.kt.

package klyph.platform

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import platform.posix.memcpy
import sdl3.SDL_CreateGPUTransferBuffer
import sdl3.SDL_DownloadFromGPUTexture
import sdl3.SDL_GPUTextureRegion
import sdl3.SDL_GPUTextureTransferInfo
import sdl3.SDL_GPUTransferBufferCreateInfo
import sdl3.SDL_GPUTransferBufferUsage
import sdl3.SDL_MapGPUTransferBuffer
import sdl3.SDL_UnmapGPUTransferBuffer

internal actual fun platformCreateDownloadBuffer(device: Long, sizeInBytes: UInt): Long = memScoped {
    val info = alloc<SDL_GPUTransferBufferCreateInfo>().zeroed()
    info.usage = SDL_GPUTransferBufferUsage.SDL_GPU_TRANSFERBUFFERUSAGE_DOWNLOAD
    info.size = sizeInBytes
    SDL_CreateGPUTransferBuffer(device.toCPointer(), info.ptr).toLong()
}

internal actual fun platformDownloadTexture(pass: Long, texture: Long, width: Int, height: Int, buffer: Long) {
    memScoped {
        val region = alloc<SDL_GPUTextureRegion>().zeroed()
        region.texture = texture.toCPointer()
        region.w = width.toUInt()
        region.h = height.toUInt()
        region.d = 1u
        val destination = alloc<SDL_GPUTextureTransferInfo>().zeroed()
        destination.transfer_buffer = buffer.toCPointer()
        destination.pixels_per_row = width.toUInt()
        destination.rows_per_layer = height.toUInt()
        SDL_DownloadFromGPUTexture(pass.toCPointer(), region.ptr, destination.ptr)
    }
}

internal actual fun platformReadTransferBuffer(device: Long, buffer: Long, destination: ByteArray): Boolean {
    val mapped = SDL_MapGPUTransferBuffer(device.toCPointer(), buffer.toCPointer(), false) ?: return false
    try {
        destination.usePinned { pinned -> memcpy(pinned.addressOf(0), mapped, destination.size.convert()) }
    } finally {
        SDL_UnmapGPUTransferBuffer(device.toCPointer(), buffer.toCPointer())
    }
    return true
}
