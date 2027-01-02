package klyph.platform

// The JVM target is Android's, whose player holds the screen.
internal actual fun platformIsTouchFirst(): Boolean = true

internal actual fun platformSdlErrorOrNull(): String? = Jni.getError()?.decodeToString()

internal actual fun platformSetMainReady() {
    Jni.setMainReady()
}

internal actual fun platformInitSdl(flags: UInt): Boolean = Jni.initSdl(flags.toInt())

internal actual fun platformQuitSdl() {
    Jni.quitSdl()
}

// SDL's activity already runs the program on the thread SDL wants, so there is nothing to enter.
internal actual fun platformRunMain(body: () -> Unit) {
    body()
}

// As on a desktop, where no system ends the process behind the program's back and there is nothing
// to do. What Android needs here is decided with its app lifecycle (issue 162).
internal actual fun platformExitTerminated() = Unit

internal actual fun platformDelay(milliseconds: UInt) {
    Jni.delay(milliseconds.toInt())
}

internal actual fun platformEnvironmentVariableOrNull(name: String): String? =
    Jni.getEnvironmentVariable(cString(name))?.decodeToString()
