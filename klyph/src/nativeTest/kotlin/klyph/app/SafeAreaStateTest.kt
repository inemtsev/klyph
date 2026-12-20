package klyph.app

import klyph.math.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SafeAreaStateTest {
    @Test
    fun theFirstAreaIsKeptButNotNews() {
        val state = SafeAreaState()
        assertNull(state.changedOrNull(0f, 0f, 852f, 393f))
        assertNull(state.changedOrNull(0f, 0f, 852f, 393f))
    }

    @Test
    fun aChangeIsKeptAndReturned() {
        val state = SafeAreaState()
        state.changedOrNull(0f, 0f, 852f, 393f)
        assertEquals(Rect(x = 59f, y = 0f, width = 734f, height = 372f), state.changedOrNull(59f, 0f, 734f, 372f))
        assertEquals("SafeAreaState(x=59.0, y=0.0, width=734.0, height=372.0)", state.toString())
        assertNull(state.changedOrNull(59f, 0f, 734f, 372f))
    }

    @Test
    fun aChangeOfOneSideAloneIsAChange() {
        val state = SafeAreaState()
        state.changedOrNull(59f, 0f, 734f, 372f)
        assertNotNull(state.changedOrNull(60f, 0f, 734f, 372f))
        assertNotNull(state.changedOrNull(60f, 1f, 734f, 372f))
        assertNotNull(state.changedOrNull(60f, 1f, 735f, 372f))
        assertEquals(Rect(x = 60f, y = 1f, width = 735f, height = 393f), state.changedOrNull(60f, 1f, 735f, 393f))
    }
}
