package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Sdl3LocatorTest {
    private val home = "/home/player"
    private val cache = File("/cache/klyph/sdl3")

    @Test
    fun gradlePropertyComesBeforeExtensionAndSystem() {
        val candidates = Sdl3Locator.candidates("/from/property", "/from/extension", ignoreSystem = false, home = home)
        assertEquals(listOf("/from/property", "/from/extension") + Sdl3Locator.systemCandidates(home), candidates)
    }

    @Test
    fun explicitPrefixWinsOverSystemInstall() {
        val candidates = Sdl3Locator.candidates(null, "/my/sdl", ignoreSystem = false, home = home)
        val withHeader = setOf("/my/sdl", "/opt/homebrew/opt/sdl3").map { File(it, Sdl3Locator.HEADER) }.toSet()
        assertEquals("/my/sdl", Sdl3Locator.find(candidates) { it in withHeader })
    }

    @Test
    fun prefixWithoutHeaderFallsThroughToSystem() {
        val candidates = Sdl3Locator.candidates("/empty", null, ignoreSystem = false, home = home)
        val withHeader = setOf(File("/usr/local", Sdl3Locator.HEADER))
        assertEquals("/usr/local", Sdl3Locator.find(candidates) { it in withHeader })
    }

    @Test
    fun systemCandidatesKeepTheEngineOrder() {
        assertEquals(
            listOf(
                "/opt/homebrew/opt/sdl3",
                "/opt/homebrew",
                "$home/.homebrew/opt/sdl3",
                "$home/.homebrew",
                "/usr/local/opt/sdl3",
                "/usr/local",
                "/usr",
            ),
            Sdl3Locator.systemCandidates(home),
        )
    }

    @Test
    fun firstSystemCandidateWithHeaderWins() {
        val candidates = Sdl3Locator.candidates(null, null, ignoreSystem = false, home = home)
        val withHeader = setOf("/usr", "/opt/homebrew").map { File(it, Sdl3Locator.HEADER) }.toSet()
        assertEquals("/opt/homebrew", Sdl3Locator.find(candidates) { it in withHeader })
    }

    @Test
    fun ignoreSystemSkipsSystemCandidates() {
        val candidates = Sdl3Locator.candidates(null, "/my/sdl", ignoreSystem = true, home = home)
        assertEquals(listOf("/my/sdl"), candidates)
        assertNull(Sdl3Locator.find(candidates) { it.path.startsWith("/usr") })
    }

    @Test
    fun linuxLibraryInLib() {
        assertEquals("lib", libraryDir(KlyphTargets.LINUX_X64, "lib/libSDL3.so.0"))
        assertEquals("lib", libraryDir(KlyphTargets.LINUX_X64, "lib/libSDL3.so"))
    }

    @Test
    fun fedoraLibraryInLib64() {
        assertEquals("lib64", libraryDir(KlyphTargets.LINUX_X64, "lib64/libSDL3.so.0"))
    }

    @Test
    fun debianLibraryInMultiarchFolders() {
        assertEquals("lib/x86_64-linux-gnu", libraryDir(KlyphTargets.LINUX_X64, "lib/x86_64-linux-gnu/libSDL3.so.0"))
        assertEquals("lib/aarch64-linux-gnu", libraryDir(KlyphTargets.LINUX_ARM64, "lib/aarch64-linux-gnu/libSDL3.so"))
    }

    @Test
    fun linuxFoldersAreTriedInOrder() {
        val everywhere = Sdl3Locator.LINUX_LIBRARY_FOLDERS.map { "$it/libSDL3.so.0" }.toTypedArray()
        assertEquals("lib", libraryDir(KlyphTargets.LINUX_X64, *everywhere))
        assertEquals("lib64", libraryDir(KlyphTargets.LINUX_X64, *everywhere.drop(1).toTypedArray()))
        assertEquals("lib/x86_64-linux-gnu", libraryDir(KlyphTargets.LINUX_ARM64, *everywhere.drop(2).toTypedArray()))
        // Other files in lib/ do not count; only the SDL3 library does.
        assertEquals("lib64", libraryDir(KlyphTargets.LINUX_X64, "lib/libc.so.6", "lib64/libSDL3.so.0"))
    }

    @Test
    fun macOsLibraryInLib() {
        assertEquals("lib", libraryDir(KlyphTargets.MACOS_ARM64, "lib/libSDL3.0.dylib"))
        assertEquals("lib", libraryDir(KlyphTargets.MACOS_ARM64, "lib/SDL3.framework"))
        // macOS and Windows look in lib/ only.
        assertEquals("lib", libraryDir(KlyphTargets.MACOS_ARM64, "lib64/libSDL3.0.dylib"))
    }

    @Test
    fun windowsLibraryInLib() {
        assertEquals("lib", libraryDir(KlyphTargets.MINGW_X64, "lib/libSDL3.dll.a"))
        assertEquals("lib", libraryDir(KlyphTargets.MINGW_X64, "lib64/libSDL3.dll.a"))
    }

    @Test
    fun missingLibraryFallsBackToLib() {
        for (target in KlyphTargets.all.filterNot { KlyphTargets.isIos(it) }) assertEquals("lib", libraryDir(target))
    }

    private fun libraryDir(target: String, vararg files: String): String {
        val prefix = File("/prefix")
        val present = files.map { File(prefix, it) }.toSet()
        return Sdl3Locator.libraryDir(prefix, target) { it in present }.relativeTo(prefix).invariantSeparatorsPath
    }

    @Test
    fun foundPrefixIsInstalled() {
        val location = Sdl3Locator.locate("/opt/homebrew/opt/sdl3", emptyList(), KlyphTargets.MACOS_ARM64, "3.4.22", cache)
        assertIs<Sdl3Location.Installed>(location)
        assertEquals(File("/opt/homebrew/opt/sdl3"), location.prefix)
    }

    @Test
    fun missingOnMacOsDownloadsIntoTheCache() {
        val location = Sdl3Locator.locate(null, emptyList(), KlyphTargets.MACOS_ARM64, "3.4.22", cache)
        assertIs<Sdl3Location.Download>(location)
        assertEquals(File(cache, "3.4.22/macosArm64"), location.prefix)
        assertEquals("SDL3-3.4.22.dmg", location.release.fileName)
        assertEquals("https://github.com/libsdl-org/SDL/releases/download/release-3.4.22/SDL3-3.4.22.dmg", location.release.url)
    }

    @Test
    fun missingOnWindowsDownloadsTheMingwPackage() {
        val location = Sdl3Locator.locate(null, emptyList(), KlyphTargets.MINGW_X64, "3.4.22", cache)
        assertIs<Sdl3Location.Download>(location)
        assertEquals(File(cache, "3.4.22/mingwX64"), location.prefix)
        assertEquals("SDL3-devel-3.4.22-mingw.zip", location.release.fileName)
    }

    @Test
    fun missingOnLinuxNamesThePackages() {
        val looked = Sdl3Locator.candidates(null, null, ignoreSystem = false, home = home)
        val failure = assertFailsWith<GradleException> {
            Sdl3Locator.locate(null, looked, KlyphTargets.LINUX_X64, "3.4.22", cache)
        }
        val message = failure.message.orEmpty()
        assertContains(message, "libsdl3-dev")
        assertContains(message, "Debian 13")
        assertContains(message, "Ubuntu 25.04")
        assertContains(message, "sdl3 on Arch")
        assertContains(message, "SDL3-devel on Fedora")
        assertContains(message, "README-linux.md")
        assertContains(message, "/usr/local")
        assertContains(message, "-Psdl3.prefix")
    }

    @Test
    fun eachIosTargetHasItsFolderOfTheXcframework() {
        assertEquals("ios-arm64", Sdl3Locator.xcframeworkSlice(KlyphTargets.IOS_ARM64))
        assertEquals("ios-arm64_x86_64-simulator", Sdl3Locator.xcframeworkSlice(KlyphTargets.IOS_SIMULATOR_ARM64))
        val failure = assertFailsWith<GradleException> { Sdl3Locator.xcframeworkSlice(KlyphTargets.MACOS_ARM64) }
        assertEquals(
            "Target macosArm64 has no folder in SDL3.xcframework: only iosArm64 and iosSimulatorArm64 link SDL3 as a framework.",
            failure.message,
        )
    }

    @Test
    fun xcframeworkNeedsTheHeadersOfBothIosTargets() {
        val xcframework = File("/sdl/SDL3.xcframework")
        val phone = File(xcframework, "ios-arm64/SDL3.framework/Headers/SDL.h")
        val simulator = File(xcframework, "ios-arm64_x86_64-simulator/SDL3.framework/Headers/SDL.h")
        assertTrue(Sdl3Locator.hasIosSlices(xcframework) { it in setOf(phone, simulator) })
        assertFalse(Sdl3Locator.hasIosSlices(xcframework) { it == phone })
        assertFalse(Sdl3Locator.hasIosSlices(xcframework) { it == simulator })
        assertFalse(Sdl3Locator.hasIosSlices(xcframework) { it == File(xcframework, "macos-arm64_x86_64/SDL3.framework/Headers/SDL.h") })
    }

    @Test
    fun xcframeworkPropertyIsTrimmedAndResolvedAgainstTheRoot() {
        val root = File("/work/game")
        val absolute = File("/sdl/SDL3.xcframework").absolutePath
        assertEquals(File(absolute), Sdl3Locator.givenPath(absolute, root))
        // A line of gradle.properties keeps the spaces at its end.
        assertEquals(File(absolute), Sdl3Locator.givenPath("  $absolute \t", root))
        assertEquals(File(root, "libs/SDL3.xcframework"), Sdl3Locator.givenPath(" libs/SDL3.xcframework ", root))
        assertNull(Sdl3Locator.givenPath(null, root))
        assertNull(Sdl3Locator.givenPath("   ", root))
    }

    @Test
    fun givenXcframeworkIsUsedAsItIs() {
        val given = File("/sdl/SDL3.xcframework")
        val location = Sdl3Locator.locateXcframework(given, givenHasSlices = true, version = "3.4.22", cacheRoot = cache)
        assertIs<Sdl3Xcframework.Given>(location)
        assertEquals(given, location.directory)
    }

    @Test
    fun givenFolderWithoutTheIosFrameworksFails() {
        val failure = assertFailsWith<GradleException> {
            Sdl3Locator.locateXcframework(File("/sdl/empty"), givenHasSlices = false, version = "3.4.22", cacheRoot = cache)
        }
        val message = failure.message.orEmpty()
        assertContains(message, "-Psdl3.xcframework=${File("/sdl/empty")} is not SDL's SDL3.xcframework")
        assertContains(message, "ios-arm64/SDL3.framework/Headers/SDL.h")
        assertContains(message, "ios-arm64_x86_64-simulator/SDL3.framework/Headers/SDL.h")
    }

    @Test
    fun withoutAGivenXcframeworkTheDiskImageIsFetchedIntoTheCache() {
        val location = Sdl3Locator.locateXcframework(null, givenHasSlices = false, version = "3.4.22", cacheRoot = cache)
        assertIs<Sdl3Xcframework.Download>(location)
        assertEquals(File(cache, "3.4.22/ios/SDL3.xcframework"), location.directory)
        assertEquals(File(cache, "3.4.22/ios"), location.prefix)
        assertEquals("SDL3-3.4.22.dmg", location.release.fileName)
        assertEquals("ios", location.release.target)
        // The same file the macOS prefix comes from, so the same pinned hash checks it.
        assertEquals(Sdl3Release.forTarget(KlyphTargets.MACOS_ARM64, "3.4.22")?.sha256, assertNotNull(location.release.sha256))
    }

    @Test
    fun hashTableHasEveryAssetOfTheDefaultVersion() {
        val version = Sdl3Release.DEFAULT_VERSION
        val releases = listOf(
            assertNotNull(Sdl3Release.forTarget(KlyphTargets.MACOS_ARM64, version)),
            assertNotNull(Sdl3Release.forTarget(KlyphTargets.MINGW_X64, version)),
            Sdl3Release.android(version),
        )
        for (release in releases) assertNotNull(release.sha256, release.fileName)
        assertEquals(
            setOf("SDL3-$version.dmg", "SDL3-devel-$version-mingw.zip", "SDL3-devel-$version-android.zip", "SDL3-$version.aar"),
            Sdl3Release.PINNED_SHA256.keys,
        )
        for ((name, hash) in Sdl3Release.PINNED_SHA256) {
            assertTrue(Regex("[0-9a-f]{64}").matches(hash), "SHA-256 of $name is not 64 hex digits: $hash")
        }
    }

    @Test
    fun otherVersionsHaveNoPinnedHash() {
        assertNull(Sdl3Release.forTarget(KlyphTargets.MACOS_ARM64, "3.2.0")?.sha256)
        assertNull(Sdl3Release.forTarget(KlyphTargets.LINUX_X64, Sdl3Release.DEFAULT_VERSION))
    }
}
