// The actual functions of GpuResources.kt's expects and MappedMemory.
@file:Suppress("TooManyFunctions")

package klyph.platform

import kotlin.native.internal.NativePtr
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.interpretPointed
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memset
import sdl3.SDL_CreateGPUBuffer
import sdl3.SDL_CreateGPUGraphicsPipeline
import sdl3.SDL_CreateGPUSampler
import sdl3.SDL_CreateGPUShader
import sdl3.SDL_CreateGPUTexture
import sdl3.SDL_CreateGPUTransferBuffer
import sdl3.SDL_GPUBlendFactor
import sdl3.SDL_GPUBlendOp
import sdl3.SDL_GPUBufferCreateInfo
import sdl3.SDL_GPUColorTargetDescription
import sdl3.SDL_GPUFilter
import sdl3.SDL_GPUGraphicsPipelineCreateInfo
import sdl3.SDL_GPUPrimitiveType
import sdl3.SDL_GPUSamplerAddressMode
import sdl3.SDL_GPUSamplerCreateInfo
import sdl3.SDL_GPUSamplerMipmapMode
import sdl3.SDL_GPUShaderCreateInfo
import sdl3.SDL_GPUShaderStage
import sdl3.SDL_GPUTextureCreateInfo
import sdl3.SDL_GPUTextureType
import sdl3.SDL_GPUTransferBufferCreateInfo
import sdl3.SDL_GPUTransferBufferUsage
import sdl3.SDL_MapGPUTransferBuffer
import sdl3.SDL_ReleaseGPUBuffer
import sdl3.SDL_ReleaseGPUFence
import sdl3.SDL_ReleaseGPUGraphicsPipeline
import sdl3.SDL_ReleaseGPUSampler
import sdl3.SDL_ReleaseGPUShader
import sdl3.SDL_ReleaseGPUTexture
import sdl3.SDL_ReleaseGPUTransferBuffer
import sdl3.SDL_UnmapGPUTransferBuffer

// GPU resources are plain handles, released through the device that created them, as in SDL.

/** SDL's constant for this filter, which shared code holds as a number. */
private val SamplerFilter.sdl: SDL_GPUFilter
    get() = SDL_GPUFilter.entries.first { it.value == raw }

/** SDL's constant for this address mode, which shared code holds as a number. */
internal val SamplerAddress.sdl: SDL_GPUSamplerAddressMode
    get() = SDL_GPUSamplerAddressMode.entries.first { it.value == raw }

/** SDL's constant for this stage, which shared code holds as a number. */
private val ShaderStage.sdl: SDL_GPUShaderStage
    get() = SDL_GPUShaderStage.entries.first { it.value == raw }

/** Zero-fills a freshly allocated struct, since native allocations start with garbage. */
internal inline fun <reified T : kotlinx.cinterop.CStructVar> T.zeroed(): T {
    memset(this.ptr, 0, sizeOf<T>().convert())
    return this
}

internal actual fun platformCreateTransferBuffer(device: Long, sizeInBytes: Int): Long = memScoped {
    val info = alloc<SDL_GPUTransferBufferCreateInfo>().zeroed()
    info.usage = SDL_GPUTransferBufferUsage.SDL_GPU_TRANSFERBUFFERUSAGE_UPLOAD
    info.size = sizeInBytes.toUInt()
    SDL_CreateGPUTransferBuffer(device.toCPointer(), info.ptr).toLong()
}

internal actual fun platformReleaseTransferBuffer(device: Long, buffer: Long) {
    SDL_ReleaseGPUTransferBuffer(device.toCPointer(), buffer.toCPointer())
}

internal actual fun platformCreateBuffer(device: Long, usage: BufferUsage, sizeInBytes: Int): Long = memScoped {
    val info = alloc<SDL_GPUBufferCreateInfo>().zeroed()
    info.usage = usage.bits
    info.size = sizeInBytes.toUInt()
    SDL_CreateGPUBuffer(device.toCPointer(), info.ptr).toLong()
}

