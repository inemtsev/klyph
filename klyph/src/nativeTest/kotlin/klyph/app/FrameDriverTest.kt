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
import kotlin.time.Duration.Companion.minutes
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
    private val lifecycle = AppLifecycle(save = { log += "save" }, suspend = { log += "suspend" }, audio = RecordingAudioSwitch(log))
    private val time = Time(fixedRate = 60)
    private val intake = FrameIntake(time, Events(), Input(), SceneStack(), lifecycle)
    private val camera = Camera(viewportWidth = 800f, viewportHeight = 600f)

    /** The delta of each frame that went on past its intake, in order. */
    private val deltas = mutableListOf<Duration>()

    /** What `App.isActive` read in each frame that went on past its intake, in order. */
    private val activeInFrames = mutableListOf<Boolean>()

    /** Signals sent during the event intake of call number `key` of the frame, counted from 1. */
    private val duringFrame = mutableMapOf<Int, List<LifecycleSignal>>()

    /** Signals sent during poll number `key` in the background, counted from 1 across the run. */
    private val duringPoll = mutableMapOf<Int, List<LifecycleSignal>>()

    /** What happens in the event intake of call number `key` of the frame, after the signals of [duringFrame]. */
    private val duringIntake = mutableMapOf<Int, () -> Unit>()

    /** What happens during the systems of call number `key` of the frame, after its intake. */
    private val duringSystems = mutableMapOf<Int, () -> Unit>()

    private var frameCalls = 0
    private var polls = 0
    private var isQuitRequested = false

    private fun send(signals: List<LifecycleSignal>?) {
        signals?.forEach { signal -> repeat(2) { lifecycle.handle(signal) } }
    }

    /**
     * Runs frames until [frames] have gone on past their intake or a quit is requested, then ends
     * the run as `FrameLoop` does, through [endRun], logging `save` for the save actions, `exit`
     * for the scenes' exits and `shutdown` for SHUTDOWN. A positive [quitDuring] asks to quit during that background poll, a negative one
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
                duringIntake[frameCalls]?.invoke()
                if (quitDuring == -frameCalls) isQuitRequested = true
            }
            if (goesOn) {
                deltas += delta
                activeInFrames += lifecycle.isActive
                log += "frame"
                duringSystems[frameCalls]?.invoke()
                time.endFrame()
            }
            clock += FRAME
        }
        // What FrameLoop does after the loop: the save actions, the scenes' exits and SHUTDOWN.
        endRun(lifecycle, exitScenes = { log += "exit" }, shutdown = { log += "shutdown" })
    }

    @Test
    fun inactiveKeepsFramesComing() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND)
        run(frames = 10)
        assertEquals(ordinaryDeltas(10), deltas)
        assertEquals(LifecycleState.INACTIVE, lifecycle.state)
        assertEquals(List(10) { "frame" } + END, log)
    }

    @Test
    fun backgroundStopsFramesAndPausesTheSound() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND)
        duringPoll[60] = listOf(LifecycleSignal.WILL_ENTER_FOREGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        run(frames = 5)
        val expected = listOf("frame", "frame", "save", "suspend", "pause") +
            List(59) { listOf("poll", "sleep") }.flatten() +
            listOf("poll", "resume", "frame", "frame", "frame") + END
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
    fun aWholeTripInsideOneIntakeGivesTheNextFrameAnOrdinaryDelta() {
        // The phone suspends the process inside a poll of the intake and wakes it there.
        duringIntake[3] = ::tripToTheBackground
        run(frames = 6)
        assertOrdinaryFrames(6)
        assertEquals(listOf("frame", "frame", "save", "suspend", "pause", "resume", "frame", "frame", "frame", "frame") + END, log)
    }

    @Test
    fun aWholeTripDuringTheSystemsGivesTheNextFrameAnOrdinaryDelta() {
        duringSystems[3] = ::tripToTheBackground
        run(frames = 6)
        assertOrdinaryFrames(6)
    }

    @Test
    fun aWholeTripInsideTheIntakeOfTheFirstFrameBackGivesTheFrameAfterAnOrdinaryDelta() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND)
        duringPoll[5] = listOf(LifecycleSignal.WILL_ENTER_FOREGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        // The frame back is call 4; a second trip begins and ends in its intake.
        duringIntake[4] = ::tripToTheBackground
        run(frames = 6)
        assertOrdinaryFrames(6)
    }

    /**
     * Sends the app to the background and back, as the phone does when the player goes home and
     * returns, with a minute away in between.
     */
    private fun tripToTheBackground() {
        send(listOf(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND))
        clock += 1.minutes
        send(listOf(LifecycleSignal.WILL_ENTER_FOREGROUND, LifecycleSignal.DID_ENTER_FOREGROUND))
    }

    /**
     * Asserts that [count] frames ran, each with an ordinary delta, so the game's clock and the
     * scene clocks, which take the same delta, saw no time away, and no frame ran a catch-up step.
     */
    private fun assertOrdinaryFrames(count: Int) {
        assertEquals(ordinaryDeltas(count), deltas)
        assertEquals(count.toLong(), time.frameCount)
        assertEquals(FRAME * (count - 1), time.elapsed)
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
        // The save actions ran on the way to the background and no frame ran since, so the end runs them no second time.
        assertEquals(listOf("frame", "save", "suspend", "pause", "poll", "sleep", "poll", "sleep", "poll", "exit", "shutdown"), log)
        assertTrue(lifecycle.isInBackground)
    }

    @Test
    fun aQuitInTheCutFrameEndsTheLoopWithNoPoll() {
        duringFrame[2] = listOf(LifecycleSignal.DID_ENTER_BACKGROUND)
        run(frames = 100, quitDuring = -2)
        assertEquals(listOf("frame", "save", "suspend", "pause", "exit", "shutdown"), log)
        assertEquals(1L, time.frameCount)
    }

    @Test
    fun aDesktopReadsActiveInEveryFrame() {
        // A desktop sends no lifecycle signal, so a window without the focus still reads active.
        run(frames = 5)
        assertEquals(List(5) { true }, activeInFrames)
    }

    @Test
    fun aLockReadsInactiveForBothOfItsDepartures() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND)
        duringFrame[5] = listOf(LifecycleSignal.DID_ENTER_FOREGROUND)
        // The second departure goes straight to the background, cutting frame call 7.
        duringFrame[7] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND)
        duringPoll[3] = listOf(LifecycleSignal.WILL_ENTER_FOREGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        run(frames = 8)
        // The first frame back has not seen that departure, so it reads inactive; the next reads active.
        assertEquals(listOf(true, true, false, false, true, true, false, true), activeInFrames)
    }

    @Test
    fun aTripInOneIntakeReadsInactiveInTheFirstFrameBackOnly() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND)
        duringPoll[2] = listOf(LifecycleSignal.WILL_ENTER_FOREGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        run(frames = 5)
        assertEquals(listOf(true, true, false, true, true), activeInFrames)
    }

    @Test
    fun aWholeTripInsideOneIntakeReadsInactiveInThatFrame() {
        duringIntake[3] = ::tripToTheBackground
        run(frames = 5)
        assertEquals(listOf(true, true, false, true, true), activeInFrames)
    }

    @Test
    fun aWholeTripDuringTheSystemsReadsInactiveInTheNextFrame() {
        duringSystems[3] = ::tripToTheBackground
        run(frames = 5)
        // Frame 3 read before the trip; frame 4 is the first to run after it.
        assertEquals(listOf(true, true, true, false, true), activeInFrames)
    }

    @Test
    fun controlCenterReadsInactiveWhileOpenAndNoFrameLonger() {
        duringFrame[3] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND)
        duringFrame[5] = listOf(LifecycleSignal.DID_ENTER_FOREGROUND)
        run(frames = 7)
        assertEquals(listOf(true, true, false, false, true, true, true), activeInFrames)
    }

    @Test
    fun aQuitThatComesWithTheReturnSavesNoSecondTime() {
        duringFrame[2] = listOf(LifecycleSignal.WILL_ENTER_BACKGROUND, LifecycleSignal.DID_ENTER_BACKGROUND)
        duringPoll[2] = listOf(LifecycleSignal.WILL_ENTER_FOREGROUND, LifecycleSignal.DID_ENTER_FOREGROUND)
        run(frames = 100, quitDuring = 2)
        assertEquals(listOf("frame", "save", "suspend", "pause", "poll", "sleep", "poll", "resume", "exit", "shutdown"), log)
    }

    /** The deltas of [count] frames that each take [FRAME]: the first starts as the loop does, after no time. */
    private fun ordinaryDeltas(count: Int): List<Duration> = listOf(Duration.ZERO) + List(count - 1) { FRAME }

    private companion object {
        val FRAME: Duration = 16.milliseconds

        /** What the end of a run logs when a frame has run its systems since the save actions last ran, or they never ran. */
        val END: List<String> = listOf("save", "exit", "shutdown")
    }
}
