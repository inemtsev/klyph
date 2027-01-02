package klyph.platform

/**
 * Has SDL's audio subsystem start on its dummy driver, which needs no hardware and discards what is
 * played, so that these tests run the same with and without an audio device. Returns `false` when
 * SDL cannot be told to.
 */
internal expect fun selectDummyAudioDriver(): Boolean

/** Runs [block] with SDL's audio subsystem started on the dummy driver. */
internal fun withDummyAudio(block: () -> Unit) {
    if (!selectDummyAudioDriver()) {
        println("Audio test skipped: SDL was not told to use its dummy audio driver.")
        return
    }
    Sdl.init(setOf(Subsystem.AUDIO))
    try {
        block()
    } finally {
        Sdl.quit()
    }
}
