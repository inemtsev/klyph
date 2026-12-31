// One actual for each of GpuCommands.kt's expects.
@file:Suppress("MatchingDeclarationName", "TooManyFunctions")

package klyph.platform

/** What an acquire writes into, made once because it happens every frame, on the one thread that records commands. */
private object SwapchainScratch {
    /** The texture, its width and its height. */
    val acquired = LongArray(3)
}

internal actual fun platformEndCopyPass(pass: Long) {
    Jni.endCopyPass(pass)
}

internal actual fun platformEndRenderPass(pass: Long) {
    Jni.endRenderPass(pass)
}

internal actual fun platformAcquireSwapchainTexture(commands: Long, window: Window): Boolean {
    val acquired = SwapchainScratch.acquired
    if (!Jni.acquireSwapchainTexture(commands, window.address, acquired)) return false
    // Frame capture reads back no more than this, whatever size the caller believes the window has.
    window.swapchainAddress = acquired[0]
    window.swapchainWidth = acquired[1].toInt()
    window.swapchainHeight = acquired[2].toInt()
    return true
}

internal actual fun platformBeginCopyPass(commands: Long): Long = Jni.beginCopyPass(commands)

@Suppress("LongParameterList")
internal actual fun platformUploadToBuffer(
    pass: Long,
    source: Long,
    destination: Long,
    sizeInBytes: Int,
    cycle: Cycle,
    sourceOffset: Int,
    destinationOffset: Int,
) {
    Jni.uploadToBuffer(pass, source, destination, sizeInBytes, cycle == Cycle.CYCLE, sourceOffset, destinationOffset)
}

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
) {
    Jni.uploadToTexture(pass, source, destination, width, height, sourceOffset, x, y)
}

internal actual fun platformBlit(commands: Long, source: Long, destination: Long, width: Int, height: Int) {
    Jni.blitTexture(commands, source, destination, width, height)
}

internal actual fun platformBeginRenderPass(commands: Long, target: Long, clearColor: Color, cycle: Cycle): Long = Jni.beginRenderPass(
        commands,
        target,
        clearColor.red,
        clearColor.green,
        clearColor.blue,
        clearColor.alpha,
        cycle == Cycle.CYCLE,
    )

internal actual fun platformPushVertexUniforms(commands: Long, slot: Int, floats: FloatArray) {
    Jni.pushVertexUniforms(commands, slot, floats)
}

internal actual fun platformBindPipeline(pass: Long, pipeline: Long) {
    Jni.bindPipeline(pass, pipeline)
}

internal actual fun platformBindVertexStorageBuffer(pass: Long, slot: Int, buffer: Long) {
    Jni.bindVertexStorageBuffer(pass, slot, buffer)
}

internal actual fun platformBindFragmentSampler(pass: Long, slot: Int, texture: Long, sampler: Long) {
    Jni.bindFragmentSampler(pass, slot, texture, sampler)
}

internal actual fun platformDraw(pass: Long, vertexCount: Int, firstVertex: Int) {
    Jni.draw(pass, vertexCount, firstVertex)
}
