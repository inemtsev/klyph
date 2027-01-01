package klyph.platform

internal actual fun platformCreateDownloadBuffer(device: Long, sizeInBytes: UInt): Long = jniNotYet()

internal actual fun platformDownloadTexture(pass: Long, texture: Long, width: Int, height: Int, buffer: Long): Unit = jniNotYet()

internal actual fun platformReadTransferBuffer(device: Long, buffer: Long, destination: ByteArray): Boolean = jniNotYet()
