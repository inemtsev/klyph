// The internal expect functions that do the GPU device's native work are kept in its file, beside the class that calls them.
@file:Suppress("TooManyFunctions")

package klyph.platform

import klyph.platform.sdl.SDL_GPU_PRESENTMODE_IMMEDIATE
import klyph.platform.sdl.SDL_GPU_PRESENTMODE_MAILBOX
import klyph.platform.sdl.SDL_GPU_PRESENTMODE_VSYNC
import klyph.platform.sdl.SDL_GPU_SHADERFORMAT_DXIL
import klyph.platform.sdl.SDL_GPU_SHADERFORMAT_MSL
import klyph.platform.sdl.SDL_GPU_SHADERFORMAT_SPIRV
import klyph.platform.sdl.SDL_GPU_TEXTUREFORMAT_NAMES
import klyph.platform.sdl.SDL_GPU_TEXTUREFORMAT_R8G8B8A8_UNORM
import kotlin.jvm.JvmInline

/**
 * Pixel format of a GPU texture, as chosen by SDL for a swapchain or requested for a created texture.
 */
@KlyphPlatformApi
@JvmInline
public value class TextureFormat internal constructor(internal val raw: UInt) {
    override fun toString(): String = "TextureFormat(${SDL_GPU_TEXTUREFORMAT_NAMES.getOrElse(raw.toInt()) { raw.toString() }})"

    /** Holds the supported texture formats. */
    public companion object {
        /** Four 8-bit channels, red first, not sRGB-encoded. */
        public val RGBA8: TextureFormat = TextureFormat(SDL_GPU_TEXTUREFORMAT_R8G8B8A8_UNORM)
    }
}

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
public enum class PresentMode(internal val raw: UInt) {
    /** Waits for the display's refresh. Never tears, caps the frame rate. */
    VSYNC(SDL_GPU_PRESENTMODE_VSYNC),

    /** Presents as soon as a frame is ready. May tear. Use for benchmarks. */
    IMMEDIATE(SDL_GPU_PRESENTMODE_IMMEDIATE),

    /** Keeps the newest frame and presents it at the next refresh. Not supported everywhere. */
    MAILBOX(SDL_GPU_PRESENTMODE_MAILBOX),
}

/**
 * A GPU device. Create one with the [GpuDevice] factory, [claim] a window to present into, and
 * [close] it after releasing every window and GPU resource created from it.
 *
 * Samples live in the sandbox because they need a display.
 */
@KlyphPlatformApi
public class GpuDevice internal constructor(
    /** The address of the native device. */
    internal val address: Long,
) : AutoCloseable {
    /** Name of the backend SDL chose, such as `metal`, `vulkan` or `direct3d12`. */
    public val driverName: String = platformGpuDriverName(address) ?: "unknown"

    /** Shader formats the chosen backend accepts; on every current backend exactly one. */
    public val shaderFormats: Set<ShaderFormat> = platformGpuShaderFormats(address).let { bits ->
        ShaderFormat.entries.filterTo(LinkedHashSet()) { bits and it.bit != 0u }
    }

    /**
     * Creates a swapchain for [window] so this device can present into it.
     *
     * @throws SdlException if the window cannot be claimed.
     */
    public fun claim(window: Window) {
        if (!platformClaimWindow(address, window.address)) sdlFailure("SDL_ClaimWindowForGPUDevice")
    }

    /** Undoes [claim]: destroys the swapchain of a [window] claimed earlier. */
    public fun unclaim(window: Window) {
        platformUnclaimWindow(address, window.address)
    }

    /**
     * Changes how frames are presented into a claimed [window].
     *
     * @throws SdlException if the mode is not supported for this window.
     */
    public fun setPresentMode(window: Window, mode: PresentMode) {
        if (!platformSetPresentMode(address, window.address, mode)) {
            sdlFailure("SDL_SetGPUSwapchainParameters")
        }
    }

    /** Returns `true` if a claimed [window] can present with [mode]. */
    public fun supportsPresentMode(window: Window, mode: PresentMode): Boolean =
        platformSupportsPresentMode(address, window.address, mode)

    /** Returns the pixel format of the swapchain of a claimed [window]. Pipelines that draw into it must match. */
    public fun swapchainFormat(window: Window): TextureFormat =
        TextureFormat(platformSwapchainFormat(address, window.address))

    /**
     * Returns a command buffer to record one frame's work into. Every acquired buffer must be
     * submitted with [CommandBuffer.submit].
     *
     * @throws SdlException if no command buffer is available.
     */
    public fun acquireCommandBuffer(): CommandBuffer {
        val commands = platformAcquireCommandBuffer(address)
        if (commands == 0L) sdlFailure("SDL_AcquireGPUCommandBuffer")
        return CommandBuffer(commands)
    }

    private var isClosed = false
    private var uploadStaging: TransferBuffer? = null
    private var uploadStagingSize: Int = 0
    internal val fenceSlot: Long = platformAllocateFenceSlot()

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
        platformFreeFenceSlot(fenceSlot)
        platformDestroyGpuDevice(address)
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
    val address = platformCreateGpuDevice(bits, validation == GpuValidation.ENABLED)
    if (address == 0L) sdlFailure("SDL_CreateGPUDevice")
    return GpuDevice(address)
}

