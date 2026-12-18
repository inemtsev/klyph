package klyph.platform

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.staticCFunction
import platform.posix._exit
import platform.posix.exit
import platform.posix.fflush
import sdl3.SDL_RunApp
import kotlin.experimental.ExperimentalNativeApi

/** Exit status of a program whose main function returned. */
internal const val EXIT_STATUS_SUCCESS: Int = 0

/** Exit status of a program whose main function threw. */
internal const val EXIT_STATUS_FAILURE: Int = 1

/** Exit status of a program the system ended before its main function returned. */
internal const val EXIT_STATUS_TERMINATED: Int = 2

/**
 * The line a program prints when the system ends it before its main function returned, as iOS
 * does when the player closes the app from the app switcher. The Gradle plugin's phone run
 * matches its start, `klyph: iOS ended the app`, so change the two together.
 */
internal const val TERMINATED_LINE: String = "klyph: iOS ended the app before it ended by itself, so no SHUTDOWN system ran."

/**
 * Runs a program's main function the way one platform wants it entered; [Sdl.runMain] is the
 * instance for the platform the program was built for, and the tests make others with fakes.
 *
 * With [entersSdlMain] `false`, the desktop, [run] calls the body directly. With `true`, iOS, it
 * passes [enter] a function that runs the body and then calls [exit] with
 * [EXIT_STATUS_SUCCESS], or with [EXIT_STATUS_FAILURE] after giving what the body threw to
 * [report]. [enter] stands for SDL's entry point, which calls that function once the app has
 * launched, and [exit] for the call that ends the process and so never returns.
 *
 * [exitTerminated] is for the system ending the app while the body still runs: it prints
 * [TERMINATED_LINE] through [print] and calls [exitNow], which ends the process at once without
 * the clean-up of [exit], with [EXIT_STATUS_TERMINATED].
 */
internal class MainRunner(
    private val entersSdlMain: Boolean,
    private val enter: (main: () -> Int) -> Unit,
    private val exit: (status: Int) -> Unit,
    private val report: (Throwable) -> Unit,
    private val print: (String) -> Unit = ::printError,
    private val exitNow: (status: Int) -> Unit = exit,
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

    /**
     * Ends the process with [EXIT_STATUS_TERMINATED] after printing [TERMINATED_LINE], when a body
     * is running inside SDL's entry point, which is to say in an app on iOS; on a desktop, in a
     * test binary and outside a body it does nothing. See [Sdl.exitTerminated].
     */
    fun exitTerminated() {
        if (!isInside) return
        print(TERMINATED_LINE)
        exitNow(EXIT_STATUS_TERMINATED)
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
    print = ::printError,
    exitNow = ::exitAtOnce,
)

/**
 * Flushes every output stream and ends the process with [status] at once. It is called from
 * inside SDL's event watch, which holds SDL's watch lock, inside UIKit's
 * `applicationWillTerminate`, while the audio thread may still be in a Kotlin callback, so it uses
 * `_exit`: `exit` would run the `atexit` handlers and the Kotlin runtime's shutdown under those.
 */
private fun exitAtOnce(status: Int) {
    fflush(null)
    _exit(status)
}
