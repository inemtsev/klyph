package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Where a build takes SDL's Android package from: an `.aar` the build was given, or the one
 * [FetchSdl3] copies out of SDL's release.
 */
internal sealed interface Sdl3Aar {
    /** The `.aar`, which holds SDL's headers, one `libSDL3.so` for each ABI and its Java classes. */
    val file: File

    class Given(override val file: File) : Sdl3Aar {
        override fun toString(): String = "Given($file)"
    }

    class Download(override val file: File, val release: Sdl3Release) : Sdl3Aar {
        /** The folder [FetchSdl3] fills, which holds [file]. */
        val prefix: File
            get() = file.parentFile

        override fun toString(): String = "Download(${release.fileName} into $prefix)"
    }
}

/**
 * Finds SDL's Android package, the `.aar` with SDL's headers and libraries, which no package
 * manager installs: the `sdl3.android` Gradle property names one, and without it the build copies
 * the one in SDL's release into the Gradle user home.
 */
internal object Sdl3Android {
    /** Entries an `.aar` must hold to build klyph's Android library: SDL's header and `libSDL3.so` for both ABIs. */
    val ENTRIES: List<String> = listOf(
        "prefab/modules/SDL3-Headers/include/SDL3/SDL.h",
        "prefab/modules/SDL3-shared/libs/android.arm64-v8a/libSDL3.so",
        "prefab/modules/SDL3-shared/libs/android.x86_64/libSDL3.so",
    )

    /** Returns whether [aar] is a zip that holds [ENTRIES], and `false` for anything that cannot be read as one. */
    fun hasEntries(aar: File): Boolean = try {
        ZipFile(aar).use { zip -> ENTRIES.all { zip.getEntry(it) != null } }
    } catch (_: IOException) {
        false
    }

    /**
     * Returns the `.aar` the Android builds use: [given], the file the `sdl3.android` property
     * names, when it is set, otherwise a copy of the one in SDL's Android package of [version] at
     * `<cacheRoot>/<version>/android/`. [givenHasEntries] is what [hasEntries] says about
     * [given].
     *
     * The `klyph.sdl3.download=false` property does not stop this download, as it does not stop
     * the one for iOS.
     *
     * @throws GradleException if [given] is set and [givenHasEntries] is false.
     */
    fun locate(given: File?, givenHasEntries: Boolean, version: String, cacheRoot: File): Sdl3Aar {
        if (given == null) {
            val file = File(cacheRoot, "$version/${Sdl3Release.ANDROID}/${Sdl3Release.aarName(version)}")
            return Sdl3Aar.Download(file, Sdl3Release.android(version))
        }
        if (!givenHasEntries) {
            throw GradleException(
                "-Psdl3.android=$given is not SDL's ${Sdl3Release.aarName(version)}: " +
                    "it must be an .aar that holds ${ENTRIES.joinToString()}. " +
                    "Pass the .aar of SDL's Android development package, or drop the property and the build fetches it.",
            )
        }
        return Sdl3Aar.Given(given)
    }
}

/**
 * Runs [Sdl3Android.hasEntries] as a configuration input, so the configuration cache is dropped
 * when the file the `sdl3.android` property names appears, disappears or stops being SDL's.
 */
internal abstract class Sdl3AarSource : ValueSource<Boolean, Sdl3AarSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val aar: Property<String>
    }

    override fun obtain(): Boolean = Sdl3Android.hasEntries(File(parameters.aar.get()))
}
