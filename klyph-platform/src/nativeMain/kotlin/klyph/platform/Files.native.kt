package klyph.platform

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.size_tVar
import sdl3.SDL_CreateDirectory
import sdl3.SDL_GetBasePath
import sdl3.SDL_GetPathInfo
import sdl3.SDL_GetPrefPath
import sdl3.SDL_LoadFile
import sdl3.SDL_RemovePath
import sdl3.SDL_RenamePath
import sdl3.SDL_SaveFile
import sdl3.SDL_free
import kotlin.experimental.ExperimentalNativeApi

internal actual fun platformBasePathOrNull(): String? = SDL_GetBasePath()?.toKString()

@OptIn(ExperimentalNativeApi::class)
internal actual fun platformIsBasePathReadOnly(): Boolean = Platform.osFamily == OsFamily.IOS

internal actual fun platformUserDirectoryOrNull(name: String): String? {
    val path = SDL_GetPrefPath(null, name) ?: return null
    try {
        return path.toKString()
    } finally {
        SDL_free(path)
    }
}

internal actual fun platformLoadFile(path: String): Any = memScoped {
    val size = alloc<size_tVar>()
    val data = SDL_LoadFile(path, size.ptr)
        ?: return sdlErrorText()
    try {
        if (size.value > Int.MAX_VALUE.toULong()) {
            return "it is larger than ${Int.MAX_VALUE} bytes"
        }
        // readBytes(0) is fine: SDL returns a valid, empty buffer for an empty file.
        data.reinterpret<ByteVar>().readBytes(size.value.toInt())
    } finally {
        SDL_free(data)
    }
}

internal actual fun platformSaveFile(path: String, bytes: ByteArray): Boolean = if (bytes.isEmpty()) {
    SDL_SaveFile(path, null, 0u)
} else {
    bytes.usePinned { SDL_SaveFile(path, it.addressOf(0), bytes.size.convert()) }
}

internal actual fun platformPathExists(path: String): Boolean = SDL_GetPathInfo(path, null)

internal actual fun platformRemovePath(path: String): Boolean = SDL_RemovePath(path)

internal actual fun platformRenamePath(from: String, to: String): Boolean = SDL_RenamePath(from, to)

internal actual fun platformCreateDirectory(path: String) {
    SDL_CreateDirectory(path)
}
