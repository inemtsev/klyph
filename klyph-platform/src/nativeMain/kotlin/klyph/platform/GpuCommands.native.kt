// The actual functions of GpuCommands.kt's expects, the pointer views of the passes and the scratch structs recording reuses.
@file:Suppress("MatchingDeclarationName", "TooManyFunctions")

package klyph.platform

import cnames.structs.SDL_GPUBuffer
import cnames.structs.SDL_GPUCopyPass
import cnames.structs.SDL_GPURenderPass
import cnames.structs.SDL_GPUTexture
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.convert
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import sdl3.SDL_BeginGPUCopyPass
import sdl3.SDL_BeginGPURenderPass
import sdl3.SDL_BindGPUFragmentSamplers
import sdl3.SDL_BindGPUGraphicsPipeline
import sdl3.SDL_BindGPUVertexStorageBuffers
import sdl3.SDL_BlitGPUTexture
import sdl3.SDL_DrawGPUPrimitives
import sdl3.SDL_EndGPUCopyPass
import sdl3.SDL_EndGPURenderPass
import sdl3.SDL_GPUBlitInfo
import sdl3.SDL_GPUBufferRegion
import sdl3.SDL_GPUColorTargetInfo
import sdl3.SDL_GPUFilter
import sdl3.SDL_GPULoadOp
import sdl3.SDL_GPUStoreOp
import sdl3.SDL_GPUTextureRegion
import sdl3.SDL_GPUTextureSamplerBinding
import sdl3.SDL_GPUTextureTransferInfo
import sdl3.SDL_GPUTransferBufferLocation
import sdl3.SDL_PushGPUVertexUniformData
import sdl3.SDL_Rect
import sdl3.SDL_UploadToGPUBuffer
import sdl3.SDL_UploadToGPUTexture
import sdl3.SDL_WaitAndAcquireGPUSwapchainTexture

/**
 * Process-wide native scratch structs reused by single-threaded SDL_GPU command recording so
 * per-frame and per-draw calls do not enter `memScoped` or call `malloc`/`free`.
 */
internal object CommandScratch {
    val swapchainTexture = nativeHeap.allocPointerTo<SDL_GPUTexture>()
    val swapchainWidth = nativeHeap.alloc<UIntVar>()
    val swapchainHeight = nativeHeap.alloc<UIntVar>()
    val bufferLocation = nativeHeap.alloc<SDL_GPUTransferBufferLocation>().zeroed()
    val bufferRegion = nativeHeap.alloc<SDL_GPUBufferRegion>().zeroed()
    val textureTransfer = nativeHeap.alloc<SDL_GPUTextureTransferInfo>().zeroed()
    val textureRegion = nativeHeap.alloc<SDL_GPUTextureRegion>().zeroed()
    val blitInfo = nativeHeap.alloc<SDL_GPUBlitInfo>().zeroed()
    val colorTarget = nativeHeap.alloc<SDL_GPUColorTargetInfo>().zeroed()
    val storageBufferSlot = nativeHeap.allocPointerTo<SDL_GPUBuffer>()
    val samplerBinding = nativeHeap.alloc<SDL_GPUTextureSamplerBinding>().zeroed()
    val scissor = nativeHeap.alloc<SDL_Rect>().zeroed()
    val uniformFloats = nativeHeap.allocArray<FloatVar>(MAX_INLINE_UNIFORM_FLOATS)
    val uniformUInts = nativeHeap.allocArray<UIntVar>(4).also {
        for (i in 0 until 4) it[i] = 0u
    }

    const val MAX_INLINE_UNIFORM_FLOATS = 20
}

/** The native copy pass. */
internal val CopyPass.handle: CPointer<SDL_GPUCopyPass>
    get() = address.toCPointer()!!

/** The native render pass. */
internal val RenderPass.handle: CPointer<SDL_GPURenderPass>
    get() = address.toCPointer()!!

internal actual fun platformEndCopyPass(pass: Long) {
    SDL_EndGPUCopyPass(pass.toCPointer())
}

internal actual fun platformEndRenderPass(pass: Long) {
    SDL_EndGPURenderPass(pass.toCPointer())
}

internal actual fun platformAcquireSwapchainTexture(commands: Long, window: Window): Boolean {
    val texture = CommandScratch.swapchainTexture
    val width = CommandScratch.swapchainWidth
    val height = CommandScratch.swapchainHeight
    texture.value = null
    width.value = 0u
    height.value = 0u
    if (!SDL_WaitAndAcquireGPUSwapchainTexture(commands.toCPointer(), window.handle, texture.ptr, width.ptr, height.ptr)) {
        return false
    }
    // Frame capture reads back no more than this, whatever size the caller believes the window has.
    window.swapchainAddress = texture.value.toLong()
    window.swapchainWidth = width.value.toInt()
    window.swapchainHeight = height.value.toInt()
    return true
}

internal actual fun platformBeginCopyPass(commands: Long): Long = SDL_BeginGPUCopyPass(commands.toCPointer()).toLong()

