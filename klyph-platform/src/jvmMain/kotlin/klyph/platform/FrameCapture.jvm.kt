package klyph.platform

internal actual fun platformCreateDownloadBuffer(device: Long, sizeInBytes: UInt): Long =
    Jni.createDownloadBuffer(device, sizeInBytes.toInt())

internal actual fun platformDownloadTexture(pass: Long, texture: Long, width: Int, height: Int, buffer: Long) {
    Jni.downloadTexture(pass, texture, width, height, buffer)
}

internal actual fun platformReadTransferBuffer(device: Long, buffer: Long, destination: ByteArray): Boolean =
    Jni.readTransferBuffer(device, buffer, destination)
