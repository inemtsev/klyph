package klyph.platform

// The JVM target is Android's, whose player holds the screen.
internal actual fun platformIsTouchFirst(): Boolean = true

internal actual fun platformSdlErrorOrNull(): String? = jniNotYet()

internal actual fun platformSetMainReady(): Unit = jniNotYet()

internal actual fun platformInitSdl(flags: UInt): Boolean = jniNotYet()

internal actual fun platformQuitSdl(): Unit = jniNotYet()

internal actual fun platformRunMain(body: () -> Unit): Unit = jniNotYet()

internal actual fun platformExitTerminated(): Unit = jniNotYet()

internal actual fun platformDelay(milliseconds: UInt): Unit = jniNotYet()

internal actual fun platformEnvironmentVariableOrNull(name: String): String? = jniNotYet()
