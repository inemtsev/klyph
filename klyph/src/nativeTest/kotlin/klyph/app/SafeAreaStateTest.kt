package klyph.app

import klyph.math.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SafeAreaStateTest {
    @Test
    fun aReportThatChangesNothingPublishesNothing() {
        val state = SafeAreaState(0, 0, 852, 393)
        assertNull(state.changedOrNull(0, 0, 852, 393))
    }

    @Test
    fun aChangeIsKeptAndReturned() {
        val state = SafeAreaState(0, 0, 852, 393)
        assertEquals(Rect(x = 59f, y = 0f, width = 734f, height = 372f), state.changedOrNull(59, 0, 734, 372))
        assertEquals("SafeAreaState(left=59, top=0, width=734, height=372)", state.toString())
        assertNull(state.changedOrNull(59, 0, 734, 372))
    }

    @Test
    fun aChangeOfOneSideAloneIsAChange() {
        val state = SafeAreaState(59, 0, 734, 372)
        assertNotNull(state.changedOrNull(60, 0, 734, 372))
        assertNotNull(state.changedOrNull(60, 1, 734, 372))
        assertNotNull(state.changedOrNull(60, 1, 735, 372))
        assertEquals(Rect(x = 60f, y = 1f, width = 735f, height = 393f), state.changedOrNull(60, 1, 735, 393))
    }
}