@Suppress("LongParameterList")
internal actual fun platformUploadToBuffer(
    pass: Long,
    source: Long,
    destination: Long,
    sizeInBytes: Int,
    cycle: Cycle,
    sourceOffset: Int,
    destinationOffset: Int,
) {
    val location = CommandScratch.bufferLocation
    location.transfer_buffer = source.toCPointer()
    location.offset = sourceOffset.toUInt()
    val region = CommandScratch.bufferRegion
    region.buffer = destination.toCPointer()
    region.offset = destinationOffset.toUInt()
    region.size = sizeInBytes.toUInt()
    SDL_UploadToGPUBuffer(pass.toCPointer(), location.ptr, region.ptr, cycle == Cycle.CYCLE)
}

@Suppress("LongParameterList")
internal actual fun platformUploadToTexture(
    pass: Long,
    source: Long,
    destination: Long,
    width: Int,
    height: Int,
    sourceOffset: Int,
    x: Int,
    y: Int,
) {
    val transfer = CommandScratch.textureTransfer
    transfer.transfer_buffer = source.toCPointer()
    transfer.offset = sourceOffset.toUInt()
    transfer.pixels_per_row = width.toUInt()
    transfer.rows_per_layer = height.toUInt()
    val region = CommandScratch.textureRegion
    region.texture = destination.toCPointer()
    region.x = x.toUInt()
    region.y = y.toUInt()
    region.w = width.toUInt()
    region.h = height.toUInt()
    region.d = 1u
    SDL_UploadToGPUTexture(pass.toCPointer(), transfer.ptr, region.ptr, false)
}

internal actual fun platformBlit(commands: Long, source: Long, destination: Long, width: Int, height: Int) {
    val info = CommandScratch.blitInfo
    info.source.texture = source.toCPointer()
    info.source.w = width.toUInt()
    info.source.h = height.toUInt()
    info.destination.texture = destination.toCPointer()
    info.destination.w = width.toUInt()
    info.destination.h = height.toUInt()
    info.load_op = SDL_GPULoadOp.SDL_GPU_LOADOP_DONT_CARE
    info.filter = SDL_GPUFilter.SDL_GPU_FILTER_NEAREST
    SDL_BlitGPUTexture(commands.toCPointer(), info.ptr)
}

internal actual fun platformBeginRenderPass(commands: Long, target: Long, clearColor: Color, cycle: Cycle): Long {
    val info = CommandScratch.colorTarget
    info.texture = target.toCPointer()
    info.clear_color.r = clearColor.red
    info.clear_color.g = clearColor.green
    info.clear_color.b = clearColor.blue
    info.clear_color.a = clearColor.alpha
    info.load_op = SDL_GPULoadOp.SDL_GPU_LOADOP_CLEAR
    info.store_op = SDL_GPUStoreOp.SDL_GPU_STOREOP_STORE
    info.cycle = cycle == Cycle.CYCLE
    return SDL_BeginGPURenderPass(commands.toCPointer(), info.ptr, 1u, null).toLong()
}

internal actual fun platformPushVertexUniforms(commands: Long, slot: Int, floats: FloatArray) {
    val size = floats.size
    if (size <= CommandScratch.MAX_INLINE_UNIFORM_FLOATS) {
        val scratch = CommandScratch.uniformFloats
        for (i in 0 until size) scratch[i] = floats[i]
        SDL_PushGPUVertexUniformData(commands.toCPointer(), slot.toUInt(), scratch, (size * 4).convert())
    } else {
        floats.usePinned { pinned ->
            SDL_PushGPUVertexUniformData(commands.toCPointer(), slot.toUInt(), pinned.addressOf(0), (size * 4).convert())
        }
    }
}

internal actual fun platformBindPipeline(pass: Long, pipeline: Long) {
    SDL_BindGPUGraphicsPipeline(pass.toCPointer(), pipeline.toCPointer())
}

internal actual fun platformBindVertexStorageBuffer(pass: Long, slot: Int, buffer: Long) {
    val slotBuffer = CommandScratch.storageBufferSlot
    slotBuffer.value = buffer.toCPointer()
    SDL_BindGPUVertexStorageBuffers(pass.toCPointer(), slot.toUInt(), slotBuffer.ptr, 1u)
}

internal actual fun platformBindFragmentSampler(pass: Long, slot: Int, texture: Long, sampler: Long) {
    val binding = CommandScratch.samplerBinding
    binding.texture = texture.toCPointer()
    binding.sampler = sampler.toCPointer()
    SDL_BindGPUFragmentSamplers(pass.toCPointer(), slot.toUInt(), binding.ptr, 1u)
}

internal actual fun platformDraw(pass: Long, vertexCount: Int, firstVertex: Int) {
    SDL_DrawGPUPrimitives(pass.toCPointer(), vertexCount.toUInt(), 1u, firstVertex.toUInt(), 0u)
}
