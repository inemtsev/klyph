package klyph.platform

import cnames.structs.SDL_GPUCommandBuffer
import cnames.structs.SDL_GPUDevice
import cnames.structs.SDL_GPUFence
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import sdl3.SDL_AcquireGPUCommandBuffer
import sdl3.SDL_CancelGPUCommandBuffer
import sdl3.SDL_ClaimWindowForGPUDevice
import sdl3.SDL_CreateGPUDevice
import sdl3.SDL_DestroyGPUDevice
import sdl3.SDL_GPUPresentMode
import sdl3.SDL_GPUSwapchainComposition
import sdl3.SDL_GPUTextureFormat
import sdl3.SDL_GPU_SHADERFORMAT_DXIL
import sdl3.SDL_GPU_SHADERFORMAT_MSL
import sdl3.SDL_GPU_SHADERFORMAT_SPIRV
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

/**
 * Compiled shader formats a [GpuDevice] can consume. Which one is used depends on the backend
 * SDL picks: SPIR-V for Vulkan, DXIL for Direct3D 12, MSL for Metal.
 */
@KlyphPlatformApi
public enum class ShaderFormat(internal val bit: UInt) {
    /** SPIR-V, for Vulkan. */
    SPIRV(SDL_GPU_SHADERFORMAT_SPIRV),

    /** DXIL, for Direct3D 12. */
    DXIL(SDL_GPU_SHADERFORMAT_DXIL),

    /** Metal Shading Language source, for Metal. */
    MSL(SDL_GPU_SHADERFORMAT_MSL),
}

/**
 * Whether the GPU backend runs its validation layer. Validation reports API misuse at a large
 * performance cost, so enable it in development builds only.
 */
public enum class GpuValidation {
    /** The backend checks every call and reports misuse. */
    ENABLED,

    /** The backend runs without its validation layer. */
    DISABLED,
}

/**
 * How frames are handed to the display.
 */
public enum class PresentMode(internal val raw: SDL_GPUPresentMode) {
    /** Waits for the display's refresh. Never tears, caps the frame rate. */
    VSYNC(SDL_GPUPresentMode.SDL_GPU_PRESENTMODE_VSYNC),

    /** Presents as soon as a frame is ready. May tear. Use for benchmarks. */
    IMMEDIATE(SDL_GPUPresentMode.SDL_GPU_PRESENTMODE_IMMEDIATE),

    /** Keeps the newest frame and presents it at the next refresh. Not supported everywhere. */
    MAILBOX(SDL_GPUPresentMode.SDL_GPU_PRESENTMODE_MAILBOX),
}

/**
 * Pixel format of a GPU texture, as chosen by SDL for a swapchain or requested for a created texture.
 */
@KlyphPlatformApi
public value class TextureFormat internal constructor(internal val raw: SDL_GPUTextureFormat) {
    override fun toString(): String = "TextureFormat(${raw.name})"

    /** Holds the supported texture formats. */
    public companion object {
        /** Four 8-bit channels, red first, not sRGB-encoded. */
        public val RGBA8: TextureFormat = TextureFormat(SDL_GPUTextureFormat.SDL_GPU_TEXTUREFORMAT_R8G8B8A8_UNORM)
    }
}

/**
 * A GPU device. Create one with the [GpuDevice] factory, [claim] a window to present into, and
 * [close] it after releasing every window and GPU resource created from it.
 *
 * Samples live in the sandbox because they need a display.
 */
@KlyphPlatformApi
public class GpuDevice internal constructor(internal val handle: CPointer<SDL_GPUDevice>) : AutoCloseable {
    /** Name of the backend SDL chose, such as `metal`, `vulkan` or `direct3d12`. */
    public val driverName: String = SDL_GetGPUDeviceDriver(handle)?.toKString() ?: "unknown"

    /** Shader formats the chosen backend accepts; on every current backend exactly one. */
    public val shaderFormats: Set<ShaderFormat> = SDL_GetGPUShaderFormats(handle).let { bits ->
        ShaderFormat.entries.filterTo(LinkedHashSet()) { bits and it.bit != 0u }
    }

    /**
     * Creates a swapchain for [window] so this device can present into it.
     *
     * @throws SdlException if the window cannot be claimed.
     */
    public fun claim(window: Window) {
        if (!SDL_ClaimWindowForGPUDevice(handle, window.handle)) sdlFailure("SDL_ClaimWindowForGPUDevice")
    }

    /** Undoes [claim]: destroys the swapchain of a [window] claimed earlier. */
    public fun unclaim(window: Window) {
        SDL_ReleaseWindowFromGPUDevice(handle, window.handle)
    }

    /**
     * Changes how frames are presented into a claimed [window].
     *
     * @throws SdlException if the mode is not supported for this window.
     */
    public fun setPresentMode(window: Window, mode: PresentMode) {
        val composition = SDL_GPUSwapchainComposition.SDL_GPU_SWAPCHAINCOMPOSITION_SDR
        if (!SDL_SetGPUSwapchainParameters(handle, window.handle, composition, mode.raw)) {
            sdlFailure("SDL_SetGPUSwapchainParameters")
        }
    }

    /** Returns `true` if a claimed [window] can present with [mode]. */
    public fun supportsPresentMode(window: Window, mode: PresentMode): Boolean =
        SDL_WindowSupportsGPUPresentMode(handle, window.handle, mode.raw)

    /** Returns the pixel format of the swapchain of a claimed [window]. Pipelines that draw into it must match. */
    public fun swapchainFormat(window: Window): TextureFormat =
        TextureFormat(SDL_GetGPUSwapchainTextureFormat(handle, window.handle))

