package klyph.platform

/** The JNI layer sets no hint a test can choose, so the build file sets the variable SDL reads for it. */
internal actual fun selectDummyAudioDriver(): Boolean {
    check(Sdl.environmentVariable("SDL_AUDIO_DRIVER") == "dummy") {
        "The JVM tests run with SDL_AUDIO_DRIVER=dummy, which klyph-platform/build.gradle.kts sets."
    }
    return true
}
