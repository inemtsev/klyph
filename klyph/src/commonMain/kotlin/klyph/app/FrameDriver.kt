package klyph.app

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * Runs one frame that lasted [run]'s delta. An interface rather than a function type, which would
 * box the [Duration] of every frame on the JVM.
 */
internal fun interface FrameStep {
    /** Runs one frame of [delta]. */
    fun run(delta: Duration)
}

/**
 * Paces the frame loop: measures each frame's duration on [clock] and runs the frame, and while
 * [lifecycle] is in the background runs none, polling for the signal that ends it instead.
 *
 * A frame's delta is [AppConfig.frameDelta] of [config] when it is set, and otherwise the time
 * since the previous frame began. While the app is in the background the driver
 * calls [pollInBackground] and then [sleep] with [BACKGROUND_SLEEP], until [lifecycle] is no
 * longer in the background or a quit is requested; nothing else runs, so nothing touches the GPU.
 * The first frame after a trip to the background gets the delta the last frame before it got, so
 * the time spent away never reaches the game's clocks or its fixed steps. That holds wherever the
 * trip happened: the driver compares [AppLifecycle.backgroundEntryCount] with the count it saw at
 * the last frame, so a trip that began and ended inside one frame, in its event intake or its
 * systems, counts as one that the driver waited out.
 */
internal class FrameDriver(
    private val clock: TimeSource.WithComparableMarks,
    private val lifecycle: AppLifecycle,
    private val config: AppConfig,
    private val pollInBackground: () -> Unit,
    private val sleep: (Duration) -> Unit,
) {
    /**
     * Runs [frame] with each frame's delta until [isQuitRequested] returns `true`, which it asks
     * before every frame and between the polls in the background.
     */
    fun run(isQuitRequested: () -> Boolean, frame: FrameStep) {
        // Read against one mark, since a mark per frame is an object per frame through the clock's interface.
        val origin = clock.markNow()
        var frameStart = Duration.ZERO
        var lastDelta = Duration.ZERO
        var tripsSeen = lifecycle.backgroundEntryCount
        while (!isQuitRequested()) {
            if (lifecycle.isInBackground) {
                waitInBackground(isQuitRequested)
                continue
            }
            val now = origin.elapsedNow()
            val trips = lifecycle.backgroundEntryCount
            val measured = if (trips != tripsSeen) lastDelta else now - frameStart
            tripsSeen = trips
            frameStart = now
            lastDelta = measured
            frame.run(config.frameDeltaOf(measured))
        }
    }

    private fun waitInBackground(isQuitRequested: () -> Boolean) {
        while (lifecycle.isInBackground && !isQuitRequested()) {
            pollInBackground()
            if (lifecycle.isInBackground && !isQuitRequested()) sleep(BACKGROUND_SLEEP)
        }
    }

    override fun toString(): String = "FrameDriver(lifecycle=$lifecycle, frameDelta=${config.frameDelta})"

    companion object {
        /** How long the driver sleeps between two polls in the background. */
        val BACKGROUND_SLEEP: Duration = 16.milliseconds
    }
}
