// The internal expect functions that do the recording's native work are kept in its file, beside the functions that call them.
@file:Suppress("TooManyFunctions")

package klyph.platform

import kotlin.jvm.JvmInline

/**
 * A copy pass that is being recorded. Uploads go here, before any render pass of the frame.
 */
@KlyphPlatformApi
@JvmInline
public value class CopyPass internal constructor(
    /** The address of the native pass. */
    internal val address: Long,
) {
    /** Finishes the pass. */
    public fun end() {
        platformEndCopyPass(address)
    }

    override fun toString(): String = "CopyPass"
}

/**
 * A render pass that is being recorded. Call [end] before recording anything else.
 */
@KlyphPlatformApi
@JvmInline
public value class RenderPass internal constructor(
    /** The address of the native pass. */
    internal val address: Long,
) {
    /** Finishes the pass. */
    public fun end() {
        platformEndRenderPass(address)
    }

    override fun toString(): String = "RenderPass"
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
    val texture = acquireSwapchainAddress(window)
    return if (texture == 0L) null else GpuTexture(texture)
}

/**
 * Waits for the next swapchain texture of [window] and returns it, or returns what [onUnavailable]
 * returns when the window cannot be drawn to right now, such as while it is minimized. It is
 * [acquireSwapchainTexture] for a call in every frame: on the JVM a `GpuTexture?` is an object of
 * its own, and this makes none. The texture is valid until this command buffer is submitted.
 *
 * @throws SdlException if the swapchain cannot be acquired.
 */
@KlyphPlatformApi
public inline fun CommandBuffer.acquireSwapchainTextureOrElse(window: Window, onUnavailable: () -> GpuTexture): GpuTexture {
    val texture = acquireSwapchainAddress(window)
    return if (texture == 0L) onUnavailable() else GpuTexture(texture)
}

/** Waits for the next swapchain texture of [window] and returns its address, or 0 when there is none to draw into. */
@PublishedApi
internal fun CommandBuffer.acquireSwapchainAddress(window: Window): Long {
    if (!platformAcquireSwapchainTexture(address, window)) sdlFailure("SDL_WaitAndAcquireGPUSwapchainTexture")
    return window.swapchainAddress
}

/**
 * Begins a copy pass for uploads.
 *
 * @throws SdlException if the pass cannot be started.
 */
@KlyphPlatformApi
public fun CommandBuffer.beginCopyPass(): CopyPass {
    val pass = platformBeginCopyPass(address)
    if (pass == 0L) sdlFailure("SDL_BeginGPUCopyPass")
    return CopyPass(pass)
}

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
    platformUploadToBuffer(address, source.address, destination.address, sizeInBytes, cycle, sourceOffset, destinationOffset)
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
    platformUploadToTexture(address, source.address, destination.address, width, height, sourceOffset, x, y)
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
    platformBlit(address, source.address, destination.address, width, height)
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
    val pass = platformBeginRenderPass(address, target.address, clearColor, cycle)
    if (pass == 0L) sdlFailure("SDL_BeginGPURenderPass")
    return RenderPass(pass)
}

/**
 * Copies [floats] into vertex uniform [slot] for the draws that follow. Sizes are limited by the
 * backend; a 4x4 matrix is always fine.
 */
@KlyphPlatformApi
public fun CommandBuffer.pushVertexUniforms(slot: Int, floats: FloatArray) {
    platformPushVertexUniforms(address, slot, floats)
}

/** Makes [pipeline] current for the draws that follow. */
@KlyphPlatformApi
public fun RenderPass.bind(pipeline: GraphicsPipeline) {
    platformBindPipeline(address, pipeline.address)
}

/** Binds [buffer] as vertex storage buffer [slot]. */
@KlyphPlatformApi
public fun RenderPass.bindVertexStorageBuffer(slot: Int, buffer: GpuBuffer) {
    platformBindVertexStorageBuffer(address, slot, buffer.address)
}

/** Binds [texture] with [sampler] as fragment sampler [slot]. */
@KlyphPlatformApi
public fun RenderPass.bindFragmentSampler(slot: Int, texture: GpuTexture, sampler: Sampler) {
    platformBindFragmentSampler(address, slot, texture.address, sampler.address)
}

/** Draws [vertexCount] vertices starting at [firstVertex] with the bound pipeline. Pass the `Int` parameters by name. */
@KlyphPlatformApi
public fun RenderPass.draw(vertexCount: Int, firstVertex: Int = 0) {
    platformDraw(address, vertexCount, firstVertex)
}

/** Ends the copy pass at [pass]. */
internal expect fun platformEndCopyPass(pass: Long)

/** Ends the render pass at [pass]. */
internal expect fun platformEndRenderPass(pass: Long)

/**
 * Waits for the next swapchain texture of [window], keeps its address and size on [window], the address 0 when there
 * is none to draw into, and returns whether SDL could.
 */
internal expect fun platformAcquireSwapchainTexture(commands: Long, window: Window): Boolean

/** Returns the address of a new copy pass of [commands], or 0 when SDL cannot start it. */
internal expect fun platformBeginCopyPass(commands: Long): Long

/** Records the upload of [uploadToBuffer] into the copy pass at [pass]. */
// The two buffers, the size, the cycle and the two offsets are what the public uploadToBuffer takes.
@Suppress("LongParameterList")
internal expect fun platformUploadToBuffer(
    pass: Long,
    source: Long,
    destination: Long,
    sizeInBytes: Int,
    cycle: Cycle,
    sourceOffset: Int,
    destinationOffset: Int,
)

/** Records the upload of [uploadToTexture] into the copy pass at [pass]. */
// The two objects, the size, the offset and the corner are what the public uploadToTexture takes.
@Suppress("LongParameterList")
internal expect fun platformUploadToTexture(
    pass: Long,
    source: Long,
    destination: Long,
    width: Int,
    height: Int,
    sourceOffset: Int,
    x: Int,
    y: Int,
)

/** Records a nearest-filtered copy of [width] by [height] texels from [source] to [destination]. */
internal expect fun platformBlit(commands: Long, source: Long, destination: Long, width: Int, height: Int)

/** Returns the address of a new render pass into [target], or 0 when SDL cannot start it. */
internal expect fun platformBeginRenderPass(commands: Long, target: Long, clearColor: Color, cycle: Cycle): Long

/** Copies [floats], which are not retained, into vertex uniform [slot] of [commands]. */
internal expect fun platformPushVertexUniforms(commands: Long, slot: Int, floats: FloatArray)

/** Makes [pipeline] current in the render pass at [pass]. */
internal expect fun platformBindPipeline(pass: Long, pipeline: Long)

/** Binds [buffer] as vertex storage buffer [slot] of the render pass at [pass]. */
internal expect fun platformBindVertexStorageBuffer(pass: Long, slot: Int, buffer: Long)

/** Binds [texture] with [sampler] as fragment sampler [slot] of the render pass at [pass]. */
internal expect fun platformBindFragmentSampler(pass: Long, slot: Int, texture: Long, sampler: Long)

/** Draws [vertexCount] vertices from [firstVertex] in the render pass at [pass]. */
internal expect fun platformDraw(pass: Long, vertexCount: Int, firstVertex: Int)
