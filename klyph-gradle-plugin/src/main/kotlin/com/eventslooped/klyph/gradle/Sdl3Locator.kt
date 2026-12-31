package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.io.File

/** Where a build takes SDL3 from: an installed prefix, or a prefix [FetchSdl3] fills. */
internal sealed interface Sdl3Location {
    /** Folder with `include/SDL3/SDL.h`, the library folder [Sdl3Locator.libraryDir] finds and, on Windows, `bin/SDL3.dll`. */
    val prefix: File

    class Installed(override val prefix: File) : Sdl3Location {
        override fun toString(): String = "Installed($prefix)"
    }

    class Download(override val prefix: File, val release: Sdl3Release) : Sdl3Location {
        override fun toString(): String = "Download(${release.fileName} into $prefix)"
    }
}

/**
 * Where a build takes SDL3 for the iOS targets from: an `SDL3.xcframework` the build was given,
 * or the one [FetchSdl3] copies out of SDL's release.
 */
internal sealed interface Sdl3Xcframework {
    /** The `SDL3.xcframework` folder, which holds one folder for each platform with an `SDL3.framework` inside. */
    val directory: File

    class Given(override val directory: File) : Sdl3Xcframework {
        override fun toString(): String = "Given($directory)"
    }

    class Download(override val directory: File, val release: Sdl3Release) : Sdl3Xcframework {
        /** The folder [FetchSdl3] fills, which holds [directory]. */
        val prefix: File
            get() = directory.parentFile

        override fun toString(): String = "Download(${release.fileName} into $prefix)"
    }
}

/**
 * Finds SDL3 for the host. Order: the `sdl3.prefix` Gradle property, the `klyph { sdl3Prefix }`
 * setting, then the usual Homebrew, source-build and Linux package locations. The first folder
 * that contains `include/SDL3/SDL.h` wins. With none, macOS and Windows download SDL's release
 * into the Gradle user home; Linux stops with the package names.
 *
 * The iOS targets take SDL3 from `SDL3.xcframework`, which no package manager installs: the
 * `sdl3.xcframework` Gradle property names one, and without it the build copies the one in SDL's
 * release disk image into the Gradle user home ([locateXcframework]).
 *
 * Android takes SDL3 from the `.aar` of SDL's Android package in the same way: the
 * `sdl3.android` Gradle property names one, and without it the build copies the one in SDL's
 * release into the Gradle user home ([Sdl3Android.locate]).
 */
internal object Sdl3Locator {
    const val HEADER: String = "include/SDL3/SDL.h"

    /** Returns the system locations in the order they are tried, for a user home of [home]. */
    fun systemCandidates(home: String): List<String> = listOf(
        "/opt/homebrew/opt/sdl3", // Homebrew on Apple Silicon, the formula's own folder
        "/opt/homebrew",
        "$home/.homebrew/opt/sdl3", // Homebrew installed in the home folder
        "$home/.homebrew",
        "/usr/local/opt/sdl3", // Homebrew on Intel Macs
        "/usr/local", // SDL built from source
        "/usr", // Linux packages
    )

    /**
     * Returns every folder to try, in order. [ignoreSystem] (the `klyph.sdl3.ignoreSystem`
     * property, meant for testing the download) leaves out the system locations.
     */
    fun candidates(propertyPrefix: String?, extensionPrefix: String?, ignoreSystem: Boolean, home: String): List<String> =
        listOfNotNull(propertyPrefix, extensionPrefix).filter { it.isNotBlank() } +
            if (ignoreSystem) emptyList() else systemCandidates(home)

