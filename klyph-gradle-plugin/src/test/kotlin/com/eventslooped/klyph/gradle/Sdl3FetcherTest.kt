package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Sdl3FetcherTest {
    private val cache: File = createTempDirectory("klyph-sdl3-cache").toFile()

    @AfterTest
    fun cleanUp() {
        deleteTree(cache.toPath())
    }

    @Test
    fun sha256OfKnownBytes() {
        val file = File(cache, "abc.txt").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sdl3Fetcher.sha256Of(file))
    }

    @Test
    fun cachedMingwPackageUnpacksIntoPrefix() {
        val versionDirectory = File(cache, "3.4.22").apply { mkdirs() }
        val archive = File(versionDirectory, "SDL3-devel-3.4.22-mingw.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            for (name in listOf(
                "SDL3-3.4.22/i686-w64-mingw32/bin/SDL3.dll",
                "SDL3-3.4.22/x86_64-w64-mingw32/bin/SDL3.dll",
                "SDL3-3.4.22/x86_64-w64-mingw32/include/SDL3/SDL.h",
                "SDL3-3.4.22/x86_64-w64-mingw32/lib/libSDL3.dll.a",
            )) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(name.toByteArray())
                zip.closeEntry()
            }
        }
        val prefix = File(versionDirectory, "mingwX64")
        val commands = mutableListOf<List<String>>()
        // The archive is already in the cache with the expected hash, so nothing is downloaded.
        repeat(2) {
            Sdl3Fetcher.fetch(
                url = "https://invalid.example/never-used",
                fileName = archive.name,
                target = KlyphTargets.MINGW_X64,
                version = "3.4.22",
                sha256 = Sdl3Fetcher.sha256Of(archive),
                downloadDirectory = versionDirectory,
                prefix = prefix,
                run = { commands += it; "" },
                log = {},
            )
        }
        assertTrue(File(prefix, "include/SDL3/SDL.h").isFile)
        assertTrue(File(prefix, "lib/libSDL3.dll.a").isFile)
        assertEquals("SDL3-3.4.22/x86_64-w64-mingw32/bin/SDL3.dll", File(prefix, "bin/SDL3.dll").readText())
        assertFalse(File(prefix, "i686-w64-mingw32").exists())
        assertEquals(emptyList(), commands)
        assertEquals(setOf(archive.name, "mingwX64", ".lock"), versionDirectory.list()!!.toSet())
    }

    @Test
    fun cachedDiskImageUnpacksTheXcframeworkWhole() {
        val versionDirectory = File(cache, "3.4.22").apply { mkdirs() }
        val archive = File(versionDirectory, "SDL3-3.4.22.dmg").apply { writeText("a disk image") }
        val prefix = File(versionDirectory, "ios")
        val inImage = listOf(
            "SDL3.xcframework/Info.plist",
            "SDL3.xcframework/ios-arm64/SDL3.framework/SDL3",
            "SDL3.xcframework/ios-arm64/SDL3.framework/Headers/SDL.h",
            "SDL3.xcframework/ios-arm64_x86_64-simulator/SDL3.framework/Headers/SDL.h",
            "SDL3.xcframework/macos-arm64_x86_64/SDL3.framework/Versions/A/Headers/SDL.h",
            "README.md",
        )
        val commands = mutableListOf<String>()
        // Stands in for hdiutil and ditto: mounting fills the mount point, ditto copies a folder.
        val run = { command: List<String> ->
            commands += if (command[0] == "hdiutil") command.take(2).joinToString(" ") else command[0]
            when (command.take(2)) {
                listOf("hdiutil", "attach") -> {
                    val mount = File(command[command.indexOf("-mountpoint") + 1])
                    for (name in inImage) File(mount, name).apply { parentFile.mkdirs() }.writeText(name)
                }
                listOf("hdiutil", "detach") -> File(command[2]).listFiles()!!.forEach { it.deleteRecursively() }
                else -> File(command[1]).copyRecursively(File(command[2]))
            }
            ""
        }
        repeat(2) {
            Sdl3Fetcher.fetch(
                url = "https://invalid.example/never-used",
                fileName = archive.name,
                target = Sdl3Release.IOS,
                version = "3.4.22",
                sha256 = Sdl3Fetcher.sha256Of(archive),
                downloadDirectory = versionDirectory,
                prefix = prefix,
                run = run,
                log = {},
            )
        }
        val xcframework = File(prefix, "SDL3.xcframework")
        assertTrue(Sdl3Locator.hasIosSlices(xcframework))
        assertEquals("SDL3.xcframework/ios-arm64/SDL3.framework/SDL3", File(xcframework, "ios-arm64/SDL3.framework/SDL3").readText())
        assertTrue(File(xcframework, "Info.plist").isFile)
        assertTrue(File(xcframework, "macos-arm64_x86_64").isDirectory)
        assertFalse(File(prefix, "README.md").exists())
        // The second fetch finds the finished prefix and runs nothing.
        assertEquals(listOf("hdiutil attach", "ditto", "hdiutil detach"), commands)
        assertEquals(setOf(archive.name, "ios", ".lock"), versionDirectory.list()!!.toSet())
    }

    @Test
    fun diskImageWithoutTheIosFrameworksFails() {
        val versionDirectory = File(cache, "3.4.22").apply { mkdirs() }
        val archive = File(versionDirectory, "SDL3-3.4.22.dmg").apply { writeText("an old disk image") }
        val run = { command: List<String> ->
            when (command.take(2)) {
                listOf("hdiutil", "attach") -> {
                    val mount = File(command[command.indexOf("-mountpoint") + 1])
                    File(mount, "SDL3.xcframework/macos-arm64_x86_64").mkdirs()
                }
                listOf("hdiutil", "detach") -> File(command[2]).listFiles()!!.forEach { it.deleteRecursively() }
                else -> File(command[1]).copyRecursively(File(command[2]))
            }
            ""
        }
        val failure = assertFailsWith<GradleException> {
            Sdl3Fetcher.fetch(
                url = "https://invalid.example/never-used",
                fileName = archive.name,
                target = Sdl3Release.IOS,
                version = "3.4.22",
                sha256 = Sdl3Fetcher.sha256Of(archive),
                downloadDirectory = versionDirectory,
                prefix = File(versionDirectory, "ios"),
                run = run,
                log = {},
            )
        }
        assertEquals("SDL3-3.4.22.dmg unpacked without the iOS folders of SDL3.xcframework.", failure.message)
        assertFalse(File(versionDirectory, "ios").exists())
    }

    @Test
    fun cachedAndroidPackageGivesItsAar() {
        val versionDirectory = File(cache, "3.4.22").apply { mkdirs() }
        val archive = File(versionDirectory, "SDL3-devel-3.4.22-android.zip")
        val aar = aarBytes(Sdl3Android.ENTRIES)
        ZipOutputStream(archive.outputStream()).use { zip ->
            // The .aar comes first and the loop ends at it, so nothing after it is read.
            for ((name, bytes) in listOf("SDL3-3.4.22.aar" to aar, "INSTALL.md" to "text".toByteArray())) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val prefix = File(versionDirectory, "android")
        repeat(2) { fetchAndroid(archive, prefix, Sdl3Fetcher.sha256Of(archive)) }
        assertContentEquals(aar, File(prefix, "SDL3-3.4.22.aar").readBytes())
        assertEquals(setOf("SDL3-3.4.22.aar", ".klyph-sdl3"), prefix.list()!!.toSet())
        // A marker left behind without the file it stands for does not count.
        File(prefix, "SDL3-3.4.22.aar").delete()
        fetchAndroid(archive, prefix, Sdl3Fetcher.sha256Of(archive))
        assertTrue(File(prefix, "SDL3-3.4.22.aar").isFile)
    }

    @Test
    fun anAarThatDoesNotMatchThePinIsReplaced() {
        val versionDirectory = File(cache, "3.4.22").apply { mkdirs() }
        val archive = File(versionDirectory, "SDL3-devel-3.4.22-android.zip")
        val fromThePackage = aarBytes(Sdl3Android.ENTRIES)
        androidPackage(archive, fromThePackage)
        val prefix = File(versionDirectory, "android")
        val aar = File(prefix.apply { mkdirs() }, "SDL3-3.4.22.aar").apply { writeText("put here by hand") }
        fetchAndroid(archive, prefix, Sdl3Fetcher.sha256Of(archive))
        assertContentEquals(fromThePackage, aar.readBytes())
    }

    @Test
    fun anAndroidPackageWhoseAarIsLaidOutAnotherWayStops() {
        val versionDirectory = File(cache, "3.4.22").apply { mkdirs() }
        val archive = File(versionDirectory, "SDL3-devel-3.4.22-android.zip")
        val prefix = File(versionDirectory, "android")
        for (aar in listOf(aarBytes(Sdl3Android.ENTRIES.drop(1)), "not a zip".toByteArray())) {
            androidPackage(archive, aar)
            val e = assertFailsWith<GradleException> { fetchAndroid(archive, prefix, Sdl3Fetcher.sha256Of(archive)) }
            assertEquals(
                "SDL3-devel-3.4.22-android.zip unpacked without SDL3-3.4.22.aar holding ${Sdl3Android.ENTRIES.joinToString()}.",
                e.message,
            )
            assertFalse(prefix.exists(), "A prefix was left behind: ${prefix.list()?.toList()}")
        }
    }

    /** Returns the bytes of a zip that holds [entries], as an `.aar` is one. */
    private fun aarBytes(entries: List<String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for (name in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    /** Writes [archive] as SDL's Android package holding [aar]. */
    private fun androidPackage(archive: File, aar: ByteArray) {
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("SDL3-3.4.22.aar"))
            zip.write(aar)
            zip.closeEntry()
        }
    }

    private fun fetchAndroid(archive: File, prefix: File, sha256: String) {
        Sdl3Fetcher.fetch(
            url = "https://invalid.example/never-used",
            fileName = archive.name,
            target = Sdl3Release.ANDROID,
            version = "3.4.22",
            sha256 = sha256,
            downloadDirectory = archive.parentFile,
            prefix = prefix,
            run = { error("No tool runs for Android: $it") },
            log = {},
        )
    }

    @Test
    fun mismatchedDownloadIsDeleted() {
        val directory = File(cache, "3.4.22").apply { mkdirs() }
        val archive = File(directory, "SDL3-3.4.22.dmg")
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/asset") { exchange ->
            val body = "not the release".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val failure = assertFailsWith<GradleException> {
                Sdl3Fetcher.download("http://127.0.0.1:${server.address.port}/asset", archive, "0".repeat(64))
            }
            assertTrue(failure.message.orEmpty().contains("was deleted"))
        } finally {
            server.stop(0)
        }
        assertFalse(archive.exists())
        assertFalse(File(archive.path + ".part").exists())
    }
}
