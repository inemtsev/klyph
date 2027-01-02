package klyph.physics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PairMemoryTest {
    private val memory = PairMemory()

    @Test
    fun aPairKeptInOneSubstepIsRecalledInTheNextWithWhatWasNoted() {
        memory.ensureCapacity(8)
        memory.forgetAll()
        memory.nextSubstep()
        memory.recordAnchor(3, relX = 1.5f, relY = -2f, relTurn = 0.25f)
        memory.keep(3, firstContact = 10, contacts = 2)
        memory.nextSubstep()
        assertTrue(memory.has(3))
        assertEquals(10, memory.firstContactOf(3))
        assertEquals(2, memory.contactsOf(3))
        assertEquals(1.5f, memory.relXOf(3))
        assertEquals(-2f, memory.relYOf(3))
        assertEquals(0.25f, memory.relTurnOf(3))
    }

    @Test
    fun aPairIsFoundByItsIndexAndNotByAnyOtherIndex() {
        memory.ensureCapacity(8)
        memory.nextSubstep()
        memory.recordAnchor(2, 0f, 0f, 0f)
        memory.keep(2, firstContact = 0, contacts = 1)
        memory.nextSubstep()
        assertFalse(memory.has(1))
        assertFalse(memory.has(3))
        assertTrue(memory.has(2))
    }

    @Test
    fun aPairIsRecalledInTheNextSubstepButNotTheOneAfterWithoutBeingKept() {
        memory.ensureCapacity(8)
        memory.nextSubstep()
        memory.recordAnchor(2, 0f, 0f, 0f)
        memory.keep(2, firstContact = 0, contacts = 1)
        memory.nextSubstep()
        assertTrue(memory.has(2))
        memory.nextSubstep()
        assertFalse(memory.has(2), "a pair not kept again in a substep is forgotten")
    }

    @Test
    fun aNewStepForgetsEveryPairEvenOneJustKept() {
        memory.ensureCapacity(8)
        memory.nextSubstep()
        memory.recordAnchor(2, 0f, 0f, 0f)
        memory.keep(2, firstContact = 0, contacts = 1)
        memory.forgetAll()
        memory.nextSubstep()
        assertFalse(memory.has(2))
    }

    @Test
    fun keepUpdatesContactRangeWhilePreservingAnchor() {
        memory.ensureCapacity(8)
        memory.nextSubstep()
        memory.recordAnchor(4, relX = 3f, relY = 4f, relTurn = 0.5f)
        memory.keep(4, firstContact = 5, contacts = 2)
        memory.nextSubstep()
        assertTrue(memory.has(4))
        memory.keep(4, firstContact = 12, contacts = 1)
        memory.nextSubstep()
        assertTrue(memory.has(4))
        assertEquals(12, memory.firstContactOf(4))
        assertEquals(1, memory.contactsOf(4))
        assertEquals(3f, memory.relXOf(4))
        assertEquals(4f, memory.relYOf(4))
        assertEquals(0.5f, memory.relTurnOf(4))
    }

    @Test
    fun morePairsThanItStartedWithAreAllKept() {
        val pairs = 1000
        memory.ensureCapacity(pairs)
        memory.nextSubstep()
        for (i in 0 until pairs) {
            memory.recordAnchor(i, relX = i.toFloat(), relY = 0f, relTurn = 0f)
            memory.keep(i, firstContact = 2 * i, contacts = 2)
        }
        memory.nextSubstep()
        for (i in 0 until pairs) {
            assertTrue(memory.has(i), "pair $i")
            assertEquals(2 * i, memory.firstContactOf(i), "pair $i")
            assertEquals(i.toFloat(), memory.relXOf(i), "pair $i")
        }
    }
}
