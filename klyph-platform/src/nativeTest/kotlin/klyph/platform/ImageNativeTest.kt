package klyph.platform

import sdl3.SDL_RemovePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The tests of [Image] that decode, encode or write files; the painters' tests are in `commonTest`. */
class ImageNativeTest {
    @Test
    fun decodesPng() {
        val image = Image.decode(TWO_BY_TWO_PNG)
        assertEquals(2, image.width)
        assertEquals(2, image.height)
        assertEquals(Color(0xFF0000FFu), image[0, 0])
        assertEquals(Color(0x00FF00FFu), image[1, 0])
        assertEquals(Color(0x0000FFFFu), image[0, 1])
        assertEquals(Color(0xFFFFFF80u), image[1, 1])
    }

    @Test
    fun decodeOrNullReturnsNullOnGarbage() {
        assertNull(Image.decodeOrNull(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)))
        assertNull(Image.decodeOrNull(byteArrayOf()))
        // A valid signature with the rest cut off.
        assertNull(Image.decodeOrNull(TWO_BY_TWO_PNG.copyOf(40)))
    }

    @Test
    fun decodeThrowsOnGarbage() {
        val e = assertFailsWith<ImageException> { Image.decode(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)) }
        val message = e.message.orEmpty()
        assertTrue(message.startsWith("Image data could not be decoded: "), message)
        assertTrue(message.endsWith("."), message)
        assertFailsWith<ImageException> { Image.decode(byteArrayOf()) }
    }

    @Test
    fun saveWritesPngThatDecodesToTheSameImage() {
        val image = Image(5, 3)
        image.fill(Color(0x10203040u))
        image[0, 0] = Color(0xFF0000FFu)
        image[4, 2] = Color(0x00000000u)
        image[2, 1] = Color(0x12345678u)
        val path = Files.basePath + "klyph-image-test.png"
        try {
            image.save(path)
            val decoded = Image.decode(Files.readBytes(path))
            assertEquals(image.width, decoded.width)
            assertEquals(image.height, decoded.height)
            assertEquals(image.pixels.toList(), decoded.pixels.toList())
        } finally {
            SDL_RemovePath(path)
        }
    }

    @Test
    fun encodePngStartsWithSignature() {
        val png = Image(2, 2).encodePng()
        assertEquals(listOf<Byte>(-119, 80, 78, 71, 13, 10, 26, 10), png.take(8))
    }

    @Test
    fun saveCreatesMissingDirectory() {
        val directory = Files.basePath + "klyph-image-test-dir"
        val path = "$directory/image.png"
        SDL_RemovePath(path)
        SDL_RemovePath(directory)
        try {
            Image(1, 1).save(path)
            assertEquals(1, Image.decode(Files.readBytes(path)).width)
        } finally {
            SDL_RemovePath(path)
            SDL_RemovePath(directory)
        }
    }

    @Test
    fun saveThrowsWhenParentIsAFile() {
        val file = Files.basePath + "klyph-image-test-file"
        try {
            Files.writeBytes(file, byteArrayOf(1))
            assertFailsWith<FileException> { Image(1, 1).save("$file/image.png") }
        } finally {
            SDL_RemovePath(file)
        }
    }

    private companion object {
        /** A 2x2 RGBA PNG: red, green on the top row; blue, half-transparent white below. */
        val TWO_BY_TWO_PNG = byteArrayOf(
            -119, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 2, 0, 0, 0, 2,
            8, 6, 0, 0, 0, 114, -74, 13, 36, 0, 0, 0, 19, 73, 68, 65, 84, 120, -38, 99, -8, -49,
            -64, -16, 31, 12, -127, 52, 8, 52, 0, 0, 73, 73, 9, 120, -100, 81, 23, -110, 0, 0, 0,
            0, 73, 69, 78, 68, -82, 66, 96, -126,
        )
    }
}
