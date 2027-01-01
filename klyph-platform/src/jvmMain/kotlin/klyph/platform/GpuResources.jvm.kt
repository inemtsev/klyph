// One actual for each of GpuResources.kt's expects.
@file:Suppress("TooManyFunctions")

package klyph.platform

internal actual fun platformCreateTransferBuffer(device: Long, sizeInBytes: Int): Long = jniNotYet()

internal actual fun platformReleaseTransferBuffer(device: Long, buffer: Long): Unit = jniNotYet()

internal actual fun platformCreateBuffer(device: Long, usage: BufferUsage, sizeInBytes: Int): Long = jniNotYet()

internal actual fun platformReleaseBuffer(device: Long, buffer: Long): Unit = jniNotYet()

internal actual fun platformWriteBytes(device: Long, buffer: Long, bytes: ByteArray, offset: Int, cycle: Cycle): Boolean = jniNotYet()

internal actual fun platformWriteFloats(device: Long, buffer: Long, floats: FloatArray, count: Int, cycle: Cycle): Boolean = jniNotYet()

internal actual fun platformCreateTexture(device: Long, width: Int, height: Int, format: TextureFormat, usage: TextureUsage): Long =
    jniNotYet()

internal actual fun platformReleaseTexture(device: Long, texture: Long): Unit = jniNotYet()

internal actual fun platformCreateSampler(device: Long, filter: SamplerFilter, address: SamplerAddress): Long = jniNotYet()

internal actual fun platformReleaseSampler(device: Long, sampler: Long): Unit = jniNotYet()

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
): Long = jniNotYet()

internal actual fun platformReleaseShader(device: Long, shader: Long): Unit = jniNotYet()

internal actual fun platformCreateGraphicsPipeline(
    device: Long,
    vertex: Long,
    fragment: Long,
    colorFormat: TextureFormat,
    blend: BlendMode,
): Long = jniNotYet()

internal actual fun platformReleasePipeline(device: Long, pipeline: Long): Unit = jniNotYet()

internal actual fun platformReleaseFence(device: Long, fence: Long): Unit = jniNotYet()

internal actual typealias MappedMemory = FloatArray

internal actual fun platformMapTransferBuffer(device: Long, buffer: Long, cycle: Cycle): MappedMemory = jniNotYet()

internal actual fun platformUnmapTransferBuffer(device: Long, buffer: Long): Unit = jniNotYet()

/** Stores into the array, inline so that [MappedFloats.set] does it directly, without a call. */
@Suppress("NOTHING_TO_INLINE")
@PublishedApi
internal actual inline fun platformSetFloat(memory: MappedMemory, index: Int, value: Float) {
    memory[index] = value
}

internal actual fun platformCopyFloats(source: FloatArray, sourceStart: Int, memory: MappedMemory, destinationIndex: Int, count: Int) {
    source.copyInto(memory, destinationIndex, sourceStart, sourceStart + count)
}
