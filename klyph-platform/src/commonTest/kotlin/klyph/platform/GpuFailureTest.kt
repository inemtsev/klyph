package klyph.platform

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Calls SDL's GPU functions with no device, since a test cannot count on a GPU. SDL refuses a null
 * device, buffer or pass and does nothing, so these show that each call reaches SDL and that its
 * failure comes back as this module reports it.
 */
class GpuFailureTest {
    private val device by lazy { GpuDevice(0L) }
    private val commands = CommandBuffer(0L)

    @BeforeTest
    fun startSdl() {
        Sdl.init(setOf(Subsystem.EVENTS))
    }

    @AfterTest
    fun stopSdl() {
        Sdl.quit()
    }

    private fun assertFailsIn(call: String, block: () -> Unit) {
        val message = assertFailsWith<SdlException> { block() }.message.orEmpty()
        assertTrue(message.startsWith(call), "The failure of $call says: $message")
    }

    @Test
    fun aDeviceNeedsTheVideoSubsystem() {
        assertFailsIn("SDL_CreateGPUDevice") { GpuDevice(setOf(ShaderFormat.SPIRV, ShaderFormat.MSL)) }
        assertFailsWith<IllegalArgumentException> { GpuDevice(emptySet()) }
    }

    @Test
    fun aDeviceThatIsNotThereHasNoDriverOrShaderFormats() {
        assertNull(platformGpuDriverName(0L))
        assertEquals("unknown", device.driverName)
        assertEquals(emptySet(), device.shaderFormats)
    }

    @Test
    fun resourcesThatCannotBeMadeNameTheCallThatFailed() {
        assertFailsIn("SDL_CreateGPUTransferBuffer") { device.createTransferBuffer(64) }
        assertFailsIn("SDL_CreateGPUBuffer") { device.createBuffer(BufferUsage.STORAGE_READ, 64) }
        assertFailsIn("SDL_CreateGPUTexture") { device.createTexture(4, 4, TextureFormat.RGBA8, TextureUsage.SAMPLED) }
        assertFailsIn("SDL_CreateGPUSampler") { device.createSampler(SamplerFilter.LINEAR, SamplerAddress.REPEAT) }
        assertEquals(0L, platformCreateDownloadBuffer(0L, 64u))
        for (blend in BlendMode.entries) {
            assertEquals(0L, platformCreateGraphicsPipeline(0L, 0L, 0L, TextureFormat.RGBA8, blend))
        }
        val shader = platformCreateShader(
            device = 0L,
            code = byteArrayOf(1, 2, 3, 4),
            format = ShaderFormat.SPIRV,
            stage = ShaderStage.VERTEX,
            entryPoint = "main",
            samplers = 0,
            storageTextures = 0,
            storageBuffers = 0,
            uniformBuffers = 0,
        )
        assertEquals(0L, shader)
    }

    @Test
    fun aTransferBufferThatCannotBeMappedIsNotWrittenOrRead() {
        val buffer = TransferBuffer(0L)
        assertFailsIn("SDL_MapGPUTransferBuffer") { device.write(buffer, byteArrayOf(1, 2, 3)) }
        assertFailsIn("SDL_MapGPUTransferBuffer") { device.write(buffer, floatArrayOf(1f, 2f), count = 2) }
        val destination = byteArrayOf(7, 8, 9)
        assertFalse(platformReadTransferBuffer(0L, 0L, destination))
        assertEquals(listOf<Byte>(7, 8, 9), destination.toList())
    }

    @Test
    fun writesRejectACountOutsideTheArray() {
        val buffer = TransferBuffer(0L)
        assertFailsWith<IllegalArgumentException> { device.write(buffer, floatArrayOf(1f), count = 2) }
        assertFailsWith<IllegalArgumentException> { device.write(buffer, floatArrayOf(1f), count = -1) }
        assertFailsWith<IllegalArgumentException> { device.unmap(buffer, floatCount = -1) }
        assertFailsWith<IllegalArgumentException> { device.createTransferBuffer(0) }
        assertFailsWith<IllegalArgumentException> { device.createBuffer(BufferUsage.VERTEX, -1) }
    }

    @Test
    fun commandsThatCannotBeRecordedOrSentNameTheCallThatFailed() {
        assertFailsIn("SDL_AcquireGPUCommandBuffer") { device.acquireCommandBuffer() }
        assertFailsIn("SDL_SubmitGPUCommandBuffer") { commands.submit() }
        assertFailsIn("SDL_SubmitGPUCommandBufferAndAcquireFence") { commands.submitAndAcquireFence() }
        assertFailsIn("SDL_CancelGPUCommandBuffer") { commands.cancel() }
        assertFailsIn("SDL_BeginGPUCopyPass") { commands.beginCopyPass() }
        assertEquals(0L, platformBeginRenderPass(0L, 0L, Color.RED, Cycle.CYCLE))
        assertFalse(platformWaitForFence(0L, 0L))
    }

    @Test
    fun aSwapchainThatCannotBeAcquiredLeavesTheWindowsLastOne() {
        selectDummyVideoDriver()
        Sdl.init(setOf(Subsystem.VIDEO))
        try {
            Window("no swapchain", width = 320, height = 200).use { window ->
                window.swapchainAddress = 5L
                window.swapchainWidth = 6
                window.swapchainHeight = 7
                assertFailsIn("SDL_WaitAndAcquireGPUSwapchainTexture") { commands.acquireSwapchainTexture(window) }
                assertFailsIn("SDL_WaitAndAcquireGPUSwapchainTexture") {
                    commands.acquireSwapchainTextureOrElse(window) { error("A failure is not an unavailable texture.") }
                }
                assertEquals(5L, window.swapchainAddress)
                assertEquals(listOf(6, 7), listOf(window.swapchainWidth, window.swapchainHeight))
                assertFailsIn("SDL_ClaimWindowForGPUDevice") { device.claim(window) }
                assertFailsIn("SDL_SetGPUSwapchainParameters") { device.setPresentMode(window, PresentMode.VSYNC) }
                assertFalse(device.supportsPresentMode(window, PresentMode.VSYNC))
            }
        } finally {
            resetVideoDriver()
        }
    }
}
