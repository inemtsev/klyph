package klyph.app

import klyph.event.Events
import klyph.event.KeyPressed
import klyph.event.MemoryWarningReceived
import klyph.event.WindowFocusGained
import klyph.event.WindowFocusLost
import klyph.input.Input
import klyph.platform.FingerId
import klyph.platform.KeyCode
import klyph.platform.LifecycleSignal
import klyph.platform.PlatformEvent
import klyph.platform.Scancode
import klyph.render.Camera
import klyph.scene.SceneStack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Opens frames the way `FrameLoop.frame` does, with the platform's events scripted: what each
 * frame reads of [time], [events] and [input] when the background cuts one short.
 */
class FrameIntakeTest {
    private val time = Time(fixedRate = 60)
    private val events = Events()
    private val input = Input()
    private val camera = Camera(viewportWidth = 800f, viewportHeight = 600f)
    private val log = mutableListOf<String>()
    private val lifecycle = AppLifecycle(save = { log += "save" }, suspend = { log += "suspend" }, audio = RecordingAudioSwitch(log))
    private val intake = FrameIntake(time, events, input, SceneStack(), lifecycle)

    /** Opens a frame of [FRAME] whose events [translate] takes in, ending it as the loop does when it goes on. */
    private fun frame(translate: () -> Unit = {}): Boolean {
        val goesOn = intake.begin(FRAME, camera, translate)
        if (goesOn) time.endFrame()
        return goesOn
    }

    private inline fun <reified T : Any> countOf(): Int {
        var count = 0
        events.forEach<T> { count++ }
        return count
    }

    @Test
    fun anOrdinaryFrameDropsTheLastFramesEventsAndStartsTheClock() {
        assertTrue(frame { events.publish(KeyPressed(KeyCode.A, isRepeat = false, Scancode.A)) })
        assertTrue(frame())
        assertEquals(0, countOf<KeyPressed>())
        assertEquals(2L, time.frameCount)
        assertEquals(FRAME * 2, time.elapsed)
    }

    @Test
    fun aFrameCutByTheBackgroundAdvancesNoClockAndKeepsWhatItTookIn() {
        assertTrue(
            frame {
                input.handle(PlatformEvent.KeyDown(KeyCode.A, isRepeat = false, scancode = Scancode.A))
                events.publish(KeyPressed(KeyCode.A, isRepeat = false, Scancode.A))
            },
        )
        assertTrue(input.keyboard.isJustPressed(Scancode.A))

        // The player leaves: the focus goes, and the app reaches the background in the same poll.
        val cut = frame {
            input.handle(PlatformEvent.WindowFocusLost)
            events.publish(WindowFocusLost)
            lifecycle.handle(LifecycleSignal.WILL_ENTER_BACKGROUND)
            lifecycle.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
        }
        assertFalse(cut)
        // Time reads as the first frame left it.
        assertEquals(1L, time.frameCount)
        assertEquals(FRAME, time.elapsed)
        assertEquals(FRAME, time.delta)

        // In the background: a warning, then the return.
        intake.takeInBackground {
            lifecycle.handle(LifecycleSignal.LOW_MEMORY)
            lifecycle.handle(LifecycleSignal.DID_ENTER_FOREGROUND)
            events.publish(WindowFocusGained)
        }

        assertTrue(frame())
        assertEquals(2L, time.frameCount)
        assertEquals(FRAME * 2, time.elapsed)
        // The first frame's events are gone; the cut frame's and the background's reach this one, once.
        assertEquals(0, countOf<KeyPressed>())
        assertEquals(1, countOf<WindowFocusLost>())
        assertEquals(1, countOf<WindowFocusGained>())
        assertEquals(1, countOf<MemoryWarningReceived>())
        // The release the focus loss made is still this frame's edge.
        assertFalse(input.keyboard.isDown(Scancode.A))
        assertTrue(input.keyboard.isJustReleased(Scancode.A))

        assertTrue(frame())
        assertEquals(0, countOf<WindowFocusLost>())
        assertFalse(input.keyboard.isJustReleased(Scancode.A))
    }

    @Test
    fun aFingerLiftedInAFrameCutByTheBackgroundIsListedInTheFirstFrameBack() {
        assertTrue(frame { input.handle(PlatformEvent.FingerDown(FingerId(1u), x = 10f, y = 10f)) })
        val finger = input.fingers.single()
        // A step sees the touch, so only the lift is left for the frames and steps to see.
        input.beginFixedStep()
        input.endFixedStep()
        val cut = frame {
            input.handle(PlatformEvent.FingerUp(FingerId(1u), x = 10f, y = 10f))
            lifecycle.handle(LifecycleSignal.WILL_ENTER_BACKGROUND)
            lifecycle.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
        }
        assertFalse(cut)
        intake.takeInBackground { lifecycle.handle(LifecycleSignal.DID_ENTER_FOREGROUND) }
        assertTrue(frame())
        assertEquals(listOf(finger), input.fingers)
        assertTrue(finger.isJustReleased)
        input.beginFixedStep()
        input.endFixedStep()
        assertTrue(frame())
        assertTrue(input.fingers.isEmpty())
    }

