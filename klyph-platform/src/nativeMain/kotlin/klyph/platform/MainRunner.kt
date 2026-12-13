package klyph.platform

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.staticCFunction
import platform.posix.exit
import sdl3.SDL_RunApp
import kotlin.experimental.ExperimentalNativeApi

/** Exit status of a program whose main function returned. */
internal const val EXIT_STATUS_SUCCESS: Int = 0

/** Exit status of a program whose main function threw. */
internal const val EXIT_STATUS_FAILURE: Int = 1

/**
 * Runs a program's main function the way one platform wants it entered; [Sdl.runMain] is the
 * instance for the platform the program was built for, and the tests make others with fakes.
 *
 * With [entersSdlMain] `false`, the desktop, [run] calls the body directly. With `true`, iOS, it
 * passes [enter] a function that runs the body and then calls [exit] with
 * [EXIT_STATUS_SUCCESS], or with [EXIT_STATUS_FAILURE] after giving what the body threw to
 * [report]. [enter] stands for SDL's entry point, which calls that function once the app has
 * launched, and [exit] for the call that ends the process and so never returns.
 */
internal class MainRunner(
    private val entersSdlMain: Boolean,
    private val enter: (main: () -> Int) -> Unit,
    private val exit: (status: Int) -> Unit,
    private val report: (Throwable) -> Unit,
) {
    /** Whether a body is running inside SDL's entry point, so that a nested [run] calls its body directly. */
    private var isInside = false

    /** Runs [body] as the program's main function; see [Sdl.runMain] for what that means on each platform. */
    fun run(body: () -> Unit) {
        if (!entersSdlMain || isInside) {
            body()
            return
        }
        enter {
            isInside = true
            // A Kotlin exception must not unwind into SDL's C frames, so everything is caught here.
            val status = try {
                body()
                EXIT_STATUS_SUCCESS
            } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
                report(e)
                EXIT_STATUS_FAILURE
            } finally {
                isInside = false
            }
            exit(status)
            status
        }
    }
}

/** The function [enterSdlMain] hands to SDL, which calls it back through a C function that can capture nothing. */
private var pendingMain: (() -> Int)? = null

/**
 * Calls `SDL_RunApp` with [main] as the program's main function. On iOS that starts the system's
 * app machinery, calls [main] on this thread once the app has launched and does not return.
 */
private fun enterSdlMain(main: () -> Int) {
    pendingMain = main
    val status = try {
        SDL_RunApp(
            0,
            null,
            staticCFunction { _: Int, _: CPointer<CPointerVar<ByteVar>>? ->
                val pending = pendingMain
                pendingMain = null
                pending?.invoke() ?: EXIT_STATUS_FAILURE
            },
            null,
        )
    } finally {
        // Reached only when SDL_RunApp returns, which it does when it could not start the app.
        pendingMain = null
    }
    throw SdlException("SDL_RunApp returned $status before the program's main function ended: ${sdlErrorText()}.")
}

/** The [MainRunner] of the platform this program was built for. */
@OptIn(ExperimentalNativeApi::class)
internal val platformMainRunner: MainRunner = MainRunner(
    entersSdlMain = Platform.osFamily == OsFamily.IOS,
    enter = ::enterSdlMain,
    exit = { status -> exit(status) },
    report = { exception -> printError("Uncaught Kotlin exception: " + exception.stackTraceToString().trimEnd()) },
)
