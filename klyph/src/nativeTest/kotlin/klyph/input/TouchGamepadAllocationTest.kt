package klyph.input

import klyph.platform.GamepadAxis
import klyph.platform.GamepadButton
import klyph.platform.PlatformEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** The part of [TouchGamepadTest] that counts objects with the garbage collector, which only Kotlin/Native has. */
class TouchGamepadAllocationTest : TouchGamepadHarness() {
    @Test
    fun aShownPadWithMovingThumbsAllocatesNothing() {
        input = Input(events, touchSimulation = TouchSimulation.MOUSE, mouseEmulation = MouseEmulation.NONE, screen = screen)
        val gamepad = show()
        frame(down(1, 150f, 250f), down(2, 550f, 150f), down(3, 696f, 346f))
        val frames = 2_000
        val there = arrayOf<PlatformEvent>(move(1, 170f, 260f), move(2, 530f, 170f), move(3, 700f, 350f))
        val back = arrayOf<PlatformEvent>(move(1, 150f, 250f), move(2, 550f, 150f), move(3, 696f, 346f))
        var sum = 0f
        fun moving() {
            repeat(frames) { index ->
                frameOf(if (index % 2 == 0) there else back)
                sum += gamepad.axis(GamepadAxis.LEFT_X) + gamepad.axis(GamepadAxis.RIGHT_Y)
                if (gamepad.isDown(GamepadButton.SOUTH)) sum += 1f
            }
        }
        val finger = input.fingers[0]
        fun publishing() {
            repeat(frames) {
                events.endFrame()
                repeat(3) { events.publish(klyph.event.FingerMoved(finger, x = 1f, y = 1f, dx = 0f, dy = 0f)) }
            }
        }
        moving()
        publishing()
        val eventCount = allocationsOf { publishing() }
        val count = allocationsOf { moving() } - eventCount
        assertEquals(0L, count, "$frames frames with three thumbs moving made $count objects beyond their finger events.")
        assertNotNull(sum)
    }
}
