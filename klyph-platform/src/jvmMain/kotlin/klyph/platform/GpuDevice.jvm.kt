// One actual for each of GpuDevice.kt's expects.
@file:Suppress("TooManyFunctions")

package klyph.platform

internal actual fun platformSubmitCommandBuffer(commands: Long): Boolean = Jni.submitCommandBuffer(commands)

internal actual fun platformSubmitCommandBufferAndAcquireFence(commands: Long): Long =
    Jni.submitCommandBufferAndAcquireFence(commands)

internal actual fun platformCancelCommandBuffer(commands: Long): Boolean = Jni.cancelCommandBuffer(commands)

internal actual fun platformCreateGpuDevice(bits: UInt, validation: Boolean): Long = Jni.createGpuDevice(bits.toInt(), validation)

internal actual fun platformDestroyGpuDevice(device: Long) {
    Jni.destroyGpuDevice(device)
}

internal actual fun platformGpuDriverName(device: Long): String? = Jni.getGpuDriverName(device)?.decodeToString()

internal actual fun platformGpuShaderFormats(device: Long): UInt = Jni.getGpuShaderFormats(device).toUInt()

internal actual fun platformClaimWindow(device: Long, window: Long): Boolean = Jni.claimWindow(device, window)

internal actual fun platformUnclaimWindow(device: Long, window: Long) {
    Jni.unclaimWindow(device, window)
}

internal actual fun platformSetPresentMode(device: Long, window: Long, mode: PresentMode): Boolean =
    Jni.setPresentMode(device, window, mode.raw.toInt())

internal actual fun platformSupportsPresentMode(device: Long, window: Long, mode: PresentMode): Boolean =
    Jni.supportsPresentMode(device, window, mode.raw.toInt())

internal actual fun platformSwapchainFormat(device: Long, window: Long): UInt = Jni.getSwapchainFormat(device, window).toUInt()

internal actual fun platformAcquireCommandBuffer(device: Long): Long = Jni.acquireCommandBuffer(device)

internal actual fun platformWaitForFence(device: Long, fence: Long): Boolean = Jni.waitForFence(device, fence)

internal actual fun platformPushVertexUniformUInt(commands: Long, slot: Int, value: Int) {
    Jni.pushVertexUniformUInt(commands, slot, value)
}

internal actual fun platformSetScissor(pass: Long, x: Int, y: Int, width: Int, height: Int) {
    Jni.setScissor(pass, x, y, width, height)
}