    @Test
    fun lowMemoryPublishesItsEventOnceInTheNextFrame() {
        assertTrue(frame())
        // Doubled, as iOS sends it, between two frames.
        lifecycle.handle(LifecycleSignal.LOW_MEMORY)
        lifecycle.handle(LifecycleSignal.LOW_MEMORY)
        assertEquals(0, countOf<MemoryWarningReceived>())
        assertTrue(frame())
        assertEquals(1, countOf<MemoryWarningReceived>())
        assertTrue(frame())
        assertEquals(0, countOf<MemoryWarningReceived>())
    }

    @Test
    fun aWarningDuringAFramesEventsIsPublishedInThatFrame() {
        assertTrue(frame { lifecycle.handle(LifecycleSignal.LOW_MEMORY) })
        assertEquals(1, countOf<MemoryWarningReceived>())
    }

    @Test
    fun anInactiveAppKeepsItsFrames() {
        assertTrue(frame { lifecycle.handle(LifecycleSignal.WILL_ENTER_BACKGROUND) })
        assertTrue(frame())
        assertEquals(2L, time.frameCount)
    }

    @Test
    fun warningsInTheCutFrameAndTheBackgroundMakeOneEvent() {
        assertTrue(frame())
        assertFalse(
            frame {
                lifecycle.handle(LifecycleSignal.LOW_MEMORY)
                lifecycle.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
            },
        )
        intake.takeInBackground { lifecycle.handle(LifecycleSignal.LOW_MEMORY) }
        intake.takeInBackground { lifecycle.handle(LifecycleSignal.LOW_MEMORY) }
        intake.takeInBackground { lifecycle.handle(LifecycleSignal.DID_ENTER_FOREGROUND) }
        assertTrue(frame { lifecycle.handle(LifecycleSignal.LOW_MEMORY) })
        assertEquals(1, countOf<MemoryWarningReceived>())
        // A warning after that frame starts the count again.
        lifecycle.handle(LifecycleSignal.LOW_MEMORY)
        assertTrue(frame())
        assertEquals(1, countOf<MemoryWarningReceived>())
    }

    @Test
    fun aTripToTheBackgroundAndBackInOneIntakeCutsNoFrame() {
        assertTrue(frame())
        val goesOn = frame {
            lifecycle.handle(LifecycleSignal.WILL_ENTER_BACKGROUND)
            lifecycle.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
            lifecycle.handle(LifecycleSignal.WILL_ENTER_FOREGROUND)
            lifecycle.handle(LifecycleSignal.DID_ENTER_FOREGROUND)
        }
        assertTrue(goesOn)
        assertEquals(2L, time.frameCount)
        assertEquals(listOf("save", "suspend", "pause", "resume"), log)
    }

    @Test
    fun aPressInTheCutFrameAndOneInTheBackgroundAreEachSeenByOneFixedStep() {
        assertTrue(frame())
        assertFalse(
            frame {
                input.handle(PlatformEvent.KeyDown(KeyCode.A, isRepeat = false, scancode = Scancode.A))
                lifecycle.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
            },
        )
        intake.takeInBackground {
            input.handle(PlatformEvent.KeyDown(KeyCode.B, isRepeat = false, scancode = Scancode.B))
            lifecycle.handle(LifecycleSignal.DID_ENTER_FOREGROUND)
        }
        intake.begin(FRAME, camera) {}
        val seen = List(3) {
            input.beginFixedStep()
            val pressed = listOf(Scancode.A, Scancode.B).filter { input.keyboard.isJustPressed(it) }
            input.endFixedStep()
            pressed
        }
        assertEquals(listOf(listOf(Scancode.A, Scancode.B), emptyList(), emptyList()), seen)
        // Outside the steps, the frame sees both presses as its own.
        assertTrue(input.keyboard.isJustPressed(Scancode.A))
        assertTrue(input.keyboard.isJustPressed(Scancode.B))
    }

    @Test
    fun aCutFrameCountsTowardsNeitherTheFrameLimitNorTheScreenshotNumber() {
        val config = AppConfig(frameLimit = 2, screenshot = Screenshot(frame = 2, path = "shot.png"))
        assertTrue(frame())
        assertFalse(config.isLimitReachedBy(time))
        assertFalse(frame { lifecycle.handle(LifecycleSignal.DID_ENTER_BACKGROUND) })
        // The cut frame was no frame: the next one to run is still number 2.
        assertFalse(config.isLimitReachedBy(time))
        intake.takeInBackground { lifecycle.handle(LifecycleSignal.DID_ENTER_FOREGROUND) }
        assertTrue(intake.begin(FRAME, camera) {})
        assertTrue(config.isScreenshotFrame(time))
        time.endFrame()
        assertTrue(config.isLimitReachedBy(time))
    }

    private companion object {
        val FRAME: Duration = 16.milliseconds
    }
}
