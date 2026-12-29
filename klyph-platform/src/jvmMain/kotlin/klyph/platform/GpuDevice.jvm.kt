package klyph.platform

internal actual fun platformSubmitCommandBuffer(commands: Long): Boolean = jniNotYet()

internal actual fun platformSubmitCommandBufferAndAcquireFence(commands: Long): Long = jniNotYet()

internal actual fun platformCancelCommandBuffer(commands: Long): Boolean = jniNotYet()
