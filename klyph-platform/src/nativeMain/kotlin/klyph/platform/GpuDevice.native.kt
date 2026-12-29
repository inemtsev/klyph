// The actual functions of GpuDevice.kt's expects and the pointer views of the device, its command buffers and fences.
@file:Suppress("TooManyFunctions")

package klyph.platform

import cnames.structs.SDL_GPUCommandBuffer
import cnames.structs.SDL_GPUDevice
import cnames.structs.SDL_GPUFence
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import sdl3.SDL_AcquireGPUCommandBuffer
import sdl3.SDL_CancelGPUCommandBuffer
import sdl3.SDL_ClaimWindowForGPUDevice
import sdl3.SDL_CreateGPUDevice
import sdl3.SDL_DestroyGPUDevice
import sdl3.SDL_GPUPresentMode
import sdl3.SDL_GPUSwapchainComposition
import sdl3.SDL_GPUTextureFormat
import sdl3.SDL_GetGPUDeviceDriver
import sdl3.SDL_GetGPUShaderFormats
import sdl3.SDL_GetGPUSwapchainTextureFormat
import sdl3.SDL_PushGPUVertexUniformData
import sdl3.SDL_ReleaseWindowFromGPUDevice
import sdl3.SDL_SetGPUScissor
import sdl3.SDL_SetGPUSwapchainParameters
import sdl3.SDL_SubmitGPUCommandBuffer
import sdl3.SDL_SubmitGPUCommandBufferAndAcquireFence
import sdl3.SDL_WaitForGPUFences
import sdl3.SDL_WindowSupportsGPUPresentMode

/** SDL's constant for this format, which shared code holds as a number. */
internal val TextureFormat.sdl: SDL_GPUTextureFormat
    get() = SDL_GPUTextureFormat.entries.first { it.value == raw }

/** SDL's constant for this mode, which shared code holds as a number. */
private val PresentMode.sdl: SDL_GPUPresentMode
    get() = SDL_GPUPresentMode.entries.first { it.value == raw }

/** The native command buffer. */
internal val CommandBuffer.handle: CPointer<SDL_GPUCommandBuffer>
    get() = address.toCPointer()!!

/** The native fence. */
internal val GpuFence.handle: CPointer<SDL_GPUFence>
    get() = address.toCPointer()!!

internal actual fun platformSubmitCommandBuffer(commands: Long): Boolean = SDL_SubmitGPUCommandBuffer(commands.toCPointer())

internal actual fun platformSubmitCommandBufferAndAcquireFence(commands: Long): Long =
    SDL_SubmitGPUCommandBufferAndAcquireFence(commands.toCPointer()).toLong()

internal actual fun platformCancelCommandBuffer(commands: Long): Boolean = SDL_CancelGPUCommandBuffer(commands.toCPointer())

/** The native device. */
internal val GpuDevice.handle: CPointer<SDL_GPUDevice>
    get() = address.toCPointer()!!

internal actual fun platformCreateGpuDevice(bits: UInt, validation: Boolean): Long =
    SDL_CreateGPUDevice(bits, validation, null).toLong()

internal actual fun platformDestroyGpuDevice(device: Long) {
    SDL_DestroyGPUDevice(device.toCPointer())
}

internal actual fun platformGpuDriverName(device: Long): String? = SDL_GetGPUDeviceDriver(device.toCPointer())?.toKString()

internal actual fun platformGpuShaderFormats(device: Long): UInt = SDL_GetGPUShaderFormats(device.toCPointer())

internal actual fun platformClaimWindow(device: Long, window: Long): Boolean =
    SDL_ClaimWindowForGPUDevice(device.toCPointer(), window.toCPointer())

internal actual fun platformUnclaimWindow(device: Long, window: Long) {
    SDL_ReleaseWindowFromGPUDevice(device.toCPointer(), window.toCPointer())
}

internal actual fun platformSetPresentMode(device: Long, window: Long, mode: PresentMode): Boolean {
    val composition = SDL_GPUSwapchainComposition.SDL_GPU_SWAPCHAINCOMPOSITION_SDR
    return SDL_SetGPUSwapchainParameters(device.toCPointer(), window.toCPointer(), composition, mode.sdl)
}

internal actual fun platformSupportsPresentMode(device: Long, window: Long, mode: PresentMode): Boolean =
    SDL_WindowSupportsGPUPresentMode(device.toCPointer(), window.toCPointer(), mode.sdl)

internal actual fun platformSwapchainFormat(device: Long, window: Long): UInt =
    SDL_GetGPUSwapchainTextureFormat(device.toCPointer(), window.toCPointer()).value

internal actual fun platformAcquireCommandBuffer(device: Long): Long = SDL_AcquireGPUCommandBuffer(device.toCPointer()).toLong()

internal actual fun platformAllocateFenceSlot(): Long = nativeHeap.allocPointerTo<SDL_GPUFence>().ptr.toLong()

internal actual fun platformFreeFenceSlot(slot: Long) {
    nativeHeap.free(slot.toCPointer<CPointerVar<SDL_GPUFence>>()!!.rawValue)
}

internal actual fun platformWaitForFence(device: Long, slot: Long, fence: Long): Boolean {
    val fences = slot.toCPointer<CPointerVar<SDL_GPUFence>>()!!
    fences.pointed.value = fence.toCPointer()
    return SDL_WaitForGPUFences(device.toCPointer(), true, fences, 1u)
}

internal actual fun platformPushVertexUniformUInt(commands: Long, slot: Int, value: Int) {
    val scratch = CommandScratch.uniformUInts
    scratch[0] = value.toUInt()
    SDL_PushGPUVertexUniformData(commands.toCPointer(), slot.toUInt(), scratch, 16u)
}

internal actual fun platformSetScissor(pass: Long, x: Int, y: Int, width: Int, height: Int) {
    val rect = CommandScratch.scissor
    rect.x = x
    rect.y = y
    rect.w = width
    rect.h = height
    SDL_SetGPUScissor(pass.toCPointer(), rect.ptr)
}
