package klyph.input

import klyph.event.FingerMoved
import klyph.platform.PlatformEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The part of [FingerInputTest] that counts objects with the garbage collector, which only Kotlin/Native has. */
class FingerInputAllocationTest : FingerInputHarness() {
    /**
     * Frames with fingers held, read every frame, and frames with fingers moving make no object in
     * [Input] beyond the [FingerMoved] events, whose cost the same publishing alone gives. The count
     * is the garbage collector's, as in klyph-physics' `AllocationTest`. The mouse emulation is off,
     * since the mouse makes its own vectors when it moves, as a real mouse does.
     */
    @Test
    fun heldAndMovingFingersAllocateNothing() {
        input = Input(events, mouseEmulation = MouseEmulation.NONE, screen = screen)
        frame(down(1, 10f, 10f), down(2, 20f, 20f), down(3, 30f, 30f))
        val frames = 2_000
        val none = emptyArray<PlatformEvent>()
        var pressedInStep = 0
        fun held() {
            repeat(frames) {
                frameOf(none)
                input.beginFixedStep()
                if (input.fingers[0].isJustPressed) pressedInStep++
                input.endFixedStep()
                for (i in 0 until input.fingers.size) {
                    val finger = input.fingers[i]
                    finger.position
                    finger.worldPosition
                    finger.delta
                }
            }
        }
        held()
        val heldCount = allocationsOf { held() }
        assertTrue(heldCount < frames / 10, "$frames frames with fingers held made $heldCount objects.")

        val there = Array(3) { move(it + 1, 100f, 100f, 1f, 1f) }
        val back = Array(3) { move(it + 1, 10f, 10f, -1f, -1f) }
        fun moving() {
            repeat(frames) { index ->
                frameOf(if (index % 2 == 0) there else back)
                input.beginFixedStep()
                if (input.fingers[0].isJustPressed) pressedInStep++
                input.endFixedStep()
            }
        }
        val finger = input.fingers[0]
        fun publishing() {
            repeat(frames) {
                events.endFrame()
                repeat(3) { events.publish(FingerMoved(finger, x = 1f, y = 1f, dx = 1f, dy = 1f)) }
            }
        }
        moving()
        publishing()
        val events = allocationsOf { publishing() }
        val movingCount = allocationsOf { moving() } - events
        assertTrue(movingCount < frames / 10, "$frames frames with three fingers moving made $movingCount objects beyond their events.")
        // The touches of the first frame, which ran no step, reached the first step and no other.
        assertEquals(1, pressedInStep)
    }
}
