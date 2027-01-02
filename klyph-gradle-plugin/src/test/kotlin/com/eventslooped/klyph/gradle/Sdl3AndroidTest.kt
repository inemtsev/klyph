package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Sdl3AndroidTest {
    private val cache: File = createTempDirectory("klyph-sdl3-cache").toFile()

    @AfterTest
    fun cleanUp() {
        deleteTree(cache.toPath())
    }

    @Test
    fun aarPropertyIsTrimmedAndResolvedAgainstTheRoot() {
        val root = File("/work/game")
        assertEquals(File(root, "libs/SDL3.aar"), Sdl3Locator.givenPath(" libs/SDL3.aar ", root))
        assertNull(Sdl3Locator.givenPath("  ", root))
    }

    @Test
    fun anAarNeedsTheHeadersAndBothAbis() {
        fun aar(name: String, entries: List<String>): File {
            val file = File(cache, name)
            ZipOutputStream(file.outputStream()).use { zip ->
                for (entry in entries) {
                    zip.putNextEntry(ZipEntry(entry))
                    zip.closeEntry()
                }
            }
            return file
        }
        assertTrue(Sdl3Android.hasEntries(aar("whole.aar", Sdl3Android.ENTRIES)))
        for ((index, missing) in Sdl3Android.ENTRIES.withIndex()) {
            assertFalse(Sdl3Android.hasEntries(aar("$index.aar", Sdl3Android.ENTRIES - missing)), missing)
        }
        assertFalse(Sdl3Android.hasEntries(File(cache, "text.aar").apply { writeText("not a zip") }))
        assertFalse(Sdl3Android.hasEntries(File(cache, "absent.aar")))
    }

    @Test
    fun givenAarIsUsedAsItIs() {
        val given = File("/sdl/SDL3.aar")
        val location = Sdl3Android.locate(given, givenHasEntries = true, version = "3.4.22", cacheRoot = cache)
        assertIs<Sdl3Aar.Given>(location)
        assertEquals(given, location.file)
    }

    @Test
    fun givenFileThatIsNotSdlsAarFails() {
        val failure = assertFailsWith<GradleException> {
            Sdl3Android.locate(File("/sdl/other.aar"), givenHasEntries = false, version = "3.4.22", cacheRoot = cache)
        }
        val message = failure.message.orEmpty()
        assertContains(message, "-Psdl3.android=${File("/sdl/other.aar")} is not SDL's SDL3-3.4.22.aar")
        assertContains(message, "prefab/modules/SDL3-shared/libs/android.arm64-v8a/libSDL3.so")
    }

    @Test
    fun withoutAGivenAarTheAndroidPackageIsFetchedIntoTheCache() {
        val location = Sdl3Android.locate(null, givenHasEntries = false, version = "3.4.22", cacheRoot = cache)
        assertIs<Sdl3Aar.Download>(location)
        assertEquals(File(cache, "3.4.22/android/SDL3-3.4.22.aar"), location.file)
        assertEquals(File(cache, "3.4.22/android"), location.prefix)
        assertEquals("android", location.release.target)
        assertEquals(
            "https://github.com/libsdl-org/SDL/releases/download/release-3.4.22/SDL3-devel-3.4.22-android.zip",
            location.release.url,
        )
        assertNotNull(location.release.sha256)
    }
}
