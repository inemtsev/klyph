// One actual for each of GpuCommands.kt's expects.
@file:Suppress("TooManyFunctions")

package klyph.platform

internal actual fun platformEndCopyPass(pass: Long): Unit = jniNotYet()

internal actual fun platformEndRenderPass(pass: Long): Unit = jniNotYet()

internal actual fun platformAcquireSwapchainTexture(commands: Long, window: Window): Boolean = jniNotYet()

internal actual fun platformBeginCopyPass(commands: Long): Long = jniNotYet()

@Suppress("LongParameterList")
internal actual fun platformUploadToBuffer(
    pass: Long,
    source: Long,
    destination: Long,
    sizeInBytes: Int,
    cycle: Cycle,
    sourceOffset: Int,
    destinationOffset: Int,
): Unit = jniNotYet()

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
): Unit = jniNotYet()

internal actual fun platformBlit(commands: Long, source: Long, destination: Long, width: Int, height: Int): Unit = jniNotYet()

internal actual fun platformBeginRenderPass(commands: Long, target: Long, clearColor: Color, cycle: Cycle): Long = jniNotYet()

internal actual fun platformPushVertexUniforms(commands: Long, slot: Int, floats: FloatArray): Unit = jniNotYet()

internal actual fun platformBindPipeline(pass: Long, pipeline: Long): Unit = jniNotYet()

internal actual fun platformBindVertexStorageBuffer(pass: Long, slot: Int, buffer: Long): Unit = jniNotYet()

internal actual fun platformBindFragmentSampler(pass: Long, slot: Int, texture: Long, sampler: Long): Unit = jniNotYet()

internal actual fun platformDraw(pass: Long, vertexCount: Int, firstVertex: Int): Unit = jniNotYet()
