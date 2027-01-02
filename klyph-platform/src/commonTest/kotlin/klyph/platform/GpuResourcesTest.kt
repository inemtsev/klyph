package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The checks of the functions that take a [GpuDevice]. The device and the buffer are null, so a call that got past its
 * check to SDL would fail with an [SdlException]. A [GpuDevice] asks SDL for its driver as it is made, so on the JVM this
 * needs the JNI library.
 */
class GpuResourcesTest {
    private val device = GpuDevice(0L)
    private val staging = TransferBuffer(0L)

    private fun rejection(block: () -> Unit): String? = assertFailsWith<IllegalArgumentException> { block() }.message

    @Test
    fun buffersRejectASizeThatIsNotPositive() {
        assertEquals("Buffer size 0 is not positive.", rejection { device.createBuffer(BufferUsage.VERTEX, 0) })
        assertEquals("Transfer buffer size -1 is not positive.", rejection { device.createTransferBuffer(-1) })
    }

    @Test
    fun createTextureRejectsASizeThatIsNotPositive() {
        assertEquals("Texture width 0 is not positive.", rejection { device.createTexture(0, 4) })
        assertEquals("Texture height -1 is not positive.", rejection { device.createTexture(4, -1) })
    }

    @Test
    fun createShaderRejectsEmptyCodeAndNegativeCounts() {
        fun create(code: ByteArray, samplers: Int = 0, uniformBuffers: Int = 0) {
            device.createShader(
                code,
                ShaderFormat.MSL,
                ShaderStage.VERTEX,
                entryPoint = "main0",
                samplers = samplers,
                uniformBuffers = uniformBuffers,
            )
        }
        assertEquals("Shader code is empty.", rejection { create(ByteArray(0)) })
        assertEquals(
            "Shader resource counts -1, 0, 0, 0 include a negative value.",
            rejection { create(byteArrayOf(1), samplers = -1) },
        )
        assertEquals(
            "Shader resource counts 0, 0, 0, -2 include a negative value.",
            rejection { create(byteArrayOf(1), uniformBuffers = -2) },
        )
    }

    @Test
    fun writeRejectsACountOutsideTheArray() {
        assertEquals("Count 2 is outside 0..1.", rejection { device.write(staging, floatArrayOf(1f), count = 2) })
        assertEquals("Count -1 is outside 0..1.", rejection { device.write(staging, floatArrayOf(1f), count = -1) })
    }

    @Test
    fun writingNothingDoesNotMapTheBuffer() {
        device.write(staging, ByteArray(0))
        device.write(staging, floatArrayOf(1f), count = 0)
        assertFailsWith<SdlException> { device.write(staging, byteArrayOf(1)) }
        assertFailsWith<SdlException> { device.write(staging, floatArrayOf(1f), count = 1) }
    }
}
