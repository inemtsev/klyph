package klyph.app

import klyph.event.Events
import klyph.input.Input
import klyph.platform.LifecycleSignal
import klyph.render.Camera
import klyph.scene.SceneStack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

/**
 * Drives [FrameDriver] and the real [FrameIntake] as `FrameLoop` does, with a scripted clock and
 * scripted lifecycle signals, as the phone would send them, and no window, GPU or SDL: each frame
 * takes [FRAME] of the clock, each sleep in the background takes a second, and a frame's event
 * intake or a poll in the background sends the signals the script holds for it, twice each as iOS
 * does. A frame that goes on past its intake stands for the systems and the drawing.
 */
class FrameDriverTest {
    private val clock = TestTimeSource()
    private val log = mutableListOf<String>()
    private val lifecycle = AppLifecycle(suspend = { log += "suspend" }, audio = RecordingAudioSwitch(log))
    private val time = Time(fixedRate = 60)
    private val intake = FrameIntake(time, Events(), Input(), SceneStack(), lifecycle)
    private val camera = Camera(viewportWidth = 800f, viewportHeight = 600f)

    /** The delta of each frame that went on past its intake, in order. */
    private val deltas = mutableListOf<Duration>()

    /** Signals sent during the event intake of call number `key` of the frame, counted from 1. */
    private val duringFrame = mutableMapOf<Int, List<LifecycleSignal>>()

    /** Signals sent during poll number `key` in the background, counted from 1 across the run. */
    private val duringPoll = mutableMapOf<Int, List<LifecycleSignal>>()

    private var frameCalls = 0
    private var polls = 0
    private var isQuitRequested = false

    private fun send(signals: List<LifecycleSignal>?) {
        signals?.forEach { signal -> repeat(2) { lifecycle.handle(signal) } }
    }

    /**
     * Runs frames until [frames] have gone on past their intake or a quit is requested, then logs
     * `after`. A positive [quitDuring] asks to quit during that background poll, a negative one
     * during the intake of that frame call.
     */
    private fun run(frames: Int, config: AppConfig = AppConfig(), quitDuring: Int? = null) {
        val driver = FrameDriver(
            clock = clock,
            lifecycle = lifecycle,
            config = config,
            pollInBackground = {
                polls++
                log += "poll"
                intake.takeInBackground {
                    send(duringPoll[polls])
                    if (polls == quitDuring) isQuitRequested = true
                }
            },
            sleep = { duration ->
                log += "sleep"
                clock += duration.coerceAtLeast(1.seconds)
            },
        )
        driver.run(isQuitRequested = { isQuitRequested || deltas.size >= frames }) { delta ->
            frameCalls++
            val goesOn = intake.begin(delta, camera) {
                send(duringFrame[frameCalls])
                if (quitDuring == -frameCalls) isQuitRequested = true
            }
            if (goesOn) {
                deltas += delta
                log += "frame"
                time.endFrame()
            }
            clock += FRAME
        }
        // Where FrameLoop makes the scenes leave and runs SHUTDOWN.
        log += "after"
    }

    @Test
    fun inactiveKeepsFramesComing() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND)
        run(frames = 10)
        assertEquals(ordinaryDeltas(10), deltas)
        assertEquals(LifecycleState.INACTIVE, lifecycle.state)
        assertEquals(List(10) { "frame" } + "after", log)
    }

    @Test
    fun backgroundStopsFramesAndPausesTheSound() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND)
        duringPoll[60] = listOf(LifecycleSignal.WILL_ENTER_FOREGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        run(frames = 5)
        val expected = listOf("frame", "frame", "suspend", "pause") +
            List(59) { listOf("poll", "sleep") }.flatten() +
            listOf("poll", "resume", "frame", "frame", "frame", "after")
        assertEquals(expected, log)
    }

    @Test
    fun aReturnGivesAnOrdinaryDeltaAndNoCatchUpSteps() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND)
        // A minute away.
        duringPoll[60] = listOf(LifecycleSignal.WILL_ENTER_FOREGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        run(frames = 6)
        // Two frames, the cut one, then the four after the return as long as the ones before.
        assertEquals(ordinaryDeltas(6), deltas)
        // The game's clock saw six ordinary frames, so at 60 steps a second no frame ran two steps.
        assertEquals(6L, time.frameCount)
        assertEquals(FRAME * 5, time.elapsed)
        val stepper = FixedStepper(time.fixedDelta, maxStepsPerFrame = 4)
        val steps = deltas.map { stepper.accumulate(it) }
        assertTrue(steps.all { it <= 1 }, "Steps per frame were $steps.")
    }

    @Test
    fun aFrameDeltaFromTheConfigIsUntouched() {
        duringFrame[2] = listOf(LifecycleSignal.DID_ENTER_BACKGROUND)
        duringPoll[3] = listOf(LifecycleSignal.DID_ENTER_FOREGROUND)
        run(frames = 4, config = AppConfig(frameDelta = 10.milliseconds))
        assertEquals(List(4) { 10.milliseconds }, deltas)
    }

    @Test
    fun aQuitInTheBackgroundEndsTheLoopAndReachesTheCodeAfterIt() {
        duringFrame[2] = listOf(LifecycleSignal.DID_ENTER_BACKGROUND)
        run(frames = 100, quitDuring = 3)
        assertEquals(listOf("frame", "suspend", "pause", "poll", "sleep", "poll", "sleep", "poll", "after"), log)
        assertTrue(lifecycle.isInBackground)
    }

    @Test
    fun aQuitInTheCutFrameEndsTheLoopWithNoPoll() {
        duringFrame[2] = listOf(LifecycleSignal.DID_ENTER_BACKGROUND)
        run(frames = 100, quitDuring = -2)
        assertEquals(listOf("frame", "suspend", "pause", "after"), log)
        assertEquals(1L, time.frameCount)
    }

    /** The deltas of [count] frames that each take [FRAME]: the first starts as the loop does, after no time. */
    private fun ordinaryDeltas(count: Int): List<Duration> = listOf(Duration.ZERO) + List(count - 1) { FRAME }

    private companion object {
        val FRAME: Duration = 16.milliseconds
    }
}
