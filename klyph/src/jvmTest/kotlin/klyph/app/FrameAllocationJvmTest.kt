package klyph.app

import com.sun.management.ThreadMXBean
import klyph.event.Events
import klyph.input.Input
import klyph.render.Camera
import klyph.scene.SceneStack
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class FrameAllocationJvmTest {
    private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

    @Test
    fun aSceneWithEventsResourcesAndOverlapsAllocatesNothing() {
        val game = HeadlessFrames()
        game.run(WARM_UP_FRAMES)
        val windows = assertAWindowAllocatesNothing { game.measure(FRAMES) { threads.currentThreadAllocatedBytes } }
        // The frames did the work measured: ten pairs overlapped in each, and six fixed steps ran in every five.
        val frames = (WARM_UP_FRAMES + windows * FRAMES).toLong()
        assertEquals(frames * 10, game.overlapsRead)
        assertEquals(frames * 6 / 5, game.fixedStepCount)
    }

    /** The scene's config fixes the frame delta; without one the driver hands each frame the time it measured. */
    @Test
    fun aMeasuredFrameDeltaAllocatesNothing() {
        val lifecycle = AppLifecycle(save = {}, suspend = {}, audio = RecordingAudioSwitch(mutableListOf()))
        val time = Time(fixedRate = 60)
        val intake = FrameIntake(time, Events(), Input(), SceneStack(), lifecycle)
        val camera = Camera(viewportWidth = 800f, viewportHeight = 600f)
        val translate: () -> Unit = {}
        val driver = FrameDriver(TimeSource.Monotonic, lifecycle, AppConfig(), pollInBackground = {}, sleep = {})
        var left = 0
        var before = 0L
        var after = 0L
        fun measure(frames: Int): Long {
            left = frames
            driver.run(
                isQuitRequested = {
                    if (left == frames) before = threads.currentThreadAllocatedBytes
                    if (left == 0) after = threads.currentThreadAllocatedBytes
                    left == 0
                },
            ) { delta ->
                left--
                intake.begin(delta, camera, translate)
                time.endFrame()
            }
            return after - before
        }
        measure(WARM_UP_FRAMES)
        assertAWindowAllocatesNothing { measure(FRAMES) }
    }

    /**
     * Asserts that one of a few windows of frames, each measured by [window], allocated nothing, and
     * returns how many it measured. The JIT compiler makes a few objects on the running thread as it
     * compiles and recompiles, where what the engine made in each frame would be in every window.
     */
    private fun assertAWindowAllocatesNothing(window: () -> Long): Int {
        val bytes = ArrayList<Long>()
        while (bytes.size < WINDOWS && 0L !in bytes) bytes.add(window())
        println("Windows of $FRAMES frames allocated $bytes bytes.")
        assertTrue(0L in bytes, "Every window of $FRAMES frames allocated, in bytes: $bytes.")
        return bytes.size
    }

    private companion object {
        const val WARM_UP_FRAMES = 20_000
        const val FRAMES = 1_000
        const val WINDOWS = 10
    }
}