/**
 * One frame's recorded GPU work. Acquire with [GpuDevice.acquireCommandBuffer] and finish with [submit].
 */
@KlyphPlatformApi
@JvmInline
public value class CommandBuffer internal constructor(
    /** The address of the native command buffer. */
    internal val address: Long,
) {
    /**
     * Sends the recorded work to the GPU. The buffer must not be used afterwards.
     *
     * @throws SdlException if submission fails.
     */
    public fun submit() {
        if (!platformSubmitCommandBuffer(address)) sdlFailure("SDL_SubmitGPUCommandBuffer")
    }

    /**
     * Sends the recorded work to the GPU and returns a fence that signals when it has finished.
     * Release the fence with `GpuDevice.release(fence)` after waiting on it.
     *
     * @throws SdlException if submission fails.
     */
    public fun submitAndAcquireFence(): GpuFence {
        val fence = platformSubmitCommandBufferAndAcquireFence(address)
        if (fence == 0L) sdlFailure("SDL_SubmitGPUCommandBufferAndAcquireFence")
        return GpuFence(fence)
    }

    /**
     * Discards this command buffer without sending it to the GPU. Valid only before a swapchain
     * texture has been acquired into it, or when acquisition returned `null`.
     *
     * @throws SdlException if cancellation fails.
     */
    public fun cancel() {
        if (!platformCancelCommandBuffer(address)) sdlFailure("SDL_CancelGPUCommandBuffer")
    }

    override fun toString(): String = "CommandBuffer"
}

/**
 * Pushes a single 16-byte padded `uint` [value] into vertex uniform [slot] without allocating.
 */
@KlyphPlatformApi
public fun CommandBuffer.pushVertexUniformUInt(slot: Int, value: Int) {
    platformPushVertexUniformUInt(address, slot, value)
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
    platformSetScissor(address, x, y, width, height)
}

/**
 * Signals when submitted GPU work completes. Obtain from [CommandBuffer.submitAndAcquireFence].
 */
@KlyphPlatformApi
@JvmInline
public value class GpuFence internal constructor(
    /** The address of the native fence. */
    internal val address: Long,
) {
    override fun toString(): String = "GpuFence"
}

/**
 * Blocks until the work behind [fence] has finished on the GPU.
 *
 * @throws SdlException if waiting fails.
 */
@KlyphPlatformApi
public fun GpuDevice.waitFor(fence: GpuFence) {
    if (!platformWaitForFence(address, fenceSlot, fence.address)) sdlFailure("SDL_WaitForGPUFences")
}

/** Submits the command buffer at [commands] and returns whether SDL could. */
internal expect fun platformSubmitCommandBuffer(commands: Long): Boolean

/** Submits the command buffer at [commands] and returns the address of its fence, or 0 when SDL cannot submit it. */
internal expect fun platformSubmitCommandBufferAndAcquireFence(commands: Long): Long

/** Cancels the command buffer at [commands] and returns whether SDL could. */
internal expect fun platformCancelCommandBuffer(commands: Long): Boolean

/** Returns the address of a new GPU device for the shader formats in [bits], or 0 when SDL cannot create one. */
internal expect fun platformCreateGpuDevice(bits: UInt, validation: Boolean): Long

/** Destroys the device at [device]. */
internal expect fun platformDestroyGpuDevice(device: Long)

/** Returns the name of the backend of [device], or `null` when SDL gives none. */
internal expect fun platformGpuDriverName(device: Long): String?

/** Returns SDL's bits of the shader formats [device] accepts. */
internal expect fun platformGpuShaderFormats(device: Long): UInt

/** Makes [device] able to present into [window], and returns whether SDL could. */
internal expect fun platformClaimWindow(device: Long, window: Long): Boolean

/** Undoes [platformClaimWindow]. */
internal expect fun platformUnclaimWindow(device: Long, window: Long)

/** Changes how [device] presents into [window], and returns whether SDL could. */
internal expect fun platformSetPresentMode(device: Long, window: Long, mode: PresentMode): Boolean

/** Returns whether [device] can present into [window] with [mode]. */
internal expect fun platformSupportsPresentMode(device: Long, window: Long, mode: PresentMode): Boolean

/** Returns SDL's number for the pixel format of the swapchain [device] made for [window]. */
internal expect fun platformSwapchainFormat(device: Long, window: Long): UInt

/** Returns the address of a command buffer of [device], or 0 when none is available. */
internal expect fun platformAcquireCommandBuffer(device: Long): Long

/** Returns the address of new native memory for one fence pointer, which [platformFreeFenceSlot] frees. */
internal expect fun platformAllocateFenceSlot(): Long

/** Frees the fence pointer at [slot]. */
internal expect fun platformFreeFenceSlot(slot: Long)

/** Blocks until [fence] signals, passing it to SDL through [slot], and returns whether SDL could wait. */
internal expect fun platformWaitForFence(device: Long, slot: Long, fence: Long): Boolean

/** Pushes [value], padded to 16 bytes, into vertex uniform [slot] of [commands]. */
internal expect fun platformPushVertexUniformUInt(commands: Long, slot: Int, value: Int)

/** Sets the scissor rectangle of the render pass at [pass]. */
internal expect fun platformSetScissor(pass: Long, x: Int, y: Int, width: Int, height: Int)
