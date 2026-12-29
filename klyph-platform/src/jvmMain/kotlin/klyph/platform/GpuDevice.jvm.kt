// One actual for each of GpuDevice.kt's expects.
@file:Suppress("TooManyFunctions")

package klyph.platform

internal actual fun platformSubmitCommandBuffer(commands: Long): Boolean = jniNotYet()

internal actual fun platformSubmitCommandBufferAndAcquireFence(commands: Long): Long = jniNotYet()

internal actual fun platformCancelCommandBuffer(commands: Long): Boolean = jniNotYet()

internal actual fun platformCreateGpuDevice(bits: UInt, validation: Boolean): Long = jniNotYet()

internal actual fun platformDestroyGpuDevice(device: Long): Unit = jniNotYet()

internal actual fun platformGpuDriverName(device: Long): String? = jniNotYet()

internal actual fun platformGpuShaderFormats(device: Long): UInt = jniNotYet()

internal actual fun platformClaimWindow(device: Long, window: Long): Boolean = jniNotYet()

internal actual fun platformUnclaimWindow(device: Long, window: Long): Unit = jniNotYet()

internal actual fun platformSetPresentMode(device: Long, window: Long, mode: PresentMode): Boolean = jniNotYet()

internal actual fun platformSupportsPresentMode(device: Long, window: Long, mode: PresentMode): Boolean = jniNotYet()

internal actual fun platformSwapchainFormat(device: Long, window: Long): UInt = jniNotYet()

internal actual fun platformAcquireCommandBuffer(device: Long): Long = jniNotYet()

internal actual fun platformAllocateFenceSlot(): Long = jniNotYet()

internal actual fun platformFreeFenceSlot(slot: Long): Unit = jniNotYet()

internal actual fun platformWaitForFence(device: Long, slot: Long, fence: Long): Boolean = jniNotYet()

internal actual fun platformPushVertexUniformUInt(commands: Long, slot: Int, value: Int): Unit = jniNotYet()

internal actual fun platformSetScissor(pass: Long, x: Int, y: Int, width: Int, height: Int): Unit = jniNotYet()
