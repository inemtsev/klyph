package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GpuCommandsTest {
    // The guards run before SDL sees a handle, so these never point at anything and are never read.
    private val pass = CopyPass(1L)
    private val source = TransferBuffer(2L)
    private val destination = GpuTexture(3L)

    private fun rejection(width: Int = 4, height: Int = 4, sourceOffset: Int = 0, x: Int = 0, y: Int = 0): String? =
        assertFailsWith<IllegalArgumentException> {
            pass.uploadToTexture(source, destination, width, height, sourceOffset = sourceOffset, x = x, y = y)
        }.message

    @Test
    fun uploadToTextureRejectsAnEmptyOrNegativeSize() {
        assertEquals("Upload width 0 is not positive.", rejection(width = 0))
        assertEquals("Upload height -2 is not positive.", rejection(height = -2))
    }

    @Test
    fun uploadToTextureRejectsANegativeOffsetOrCorner() {
        assertEquals("Upload source offset -4 is negative.", rejection(sourceOffset = -4))
        assertEquals("Upload corner (-1, 0) is negative.", rejection(x = -1))
        assertEquals("Upload corner (0, -3) is negative.", rejection(y = -3))
    }

    @Test
    fun setScissorRejectsANegativeCornerOrSize() {
        val pass = RenderPass(1L)
        fun rejection(x: Int = 0, y: Int = 0, width: Int = 4, height: Int = 4) =
            assertFailsWith<IllegalArgumentException> { pass.setScissor(x, y, width, height) }.message
        assertEquals("Scissor corner (-1, 0) is negative.", rejection(x = -1))
        assertEquals("Scissor corner (0, -2) is negative.", rejection(y = -2))
        assertEquals("Scissor size -3x4 is negative.", rejection(width = -3))
        assertEquals("Scissor size 4x-5 is negative.", rejection(height = -5))
    }

    @Test
    fun blitRejectsAnEmptyOrNegativeSize() {
        fun rejection(width: Int = 4, height: Int = 4) = assertFailsWith<IllegalArgumentException> {
            CommandBuffer(1L).blit(GpuTexture(2L), destination, width, height)
        }.message
        assertEquals("Blit size 0x4 is not positive.", rejection(width = 0))
        assertEquals("Blit size 4x-1 is not positive.", rejection(height = -1))
    }
}
