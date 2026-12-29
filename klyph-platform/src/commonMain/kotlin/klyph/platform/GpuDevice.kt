package klyph.platform

import klyph.platform.sdl.SDL_GPU_PRESENTMODE_IMMEDIATE
import klyph.platform.sdl.SDL_GPU_PRESENTMODE_MAILBOX
import klyph.platform.sdl.SDL_GPU_PRESENTMODE_VSYNC
import klyph.platform.sdl.SDL_GPU_SHADERFORMAT_DXIL
import klyph.platform.sdl.SDL_GPU_SHADERFORMAT_MSL
import klyph.platform.sdl.SDL_GPU_SHADERFORMAT_SPIRV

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
