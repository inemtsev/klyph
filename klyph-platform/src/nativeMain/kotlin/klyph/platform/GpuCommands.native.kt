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

/**
 * Waits for the next swapchain texture of [window] and returns it, or `null` when the window
 * cannot be drawn to right now, such as while it is minimized. The texture is valid until this
 * command buffer is submitted.
 *
 * @throws SdlException if the swapchain cannot be acquired.
 */
@KlyphPlatformApi
public fun CommandBuffer.acquireSwapchainTexture(window: Window): GpuTexture? {
    val texture = CommandScratch.swapchainTexture
    val width = CommandScratch.swapchainWidth
    val height = CommandScratch.swapchainHeight
    texture.value = null
    width.value = 0u
    height.value = 0u
    if (!SDL_WaitAndAcquireGPUSwapchainTexture(handle, window.handle, texture.ptr, width.ptr, height.ptr)) {
        sdlFailure("SDL_WaitAndAcquireGPUSwapchainTexture")
    }
    // Frame capture reads back no more than this, whatever size the caller believes the window has.
    window.swapchainTexture = texture.value
    window.swapchainWidth = width.value.toInt()
    window.swapchainHeight = height.value.toInt()
    return texture.value?.let { GpuTexture(it.toLong()) }
}

/**
 * Begins a copy pass for uploads.
 *
 * @throws SdlException if the pass cannot be started.
 */
@KlyphPlatformApi
public fun CommandBuffer.beginCopyPass(): CopyPass =
    CopyPass((SDL_BeginGPUCopyPass(handle) ?: sdlFailure("SDL_BeginGPUCopyPass")).toLong())

/**
 * Copies [sizeInBytes] bytes from [source] at [sourceOffset] into [destination] at [destinationOffset].
 * Pass the `Int` parameters by name.
 */
@KlyphPlatformApi
public fun CopyPass.uploadToBuffer(
    source: TransferBuffer,
    destination: GpuBuffer,
    sizeInBytes: Int,
    cycle: Cycle,
    sourceOffset: Int = 0,
    destinationOffset: Int = 0,
) {
    val location = CommandScratch.bufferLocation
    location.transfer_buffer = source.handle
    location.offset = sourceOffset.toUInt()
    val region = CommandScratch.bufferRegion
    region.buffer = destination.handle
    region.offset = destinationOffset.toUInt()
    region.size = sizeInBytes.toUInt()
    SDL_UploadToGPUBuffer(handle, location.ptr, region.ptr, cycle == Cycle.CYCLE)
}

/**
 * Copies tightly packed texels for a [width] by [height] rectangle from [source] at
 * [sourceOffset] into [destination], with the rectangle's top-left corner at texel [x], [y] of
 * [destination]. With [x] and [y] at 0 and the texture's own size it fills the whole texture.
 * The rectangle must lie inside [destination]; SDL does not check it. Pass the `Int` parameters
 * after the first pair by name.
 *
 * @throws IllegalArgumentException if [width] or [height] is not positive, or [sourceOffset], [x]
 *   or [y] is negative.
 */
// The size and the corner are two conventional pairs, which API_STYLE section 3 lets a function take beyond five parameters.
@Suppress("LongParameterList")
@KlyphPlatformApi
public fun CopyPass.uploadToTexture(
    source: TransferBuffer,
    destination: GpuTexture,
    width: Int,
    height: Int,
    sourceOffset: Int = 0,
    x: Int = 0,
    y: Int = 0,
) {
    require(width > 0) { "Upload width $width is not positive." }
    require(height > 0) { "Upload height $height is not positive." }
    require(sourceOffset >= 0) { "Upload source offset $sourceOffset is negative." }
    require(x >= 0 && y >= 0) { "Upload corner ($x, $y) is negative." }
    val transfer = CommandScratch.textureTransfer
    transfer.transfer_buffer = source.handle
    transfer.offset = sourceOffset.toUInt()
    transfer.pixels_per_row = width.toUInt()
    transfer.rows_per_layer = height.toUInt()
    val region = CommandScratch.textureRegion
    region.texture = destination.handle
    region.x = x.toUInt()
    region.y = y.toUInt()
    region.w = width.toUInt()
    region.h = height.toUInt()
    region.d = 1u
    SDL_UploadToGPUTexture(handle, transfer.ptr, region.ptr, false)
}