    /**
     * Returns a command buffer to record one frame's work into. Every acquired buffer must be
     * submitted with [CommandBuffer.submit].
     *
     * @throws SdlException if no command buffer is available.
     */
    public fun acquireCommandBuffer(): CommandBuffer =
        CommandBuffer(SDL_AcquireGPUCommandBuffer(handle) ?: sdlFailure("SDL_AcquireGPUCommandBuffer"))

    private var isClosed = false
    private var uploadStaging: TransferBuffer? = null
    private var uploadStagingSize: Int = 0
    internal val fenceSlot = nativeHeap.allocPointerTo<SDL_GPUFence>()

    internal fun ensureUploadStaging(sizeInBytes: Int): TransferBuffer {
        val current = uploadStaging
        if (current != null && sizeInBytes <= uploadStagingSize) return current
        var grown = if (uploadStagingSize > 0) uploadStagingSize else INITIAL_UPLOAD_STAGING_BYTES
        while (grown < sizeInBytes) grown *= 2
        val created = createTransferBuffer(grown)
        current?.let { release(it) }
        uploadStaging = created
        uploadStagingSize = grown
        return created
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        uploadStaging?.let { release(it) }
        uploadStaging = null
        uploadStagingSize = 0
        nativeHeap.free(fenceSlot.rawPtr)
        SDL_DestroyGPUDevice(handle)
    }

    override fun toString(): String = "GpuDevice(driver=$driverName)"

    private companion object {
        const val INITIAL_UPLOAD_STAGING_BYTES = 256 * 1024
    }
}

/**
 * Creates a GPU device that accepts shaders in any of [shaderFormats]. Pass every format you ship
 * so SDL can pick a backend on each platform.
 *
 * @throws IllegalArgumentException if [shaderFormats] is empty.
 * @throws SdlException if no backend supports the formats.
 */
@KlyphPlatformApi
public fun GpuDevice(shaderFormats: Set<ShaderFormat>, validation: GpuValidation = GpuValidation.DISABLED): GpuDevice {
    require(shaderFormats.isNotEmpty()) { "Shader format set is empty; at least one format is required." }
    var bits = 0u
    for (format in shaderFormats) bits = bits or format.bit
    val handle = SDL_CreateGPUDevice(bits, validation == GpuValidation.ENABLED, null)
        ?: sdlFailure("SDL_CreateGPUDevice")
    return GpuDevice(handle)
}

/**
 * One frame's recorded GPU work. Acquire with [GpuDevice.acquireCommandBuffer] and finish with [submit].
 */
@KlyphPlatformApi
public value class CommandBuffer internal constructor(internal val handle: CPointer<SDL_GPUCommandBuffer>) {
    /**
     * Sends the recorded work to the GPU. The buffer must not be used afterwards.
     *
     * @throws SdlException if submission fails.
     */
    public fun submit() {
        if (!SDL_SubmitGPUCommandBuffer(handle)) sdlFailure("SDL_SubmitGPUCommandBuffer")
    }

    /**
     * Sends the recorded work to the GPU and returns a fence that signals when it has finished.
     * Release the fence with `GpuDevice.release(fence)` after waiting on it.
     *
     * @throws SdlException if submission fails.
     */
    public fun submitAndAcquireFence(): GpuFence =
        GpuFence(SDL_SubmitGPUCommandBufferAndAcquireFence(handle) ?: sdlFailure("SDL_SubmitGPUCommandBufferAndAcquireFence"))

    /**
     * Discards this command buffer without sending it to the GPU. Valid only before a swapchain
     * texture has been acquired into it, or when acquisition returned `null`.
     *
     * @throws SdlException if cancellation fails.
     */
    public fun cancel() {
        if (!SDL_CancelGPUCommandBuffer(handle)) sdlFailure("SDL_CancelGPUCommandBuffer")
    }

    override fun toString(): String = "CommandBuffer"
}

/**
 * Pushes a single 16-byte padded `uint` [value] into vertex uniform [slot] without allocating.
 */
@KlyphPlatformApi
public fun CommandBuffer.pushVertexUniformUInt(slot: Int, value: Int) {
    val scratch = CommandScratch.uniformUInts
    scratch[0] = value.toUInt()
    SDL_PushGPUVertexUniformData(handle, slot.toUInt(), scratch, 16u)
}

/**
 * Limits the draws that follow in this pass to the rectangle of [width] by [height] pixels whose
 * top-left corner is at pixel ([x], [y]) of the target; nothing is drawn outside it. A pass starts
 * with the whole target. The rectangle must lie inside the target; SDL does not check it. A
 * negative corner or size is refused.
 *
 * @throws IllegalArgumentException if [x] or [y] is negative, or [width] or [height] is.
 */
@KlyphPlatformApi
public fun RenderPass.setScissor(x: Int, y: Int, width: Int, height: Int) {
    require(x >= 0 && y >= 0) { "Scissor corner ($x, $y) is negative." }
    require(width >= 0 && height >= 0) { "Scissor size ${width}x$height is negative." }
    val rect = CommandScratch.scissor
    rect.x = x
    rect.y = y
    rect.w = width
    rect.h = height
    SDL_SetGPUScissor(handle, rect.ptr)
}

/**
 * Signals when submitted GPU work completes. Obtain from [CommandBuffer.submitAndAcquireFence].
 */
@KlyphPlatformApi
public value class GpuFence internal constructor(internal val handle: CPointer<SDL_GPUFence>) {
    override fun toString(): String = "GpuFence"
}

/**
 * Blocks until the work behind [fence] has finished on the GPU.
 *
 * @throws SdlException if waiting fails.
 */
@KlyphPlatformApi
public fun GpuDevice.waitFor(fence: GpuFence) {
    fenceSlot.value = fence.handle
    if (!SDL_WaitForGPUFences(handle, true, fenceSlot.ptr, 1u)) sdlFailure("SDL_WaitForGPUFences")
}

