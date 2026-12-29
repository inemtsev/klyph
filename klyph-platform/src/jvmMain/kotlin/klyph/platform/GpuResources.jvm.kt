package klyph.platform

internal actual fun platformCreateTransferBuffer(device: Long, sizeInBytes: Int): Long = jniNotYet()

internal actual fun platformReleaseTransferBuffer(device: Long, buffer: Long): Unit = jniNotYet()