/**
 * Copies [width] by [height] texels from [source] to [destination] with nearest filtering,
 * replacing the destination's previous contents. Must be called outside a render or copy pass.
 *
 * @throws IllegalArgumentException if [width] or [height] is not positive.
 */
@KlyphPlatformApi
public fun CommandBuffer.blit(source: GpuTexture, destination: GpuTexture, width: Int, height: Int) {
    require(width > 0 && height > 0) { "Blit size ${width}x$height is not positive." }
    val info = CommandScratch.blitInfo
    info.source.texture = source.handle
    info.source.w = width.toUInt()
    info.source.h = height.toUInt()
    info.destination.texture = destination.handle
    info.destination.w = width.toUInt()
    info.destination.h = height.toUInt()
    info.load_op = SDL_GPULoadOp.SDL_GPU_LOADOP_DONT_CARE
    info.filter = SDL_GPUFilter.SDL_GPU_FILTER_NEAREST
    SDL_BlitGPUTexture(handle, info.ptr)
}

/**
 * Begins a render pass that clears [target] to [clearColor] and keeps whatever is drawn into it.
 * Pass [Cycle.CYCLE] for reusable offscreen targets so back-to-back frames do not stall on each other.
 *
 * @throws SdlException if the pass cannot be started.
 */
@KlyphPlatformApi
public fun CommandBuffer.beginRenderPass(
    target: GpuTexture,
    clearColor: Color,
    cycle: Cycle = Cycle.KEEP,
): RenderPass {
    val info = CommandScratch.colorTarget
    info.texture = target.handle
    info.clear_color.r = clearColor.red
    info.clear_color.g = clearColor.green
    info.clear_color.b = clearColor.blue
    info.clear_color.a = clearColor.alpha
    info.load_op = SDL_GPULoadOp.SDL_GPU_LOADOP_CLEAR
    info.store_op = SDL_GPUStoreOp.SDL_GPU_STOREOP_STORE
    info.cycle = cycle == Cycle.CYCLE
    return RenderPass((SDL_BeginGPURenderPass(handle, info.ptr, 1u, null) ?: sdlFailure("SDL_BeginGPURenderPass")).toLong())
}

/**
 * Copies [floats] into vertex uniform [slot] for the draws that follow. Sizes are limited by the
 * backend; a 4x4 matrix is always fine.
 */
@KlyphPlatformApi
public fun CommandBuffer.pushVertexUniforms(slot: Int, floats: FloatArray) {
    val size = floats.size
    if (size <= CommandScratch.MAX_INLINE_UNIFORM_FLOATS) {
        val scratch = CommandScratch.uniformFloats
        for (i in 0 until size) scratch[i] = floats[i]
        SDL_PushGPUVertexUniformData(handle, slot.toUInt(), scratch, (size * 4).convert())
    } else {
        floats.usePinned { pinned ->
            SDL_PushGPUVertexUniformData(handle, slot.toUInt(), pinned.addressOf(0), (size * 4).convert())
        }
    }
}

/** Makes [pipeline] current for the draws that follow. */
@KlyphPlatformApi
public fun RenderPass.bind(pipeline: GraphicsPipeline) {
    SDL_BindGPUGraphicsPipeline(handle, pipeline.handle)
}

/** Binds [buffer] as vertex storage buffer [slot]. */
@KlyphPlatformApi
public fun RenderPass.bindVertexStorageBuffer(slot: Int, buffer: GpuBuffer) {
    val slotBuffer = CommandScratch.storageBufferSlot
    slotBuffer.value = buffer.handle
    SDL_BindGPUVertexStorageBuffers(handle, slot.toUInt(), slotBuffer.ptr, 1u)
}

/** Binds [texture] with [sampler] as fragment sampler [slot]. */
@KlyphPlatformApi
public fun RenderPass.bindFragmentSampler(slot: Int, texture: GpuTexture, sampler: Sampler) {
    val binding = CommandScratch.samplerBinding
    binding.texture = texture.handle
    binding.sampler = sampler.handle
    SDL_BindGPUFragmentSamplers(handle, slot.toUInt(), binding.ptr, 1u)
}

/** Draws [vertexCount] vertices starting at [firstVertex] with the bound pipeline. Pass the `Int` parameters by name. */
@KlyphPlatformApi
public fun RenderPass.draw(vertexCount: Int, firstVertex: Int = 0) {
    SDL_DrawGPUPrimitives(handle, vertexCount.toUInt(), 1u, firstVertex.toUInt(), 0u)
}