    /**
     * Returns the folder of [prefix] that holds the SDL3 library for [target], which is what the
     * link's `-L` and rpath point at and where a distribution takes the library from.
     *
     * Linux tries `lib`, `lib64` (Fedora), `lib/x86_64-linux-gnu` and `lib/aarch64-linux-gnu`
     * (Debian and Ubuntu), in that order, for `libSDL3.so.0` or `libSDL3.so`. macOS tries `lib`
     * for `libSDL3.0.dylib`, `libSDL3.dylib` or `SDL3.framework`, and Windows tries `lib` for
     * `libSDL3.dll.a`. Returns `<prefix>/lib` when no folder has the library, such as a prefix
     * [FetchSdl3] has not filled yet, and leaves the error to the linker.
     */
    fun libraryDir(prefix: File, target: String, exists: (File) -> Boolean = File::exists): File {
        val (folders, names) = when (KlyphTargets.family(target)) {
            "LINUX" -> LINUX_LIBRARY_FOLDERS to listOf("libSDL3.so.0", "libSDL3.so")
            "OSX" -> listOf("lib") to listOf("libSDL3.0.dylib", "libSDL3.dylib", "SDL3.framework")
            else -> listOf("lib") to listOf("libSDL3.dll.a")
        }
        return folders.map { File(prefix, it) }.firstOrNull { folder -> names.any { exists(File(folder, it)) } }
            ?: File(prefix, "lib")
    }

    /** Folders [libraryDir] tries on Linux, relative to the prefix, in order. */
    val LINUX_LIBRARY_FOLDERS: List<String> = listOf("lib", "lib64", "lib/x86_64-linux-gnu", "lib/aarch64-linux-gnu")

    /** Name of the folder SDL ships its Apple frameworks in. */
    const val XCFRAMEWORK: String = "SDL3.xcframework"

    /** A framework's umbrella header, relative to the folder of its slice in the xcframework. */
    const val FRAMEWORK_HEADER: String = "SDL3.framework/Headers/SDL.h"

    /**
     * Returns the name of the folder in `SDL3.xcframework` that holds the framework [target]
     * links against: `ios-arm64` for a phone, `ios-arm64_x86_64-simulator` for the simulator.
     *
     * @throws GradleException if [target] is not an iOS target.
     */
    fun xcframeworkSlice(target: String): String = when (target) {
        KlyphTargets.IOS_ARM64 -> "ios-arm64"
        KlyphTargets.IOS_SIMULATOR_ARM64 -> "ios-arm64_x86_64-simulator"
        else -> throw GradleException(
            "Target $target has no folder in $XCFRAMEWORK: " +
                "only ${KlyphTargets.IOS_ARM64} and ${KlyphTargets.IOS_SIMULATOR_ARM64} link SDL3 as a framework.",
        )
    }

    /** Returns whether [xcframework] holds the framework headers of both iOS targets. */
    fun hasIosSlices(xcframework: File, exists: (File) -> Boolean = File::isFile): Boolean =
        listOf(KlyphTargets.IOS_ARM64, KlyphTargets.IOS_SIMULATOR_ARM64)
            .all { exists(File(xcframework, "${xcframeworkSlice(it)}/$FRAMEWORK_HEADER")) }

    /**
     * Returns the file or folder the `sdl3.xcframework` or `sdl3.android` property names, or
     * `null` when [property] is not set or blank. Spaces around the path are dropped, since a line of `gradle.properties`
     * keeps the ones at its end, and a relative path resolves against [rootDirectory].
     */
    fun givenPath(property: String?, rootDirectory: File): File? {
        val path = property?.trim().orEmpty()
        if (path.isEmpty()) return null
        return File(path).takeIf { it.isAbsolute } ?: File(rootDirectory, path)
    }

    /**
     * Returns the xcframework the iOS targets build against: [given], the folder the
     * `sdl3.xcframework` property names, when it is set, otherwise a copy of the one in the
     * release disk image of [version] at `<cacheRoot>/<version>/ios/SDL3.xcframework`.
     * [givenHasSlices] is what [hasIosSlices] says about [given].
     *
     * The `klyph.sdl3.download=false` property does not stop this download: it keeps a build on
     * the system's SDL3, and no system has one for iOS.
     *
     * @throws GradleException if [given] is set and [givenHasSlices] is false.
     */
    fun locateXcframework(given: File?, givenHasSlices: Boolean, version: String, cacheRoot: File): Sdl3Xcframework {
        if (given == null) {
            val directory = File(cacheRoot, "$version/${Sdl3Release.IOS}/$XCFRAMEWORK")
            return Sdl3Xcframework.Download(directory, Sdl3Release.xcframework(version))
        }
        if (!givenHasSlices) {
            throw GradleException(
                "-Psdl3.xcframework=$given is not SDL's $XCFRAMEWORK: " +
                    "it has no ${xcframeworkSlice(KlyphTargets.IOS_ARM64)}/$FRAMEWORK_HEADER " +
                    "or no ${xcframeworkSlice(KlyphTargets.IOS_SIMULATOR_ARM64)}/$FRAMEWORK_HEADER. " +
                    "Pass the $XCFRAMEWORK folder of SDL's release disk image, or drop the property and the build fetches it.",
            )
        }
        return Sdl3Xcframework.Given(given)
    }