internal actual fun platformReleaseBuffer(device: Long, buffer: Long) {
    SDL_ReleaseGPUBuffer(device.toCPointer(), buffer.toCPointer())
}

internal actual fun platformWriteBytes(device: Long, buffer: Long, bytes: ByteArray, offset: Int, cycle: Cycle): Boolean {
    val address = SDL_MapGPUTransferBuffer(device.toCPointer(), buffer.toCPointer(), cycle == Cycle.CYCLE) ?: return false
    try {
        bytes.usePinned { pinned ->
            platform.posix.memcpy(
                address.reinterpret<kotlinx.cinterop.ByteVar>() + offset,
                pinned.addressOf(0),
                bytes.size.convert(),
            )
        }
    } finally {
        SDL_UnmapGPUTransferBuffer(device.toCPointer(), buffer.toCPointer())
    }
    return true
}

internal actual fun platformWriteFloats(device: Long, buffer: Long, floats: FloatArray, count: Int, cycle: Cycle): Boolean {
    val address = SDL_MapGPUTransferBuffer(device.toCPointer(), buffer.toCPointer(), cycle == Cycle.CYCLE) ?: return false
    try {
        floats.usePinned { pinned ->
            platform.posix.memcpy(address, pinned.addressOf(0), (count.toLong() * 4L).convert())
        }
    } finally {
        SDL_UnmapGPUTransferBuffer(device.toCPointer(), buffer.toCPointer())
    }
    return true
}

internal actual fun platformCreateTexture(device: Long, width: Int, height: Int, format: TextureFormat, usage: TextureUsage): Long =
    memScoped {
        val info = alloc<SDL_GPUTextureCreateInfo>().zeroed()
        info.type = SDL_GPUTextureType.SDL_GPU_TEXTURETYPE_2D
        info.format = format.sdl
        info.usage = usage.bits
        info.width = width.toUInt()
        info.height = height.toUInt()
        info.layer_count_or_depth = 1u
        info.num_levels = 1u
        SDL_CreateGPUTexture(device.toCPointer(), info.ptr).toLong()
    }

internal actual fun platformReleaseTexture(device: Long, texture: Long) {
    SDL_ReleaseGPUTexture(device.toCPointer(), texture.toCPointer())
}

internal actual fun platformCreateSampler(device: Long, filter: SamplerFilter, address: SamplerAddress): Long = memScoped {
    val info = alloc<SDL_GPUSamplerCreateInfo>().zeroed()
    info.min_filter = filter.sdl
    info.mag_filter = filter.sdl
    info.mipmap_mode = SDL_GPUSamplerMipmapMode.SDL_GPU_SAMPLERMIPMAPMODE_NEAREST
    info.address_mode_u = address.sdl
    info.address_mode_v = address.sdl
    info.address_mode_w = SDL_GPUSamplerAddressMode.SDL_GPU_SAMPLERADDRESSMODE_CLAMP_TO_EDGE
    SDL_CreateGPUSampler(device.toCPointer(), info.ptr).toLong()
}

internal actual fun platformReleaseSampler(device: Long, sampler: Long) {
    SDL_ReleaseGPUSampler(device.toCPointer(), sampler.toCPointer())
}

@Suppress("LongParameterList")
internal actual fun platformCreateShader(
    device: Long,
    code: ByteArray,
    format: ShaderFormat,
    stage: ShaderStage,
    entryPoint: String,
    samplers: Int,
    storageTextures: Int,
    storageBuffers: Int,
    uniformBuffers: Int,
): Long = memScoped {
    val info = alloc<SDL_GPUShaderCreateInfo>().zeroed()
    info.entrypoint = entryPoint.cstr.ptr
    info.format = format.bit
    info.stage = stage.sdl
    info.num_samplers = samplers.toUInt()
    info.num_storage_textures = storageTextures.toUInt()
    info.num_storage_buffers = storageBuffers.toUInt()
    info.num_uniform_buffers = uniformBuffers.toUInt()
    code.usePinned { pinned ->
        info.code = pinned.addressOf(0).reinterpret()
        info.code_size = code.size.convert()
        SDL_CreateGPUShader(device.toCPointer(), info.ptr).toLong()
    }
}

