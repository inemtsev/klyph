package com.eventslooped.klyph.gradle

/**
 * One of SDL's official release assets: the macOS disk image with `SDL3.xcframework`, the MinGW
 * development package for Windows, or the Android development package with its `.aar`. Linux has
 * no official binary. The disk image serves two [target]s: `macosArm64` takes its macOS
 * framework, and [IOS] the xcframework as it is.
 */
internal class Sdl3Release(val version: String, val target: String, val fileName: String) {
    val url: String
        get() = "https://github.com/libsdl-org/SDL/releases/download/release-$version/$fileName"

    /** Returns the pinned SHA-256 of [fileName], or `null` when the plugin pins none for it. */
    val sha256: String?
        get() = PINNED_SHA256[fileName]

    override fun toString(): String = "Sdl3Release($fileName for $target)"

    companion object {
        /** The SDL3 version klyph is built and tested against, and the default download. */
        const val DEFAULT_VERSION: String = "3.4.22"

        /**
         * The [target] of the release that holds the frameworks for both iOS targets, and the
         * name of its folder in the cache. It is not a Kotlin/Native target.
         */
        const val IOS: String = "ios"

        /**
         * The [target] of the release that holds SDL's Android package, and the name of its
         * folder in the cache. It is not a Kotlin/Native target.
         */
        const val ANDROID: String = "android"

        /**
         * SHA-256 of each release asset the plugin may download, keyed by file name. A download
         * that does not match is deleted and fails the build. It also holds the hash of the
         * `.aar` inside the Android package ([aarName]), by which a copy already in the cache is
         * accepted without a download.
         */
        val PINNED_SHA256: Map<String, String> = mapOf(
            "SDL3-3.4.22.dmg" to "9f5e89a9280b25ed82fc74f647d56fc75e5aac10da3e79851db43c9725365231",
            "SDL3-devel-3.4.22-mingw.zip" to "18ae5d4d6fd5ee3d2f1b1333d317f849a3e0ac4dc1c607e2d8adc20a652ad24f",
            "SDL3-devel-3.4.22-android.zip" to "803fe14168ce74c638b16a1188d845e893cc52f934795af4cd934861907c3907",
            "SDL3-3.4.22.aar" to "92f75710f7456e87792dd74503f5d32807cfa7bde3d58af53114cd9e53c0468a",
        )

        /** Returns the name of the `.aar` inside the Android package of [version]. */
        fun aarName(version: String): String = "SDL3-$version.aar"

        /** Returns the release asset for [target], or `null` when SDL publishes none (Linux). */
        fun forTarget(target: String, version: String): Sdl3Release? = when (target) {
            KlyphTargets.MACOS_ARM64 -> Sdl3Release(version, target, "SDL3-$version.dmg")
            KlyphTargets.MINGW_X64 -> Sdl3Release(version, target, "SDL3-devel-$version-mingw.zip")
            else -> null
        }

        /** Returns the release asset that holds `SDL3.xcframework`, which both iOS targets link against. */
        fun xcframework(version: String): Sdl3Release = Sdl3Release(version, IOS, "SDL3-$version.dmg")

        /** Returns the release asset that holds SDL's Android package, the `.aar` named [aarName]. */
        fun android(version: String): Sdl3Release = Sdl3Release(version, ANDROID, "SDL3-devel-$version-android.zip")
    }
}