    /** Returns the first of [candidates] whose `include/SDL3/SDL.h` exists, or `null`. */
    fun find(candidates: List<String>, exists: (File) -> Boolean = File::isFile): String? =
        candidates.firstOrNull { exists(File(it, HEADER)) }

    /**
     * Returns the location to build against: [found] if a candidate had the header, otherwise a
     * download of [version] for [host] into `<cacheRoot>/<version>/<host>`. With [download] off
     * (the `klyph.sdl3.download=false` property) nothing is downloaded.
     *
     * @throws GradleException if nothing was found and SDL publishes no release for [host], or
     * [download] is off.
     */
    fun locate(found: String?, looked: List<String>, host: String, version: String, cacheRoot: File, download: Boolean = true): Sdl3Location {
        if (found != null) return Sdl3Location.Installed(File(found))
        val release = (if (download) Sdl3Release.forTarget(host, version) else null)
            ?: throw GradleException(missingMessage(host, looked))
        return Sdl3Location.Download(File(cacheRoot, "$version/$host"), release)
    }

    /** Returns the message for a host with no SDL3 install and no release to download. */
    fun missingMessage(host: String, looked: List<String>): String {
        val searched = "Cannot find SDL3: no $HEADER under ${looked.joinToString()}."
        val override = "Pass another install folder with -Psdl3.prefix=<path> or klyph { sdl3Prefix = \"<path>\" }."
        return if (host == KlyphTargets.LINUX_X64 || host == KlyphTargets.LINUX_ARM64) {
            "$searched\n" +
                "Install the SDL3 development package: libsdl3-dev on Debian 13 and Ubuntu 25.04 or newer, " +
                "sdl3 on Arch, SDL3-devel on Fedora.\n" +
                "Older distributions have no package: build SDL from source as described in " +
                "https://github.com/libsdl-org/SDL/blob/main/docs/README-linux.md and install it, " +
                "for example into /usr/local.\n" +
                override
        } else if (host == KlyphTargets.MACOS_ARM64) {
            "$searched\nInstall SDL3 with brew install sdl3.\n$override"
        } else {
            "$searched\n$override"
        }
    }
}

/**
 * Runs the lookup in [Sdl3Locator.find] as a configuration input, so the configuration cache is
 * dropped when an install appears or disappears.
 */
internal abstract class Sdl3PrefixSource : ValueSource<String, Sdl3PrefixSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val candidates: ListProperty<String>
    }

    override fun obtain(): String? = Sdl3Locator.find(parameters.candidates.get())
}

/**
 * Runs [Sdl3Locator.hasIosSlices] as a configuration input, so the configuration cache is dropped
 * when the folder the `sdl3.xcframework` property names appears or disappears.
 */
internal abstract class Sdl3XcframeworkSource : ValueSource<Boolean, Sdl3XcframeworkSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val xcframework: Property<String>
    }

    override fun obtain(): Boolean = Sdl3Locator.hasIosSlices(File(parameters.xcframework.get()))
}

/**
 * Runs [Sdl3Locator.libraryDir] as a configuration input, so the configuration cache is dropped
 * when the library moves between the folders it tries.
 */
internal abstract class Sdl3LibraryDirSource : ValueSource<String, Sdl3LibraryDirSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val prefix: Property<String>
        val target: Property<String>
    }

    override fun obtain(): String = Sdl3Locator.libraryDir(File(parameters.prefix.get()), parameters.target.get()).path
}
