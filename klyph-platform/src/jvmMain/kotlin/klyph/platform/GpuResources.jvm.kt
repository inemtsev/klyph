// One actual for each of GpuResources.kt's expects.
@file:Suppress("TooManyFunctions")

package klyph.platform

import klyph.platform.sdl.SDL_GPU_BLENDFACTOR_ONE
import klyph.platform.sdl.SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA
import klyph.platform.sdl.SDL_GPU_BLENDFACTOR_SRC_ALPHA

internal actual fun platformCreateTransferBuffer(device: Long, sizeInBytes: Int): Long {
    val buffer = Jni.createTransferBuffer(device, sizeInBytes)
    if (buffer != 0L) transferArrays.add(buffer, sizeInBytes)
    return buffer
}

internal actual fun platformReleaseTransferBuffer(device: Long, buffer: Long) {
    transferArrays.remove(buffer)
    Jni.releaseTransferBuffer(device, buffer)
}

internal actual fun platformCreateBuffer(device: Long, usage: BufferUsage, sizeInBytes: Int): Long =
    Jni.createBuffer(device, usage.bits.toInt(), sizeInBytes)

internal actual fun platformReleaseBuffer(device: Long, buffer: Long) {
    Jni.releaseBuffer(device, buffer)
}

internal actual fun platformWriteBytes(device: Long, buffer: Long, bytes: ByteArray, offset: Int, cycle: Cycle): Boolean =
    Jni.writeBytes(device, buffer, bytes, offset, cycle == Cycle.CYCLE)

internal actual fun platformWriteFloats(device: Long, buffer: Long, floats: FloatArray, count: Int, cycle: Cycle): Boolean =
    Jni.writeFloats(device, buffer, floats, count, cycle == Cycle.CYCLE)

internal actual fun platformCreateTexture(device: Long, width: Int, height: Int, format: TextureFormat, usage: TextureUsage): Long =
    Jni.createTexture(device, width, height, format.raw.toInt(), usage.bits.toInt())

internal actual fun platformReleaseTexture(device: Long, texture: Long) {
    Jni.releaseTexture(device, texture)
}

internal actual fun platformCreateSampler(device: Long, filter: SamplerFilter, address: SamplerAddress): Long =
    Jni.createSampler(device, filter.raw.toInt(), address.raw.toInt())

internal actual fun platformReleaseSampler(device: Long, sampler: Long) {
    Jni.releaseSampler(device, sampler)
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
): Long = Jni.createShader(
    device,
    code,
    format.bit.toInt(),
    stage.raw.toInt(),
    cString(entryPoint),
    samplers,
    storageTextures,
    storageBuffers,
    uniformBuffers,
)

internal actual fun platformReleaseShader(device: Long, shader: Long) {
    Jni.releaseShader(device, shader)
}

/** `SDL_GPUBlendFactor`'s value for what a source color is multiplied by. [BlendMode.NONE] does not blend, so its value is not read. */
internal val BlendMode.sourceFactor: UInt
    get() = when (this) {
        BlendMode.ALPHA -> SDL_GPU_BLENDFACTOR_SRC_ALPHA
        BlendMode.NONE, BlendMode.PREMULTIPLIED, BlendMode.ADDITIVE -> SDL_GPU_BLENDFACTOR_ONE
    }

/** `SDL_GPUBlendFactor`'s value for what the color already in the target is multiplied by, for the modes that blend. */
internal val BlendMode.destinationFactor: UInt
    get() = when (this) {
        BlendMode.ADDITIVE -> SDL_GPU_BLENDFACTOR_ONE
        BlendMode.NONE, BlendMode.ALPHA, BlendMode.PREMULTIPLIED -> SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA
    }

internal actual fun platformCreateGraphicsPipeline(
    device: Long,
    vertex: Long,
    fragment: Long,
    colorFormat: TextureFormat,
    blend: BlendMode,
): Long = Jni.createGraphicsPipeline(
    device,
    vertex,
    fragment,
    colorFormat.raw.toInt(),
    blends = blend != BlendMode.NONE,
    sourceFactor = blend.sourceFactor.toInt(),
    destinationFactor = blend.destinationFactor.toInt(),
)

internal actual fun platformReleasePipeline(device: Long, pipeline: Long) {
    Jni.releasePipeline(device, pipeline)
}

internal actual fun platformReleaseFence(device: Long, fence: Long) {
    Jni.releaseFence(device, fence)
}

internal actual typealias MappedMemory = FloatArray

/** The arrays of the transfer buffers there are, for the one thread that maps them. */
private val transferArrays = TransferArrays()

internal actual fun platformMapTransferBuffer(device: Long, buffer: Long, cycle: Cycle): MappedMemory {
    val floats = transferArrays.floatsOf(buffer)
    val memory = Jni.mapTransferBuffer(device, buffer, cycle == Cycle.CYCLE)
    if (memory == 0L) sdlFailure("SDL_MapGPUTransferBuffer")
    transferArrays.setMemory(buffer, memory)
    return floats
}

internal actual fun platformUnmapTransferBuffer(device: Long, buffer: Long, floatCount: Int) {
    val floats = transferArrays.floatsOf(buffer)
    val memory = transferArrays.takeMemory(buffer)
    val count = if (memory == 0L) 0 else minOf(floatCount, floats.size)
    Jni.unmapTransferBuffer(device, buffer, memory, floats, count)
}

/** Stores into the array, inline because as a call it made the sprite `extract` more than twice as slow on Android. */
@Suppress("NOTHING_TO_INLINE")
@PublishedApi
internal actual inline fun platformSetFloat(memory: MappedMemory, index: Int, value: Float) {
    memory[index] = value
}

internal actual fun platformCopyFloats(source: FloatArray, sourceStart: Int, memory: MappedMemory, destinationIndex: Int, count: Int) {
    source.copyInto(memory, destinationIndex, sourceStart, sourceStart + count)
}
