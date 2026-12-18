package klyph.platform

import klyph.KlyphException
import kotlinx.cinterop.toKString
import sdl3.SDL_Delay
import sdl3.SDL_GetError
import sdl3.SDL_INIT_AUDIO
import sdl3.SDL_INIT_EVENTS
import sdl3.SDL_INIT_GAMEPAD
import sdl3.SDL_INIT_VIDEO
import sdl3.SDL_Init
import sdl3.SDL_Quit
import sdl3.SDL_SetMainReady
import sdl3.SDL_getenv

/**
 * Thrown when an SDL call fails. The message names the call and repeats SDL's own error text.
 */
public class SdlException(message: String) : KlyphException(message)

/** Throws [SdlException] for the SDL function [call], reading the reason from SDL's error state. */
internal fun sdlFailure(call: String): Nothing = throw SdlException(sdlFailureMessage(call))

/** Returns the [SdlException] message for the SDL function [call], reading the reason from SDL's error state. */
internal fun sdlFailureMessage(call: String): String = "$call failed: ${sdlErrorText()}."

/** Returns SDL's current error text without its trailing period, or `unknown error` when it is empty. */
internal fun sdlErrorText(): String = SDL_GetError()?.toKString().orEmpty().trim().trimEnd('.').ifEmpty { "unknown error" }

/**
 * Parts of SDL that [Sdl.init] can start.
 */
@KlyphPlatformApi
public enum class Subsystem(internal val flag: UInt) {
    /** Windows and the display; also starts events. */
    VIDEO(SDL_INIT_VIDEO),

    /** Audio playback devices. */
    AUDIO(SDL_INIT_AUDIO),

    /** The event queue. */
    EVENTS(SDL_INIT_EVENTS),

    /** Gamepad and joystick input. */
    GAMEPAD(SDL_INIT_GAMEPAD),
}

/**
 * Process-wide SDL lifecycle. SDL itself is global, so this is the one place the platform layer
 * exposes that fact.
 */
public object Sdl {
    /**
     * Starts the given [subsystems] in addition to those already running; SDL counts each
     * subsystem separately, so the call may be repeated for different subsystems. Start video
     * before using any other platform function. [quit] shuts all of them down.
     *
     * It works in a program that did not start through SDL's own entry point, [runMain], such as
     * a test binary on iOS.
     *
     * @throws SdlException if SDL cannot start one of them.
     */
    @KlyphPlatformApi
    public fun init(subsystems: Set<Subsystem>) {
        var flags = 0u
        for (subsystem in subsystems) flags = flags or subsystem.flag
        // On iOS, SDL_Init refuses to run ("Application didn't initialize properly") unless the
        // program entered through SDL's main or says it looks after that itself. A Kotlin `main`
        // and a test binary are the second kind. Elsewhere the call changes nothing.
        SDL_SetMainReady()
        if (!SDL_Init(flags)) sdlFailure("SDL_Init")
    }

    /** Shuts down every running subsystem, however many times [init] started it. Nothing from this package may be used afterwards. */
    @KlyphPlatformApi
    public fun quit() {
        SDL_Quit()
    }

    /**
     * Runs [body] as the program's main function, entered the way the platform asks for. Call it
     * from `main`, on the thread the program started on.
     *
     * On a desktop it calls [body] and returns when [body] does, and an exception from [body]
     * propagates. On iOS it gives [body] to SDL's own entry point, which starts the system's app
     * machinery and calls [body] once the app has launched. The process would stay alive after
     * [body] there, so this function ends it: with exit status 0 when [body] returned, and with
     * 1 when it threw, after printing the exception and its stack trace to standard error. On
     * iOS the call therefore never returns, and nothing written after it runs. If SDL's entry
     * point returns there without having run [body], because it could not start the app, the
     * call throws an [SdlException].
     *
     * Called from inside [body], it calls the inner body directly on every platform.
     *
     * It has no sample: in a test binary on iOS it would take the process over.
     *
     * @throws SdlException on iOS if SDL's entry point returns without having run [body].
     */
    @KlyphPlatformApi
    public fun runMain(body: () -> Unit) {
        platformMainRunner.run(body)
    }

    /**
     * Ends the process when the system is ending the app before the body given to [runMain]
     * returned, as iOS does when the player closes the app from the app switcher: it prints
     * `klyph: iOS ended the app before it ended by itself, so no SHUTDOWN system ran.` to standard
     * error and exits at once with status 2, so a run that did not reach its own end is not taken
     * for a pass. The exit skips the process's clean-up handlers, because the call comes from
     * inside SDL's event watch while the system is ending the app.
     *
     * It does something only while that body runs inside SDL's entry point, in an app on iOS. On
     * a desktop, in a test binary and outside [runMain] it does nothing and returns.
     *
     * It has no sample: where it does something, it ends the process.
     */
    @KlyphPlatformApi
    public fun exitTerminated() {
        platformMainRunner.exitTerminated()
    }

    /**
     * Pauses the current thread for at least [milliseconds] milliseconds.
     *
     * @throws IllegalArgumentException if [milliseconds] is negative.
     */
    @KlyphPlatformApi
    public fun delay(milliseconds: Int) {
        require(milliseconds >= 0) { "Delay $milliseconds ms is negative." }
        SDL_Delay(milliseconds.toUInt())
    }

    /**
     * Returns the value of the environment variable [name], or `null` when it is not set.
     */
    public fun environmentVariable(name: String): String? = SDL_getenv(name)?.toKString()
}