internal actual fun platformReleaseShader(device: Long, shader: Long) {
    SDL_ReleaseGPUShader(device.toCPointer(), shader.toCPointer())
}

internal actual fun platformCreateGraphicsPipeline(
    device: Long,
    vertex: Long,
    fragment: Long,
    colorFormat: TextureFormat,
    blend: BlendMode,
): Long = memScoped {
    val target = alloc<SDL_GPUColorTargetDescription>().zeroed()
    target.format = colorFormat.sdl
    if (blend != BlendMode.NONE) {
        target.blend_state.enable_blend = true
        target.blend_state.color_blend_op = SDL_GPUBlendOp.SDL_GPU_BLENDOP_ADD
        target.blend_state.alpha_blend_op = SDL_GPUBlendOp.SDL_GPU_BLENDOP_ADD
        target.blend_state.src_color_blendfactor = when (blend) {
            BlendMode.ALPHA -> SDL_GPUBlendFactor.SDL_GPU_BLENDFACTOR_SRC_ALPHA
            else -> SDL_GPUBlendFactor.SDL_GPU_BLENDFACTOR_ONE
        }
        target.blend_state.dst_color_blendfactor = when (blend) {
            BlendMode.ADDITIVE -> SDL_GPUBlendFactor.SDL_GPU_BLENDFACTOR_ONE
            else -> SDL_GPUBlendFactor.SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA
        }
        target.blend_state.src_alpha_blendfactor = SDL_GPUBlendFactor.SDL_GPU_BLENDFACTOR_ONE
        target.blend_state.dst_alpha_blendfactor = SDL_GPUBlendFactor.SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA
    }
    val info = alloc<SDL_GPUGraphicsPipelineCreateInfo>().zeroed()
    info.vertex_shader = vertex.toCPointer()
    info.fragment_shader = fragment.toCPointer()
    info.primitive_type = SDL_GPUPrimitiveType.SDL_GPU_PRIMITIVETYPE_TRIANGLELIST
    info.target_info.color_target_descriptions = target.ptr
    info.target_info.num_color_targets = 1u
    SDL_CreateGPUGraphicsPipeline(device.toCPointer(), info.ptr).toLong()
}

internal actual fun platformReleasePipeline(device: Long, pipeline: Long) {
    SDL_ReleaseGPUGraphicsPipeline(device.toCPointer(), pipeline.toCPointer())
}

internal actual fun platformReleaseFence(device: Long, fence: Long) {
    SDL_ReleaseGPUFence(device.toCPointer(), fence.toCPointer())
}

internal actual typealias MappedMemory = NativePtr

internal actual fun platformMapTransferBuffer(device: Long, buffer: Long, cycle: Cycle): MappedMemory {
    val address = SDL_MapGPUTransferBuffer(device.toCPointer(), buffer.toCPointer(), cycle == Cycle.CYCLE)
        ?: sdlFailure("SDL_MapGPUTransferBuffer")
    return address.rawValue
}

/** The stores went to the mapped memory itself, so nothing is left to copy and [floatCount] is not read. */
internal actual fun platformUnmapTransferBuffer(device: Long, buffer: Long, floatCount: Int) {
    SDL_UnmapGPUTransferBuffer(device.toCPointer(), buffer.toCPointer())
}

@Suppress("NOTHING_TO_INLINE")
@PublishedApi
internal actual inline fun platformSetFloat(memory: MappedMemory, index: Int, value: Float) {
    interpretPointed<FloatVar>(memory + (index.toLong() shl 2)).value = value
}

internal actual fun platformCopyFloats(source: FloatArray, sourceStart: Int, memory: MappedMemory, destinationIndex: Int, count: Int) {
    source.usePinned { pinned ->
        platform.posix.memcpy(
            interpretCPointer<FloatVar>(memory + (destinationIndex.toLong() shl 2)),
            pinned.addressOf(sourceStart),
            (count.toLong() * 4L).convert(),
        )
    }
}
