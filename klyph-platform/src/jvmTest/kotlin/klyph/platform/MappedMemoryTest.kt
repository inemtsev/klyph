package klyph.platform

import klyph.platform.sdl.SDL_GPU_BLENDFACTOR_ONE
import klyph.platform.sdl.SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA
import klyph.platform.sdl.SDL_GPU_BLENDFACTOR_SRC_ALPHA
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The JVM's stand-in for mapped GPU memory: the arrays, what is stored in them, and the copy that ends a mapping. */
class MappedMemoryTest {
    private val arrays = TransferArrays()

    @Test
    fun aBufferHasOneArrayOfItsSizeForItsWholeLife() {
        arrays.add(100L, sizeInBytes = 64)
        arrays.add(200L, sizeInBytes = 7)
        val floats = arrays.floatsOf(100L)
        assertEquals(16, floats.size)
        assertEquals(1, arrays.floatsOf(200L).size)
        assertSame(floats, arrays.floatsOf(100L))
        arrays.remove(100L)
        assertFailsWith<IllegalStateException> { arrays.floatsOf(100L) }
        arrays.add(100L, sizeInBytes = 128)
        assertNotSame(floats, arrays.floatsOf(100L))
        assertEquals(32, arrays.floatsOf(100L).size)
    }

    @Test
    fun aBufferAtTheAddressOfAnotherReplacesIt() {
        arrays.add(100L, sizeInBytes = 64)
        val floats = arrays.floatsOf(100L)
        arrays.add(100L, sizeInBytes = 8)
        assertNotSame(floats, arrays.floatsOf(100L))
        assertEquals("TransferArrays(size=1)", arrays.toString())
    }

    @Test
    fun manyBuffersKeepTheirOwnArraysAsOthersGo() {
        for (buffer in 1L..50L) {
            arrays.add(buffer, sizeInBytes = buffer.toInt() * 4)
            arrays.floatsOf(buffer)[0] = buffer.toFloat()
            arrays.setMemory(buffer, buffer * 1000)
        }
        for (buffer in 1L..50L step 3) arrays.remove(buffer)
        // One that was never added, as the buffer of a frame capture is not.
        arrays.remove(999L)
        for (buffer in 1L..50L) {
            if (buffer % 3 == 1L) continue
            assertEquals(buffer.toInt(), arrays.floatsOf(buffer).size)
            assertEquals(buffer.toFloat(), arrays.floatsOf(buffer)[0])
            assertEquals(buffer * 1000, arrays.takeMemory(buffer))
            assertEquals(0L, arrays.takeMemory(buffer))
        }
    }

    @Test
    fun theSettersStoreWhereTheyAreAsked() {
        val memory = FloatArray(8)
        val mapped = MappedFloats(memory)
        mapped[1] = 1.5f
        mapped.copyFrom(floatArrayOf(10f, 11f, 12f, 13f), destinationIndex = 4, sourceStart = 1, count = 2)
        assertContentEquals(floatArrayOf(0f, 1.5f, 0f, 0f, 11f, 12f, 0f, 0f), memory)
    }

    /** SDL refuses the null device after the copy, so the copy can be seen in memory of the test's own. */
    @Test
    fun theEndOfAMappingCopiesTheFloatsWritten() {
        val memory = SdlTestJni.allocateFloats(6)
        try {
            val floats = floatArrayOf(1f, -2.5f, Float.NaN, 4f, 5f, 6f)
            val copied = FloatArray(6)
            Jni.unmapTransferBuffer(device = 0L, buffer = 0L, memory, floats, count = 3)
            SdlTestJni.readFloats(memory, copied)
            assertContentEquals(floatArrayOf(1f, -2.5f, Float.NaN, 0f, 0f, 0f), copied)
            Jni.unmapTransferBuffer(device = 0L, buffer = 0L, memory, floats, count = 6)
            SdlTestJni.readFloats(memory, copied)
            assertContentEquals(floats, copied)
            // Without a mapping there is nowhere to copy to, and a count of 0 copies nothing.
            Jni.unmapTransferBuffer(device = 0L, buffer = 0L, memory = 0L, floats, count = 0)
        } finally {
            SdlTestJni.freeFloats(memory)
        }
    }

    @Test
    fun mappingAndStoringEveryFrameAllocatesNothing() {
        val memory = SdlTestJni.allocateFloats(1_600)
        try {
            arrays.add(100L, sizeInBytes = 6_400)
            fun frames() {
                repeat(1_000) {
                    val mapped = MappedFloats(arrays.floatsOf(100L))
                    arrays.setMemory(100L, memory)
                    for (index in 0..<1_600) mapped[index] = index.toFloat()
                    Jni.unmapTransferBuffer(device = 0L, buffer = 0L, arrays.takeMemory(100L), arrays.floatsOf(100L), count = 1_600)
                }
            }
            frames()
            val objects = allocationsOf { frames() }
            assertTrue(objects < 100, "1000 mappings allocated $objects objects.")
        } finally {
            SdlTestJni.freeFloats(memory)
        }
    }

    @Test
    fun blendModesHaveTheFactorsOfTheirFormulas() {
        fun factorsOf(blend: BlendMode) = blend.sourceFactor to blend.destinationFactor
        assertEquals(SDL_GPU_BLENDFACTOR_SRC_ALPHA to SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA, factorsOf(BlendMode.ALPHA))
        assertEquals(SDL_GPU_BLENDFACTOR_ONE to SDL_GPU_BLENDFACTOR_ONE_MINUS_SRC_ALPHA, factorsOf(BlendMode.PREMULTIPLIED))
        assertEquals(SDL_GPU_BLENDFACTOR_ONE to SDL_GPU_BLENDFACTOR_ONE, factorsOf(BlendMode.ADDITIVE))
    }
}
