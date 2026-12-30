package klyph.platform

import kotlin.experimental.ExperimentalNativeApi
import kotlinx.cinterop.toKString
import sdl3.SDL_Delay
import sdl3.SDL_GetError
import sdl3.SDL_Init
import sdl3.SDL_Quit
import sdl3.SDL_SetMainReady
import sdl3.SDL_getenv

// A getter, so that this file gets no initializer, which every function in it would have to check.
@OptIn(ExperimentalNativeApi::class)
internal actual val platformIsTouchFirst: Boolean
    get() = Platform.osFamily == OsFamily.IOS

internal actual fun platformSdlErrorOrNull(): String? = SDL_GetError()?.toKString()

internal actual fun platformSetMainReady() {
    SDL_SetMainReady()
}

internal actual fun platformInitSdl(flags: UInt): Boolean = SDL_Init(flags)

internal actual fun platformQuitSdl() {
    SDL_Quit()
}

internal actual fun platformRunMain(body: () -> Unit) {
    platformMainRunner.run(body)
}

internal actual fun platformExitTerminated() {
    platformMainRunner.exitTerminated()
}

internal actual fun platformDelay(milliseconds: UInt) {
    SDL_Delay(milliseconds)
}

internal actual fun platformEnvironmentVariableOrNull(name: String): String? = SDL_getenv(name)?.toKString()
