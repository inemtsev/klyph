package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GpuDeviceTest {
    @Test
    fun aTextureFormatPrintsSdlsNameForIt() {
        assertEquals("TextureFormat(SDL_GPU_TEXTUREFORMAT_R8G8B8A8_UNORM)", TextureFormat.RGBA8.toString())
    }

    @Test
    fun aTextureFormatSdlHasNoNameForPrintsItsNumber() {
        assertEquals("TextureFormat(1000)", TextureFormat(1000u).toString())
        // As an index this one is -1.
        assertEquals("TextureFormat(4294967295)", TextureFormat(UInt.MAX_VALUE).toString())
    }

    @Test
    fun aDeviceNeedsAShaderFormat() {
        val message = assertFailsWith<IllegalArgumentException> { GpuDevice(emptySet()) }.message
        assertEquals("Shader format set is empty; at least one format is required.", message)
    }
}
