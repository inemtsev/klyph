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

/** Submits the command buffer at [commands] and returns whether SDL could. */
internal expect fun platformSubmitCommandBuffer(commands: Long): Boolean

/** Submits the command buffer at [commands] and returns the address of its fence, or 0 when SDL cannot submit it. */
internal expect fun platformSubmitCommandBufferAndAcquireFence(commands: Long): Long

/** Cancels the command buffer at [commands] and returns whether SDL could. */
internal expect fun platformCancelCommandBuffer(commands: Long): Boolean
