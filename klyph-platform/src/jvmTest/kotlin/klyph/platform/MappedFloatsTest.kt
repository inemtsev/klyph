package klyph.platform

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The stores and copies of [MappedFloats] over the JVM's [MappedMemory], an array the test can read back. */
class MappedFloatsTest {
    private val memory = FloatArray(6)
    private val mapped = MappedFloats(memory)
    private val source = floatArrayOf(1f, 2f, 3f)

    @Test
    fun setStoresAtItsIndex() {
        mapped[0] = 1.5f
        mapped[5] = -2f
        assertContentEquals(floatArrayOf(1.5f, 0f, 0f, 0f, 0f, -2f), memory)
    }

    @Test
    fun copyFromCopiesTheWholeSourceOrASliceOfIt() {
        mapped.copyFrom(source, destinationIndex = 0)
        mapped.copyFrom(source, destinationIndex = 4, sourceStart = 1, count = 2)
        assertContentEquals(floatArrayOf(1f, 2f, 3f, 0f, 2f, 3f), memory)
    }

    @Test
    fun copyFromWithACountOfZeroCopiesNothing() {
        // Past the end of the memory, where a copy of any length would fail.
        mapped.copyFrom(source, destinationIndex = 100, count = 0)
        mapped.copyFrom(source, destinationIndex = 0, sourceStart = 3)
        assertContentEquals(FloatArray(6), memory)
    }

    @Test
    fun copyFromRejectsANegativeDestinationOrASliceOutsideTheSource() {
        fun rejection(destinationIndex: Int = 0, sourceStart: Int = 0, count: Int = 1) =
            assertFailsWith<IllegalArgumentException> {
                mapped.copyFrom(source, destinationIndex, sourceStart = sourceStart, count = count)
            }.message
        assertEquals("Destination index -1 is negative.", rejection(destinationIndex = -1))
        assertEquals("Copy slice [-1, 1] is outside 0..3.", rejection(sourceStart = -1))
        assertEquals("Copy slice [4, 0] is outside 0..3.", rejection(sourceStart = 4, count = 0))
        assertEquals("Copy slice [2, 2] is outside 0..3.", rejection(sourceStart = 2, count = 2))
        assertEquals("Copy slice [0, -1] is outside 0..3.", rejection(count = -1))
        assertContentEquals(FloatArray(6), memory)
    }
}
