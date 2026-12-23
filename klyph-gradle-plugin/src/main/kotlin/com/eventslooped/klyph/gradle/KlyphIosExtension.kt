package com.eventslooped.klyph.gradle

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property

/**
 * Configures the iOS app of a klyph game, as `klyph { ios { } }` or `klyph.ios`.
 *
 * Only [bundleId] is required. Setting it on a Mac with Xcode adds the `iosArm64` and
 * `iosSimulatorArm64` targets to the build and enables the iOS tasks: `generateIosProject`,
 * `assembleIosSimulator`, `assembleIosDevice`, `runIosDevice` and `openIosProject`, each with a debug form where
 * it has one, and `checkIosSetup`, which says what the Mac and the phone still lack. The plugin reads
 * every property after the build script has run.
 */
public abstract class KlyphIosExtension {
    /**
     * Bundle identifier of the app, such as `"com.example.mygame"`: letters, digits, hyphens and
     * periods, in at least two parts. Apple ties it to the first team that signs it.
     *
     * The Gradle property `klyph.ios.bundleId` replaces it for one run. The iOS tasks stop with
     * a sentence naming the property when it is missing or malformed.
     */
    public abstract val bundleId: Property<String>

    /** Name shown under the app's icon on the home screen. Defaults to the project's name. */
    public abstract val displayName: Property<String>

    /**
     * App icon: a PNG of 1024 by 1024 pixels, which Xcode scales to every size the system
     * needs. Optional; without it the app shows the system's blank icon. A file of any other
     * size stops `generateIosProject` with a sentence naming its size.
     */
    public abstract val icon: RegularFileProperty

    /**
     * Ten-character id of the Apple team that signs the phone build, such as `"ABCDE12345"`.
     * The Gradle property `klyph.ios.teamId`, best kept in `~/.gradle/gradle.properties` so it
     * stays out of the repository, wins over this, as `-P` properties win over the build file
     * elsewhere, so a contributor can sign a project whose build file names its owner's team. A
     * blank value counts as not set. It is never guessed. A phone build prints which team signs
     * it and where the id came from.
     *
     * Only the phone tasks, `assembleIosDevice[Debug]` and `runIosDevice[Debug]`, need it, and
     * they stop before linking anything when it is missing, with the `klyph.ios.teamId=<id>` line
     * for the team of each Apple Development certificate in the keychain; `checkIosSetup` prints
     * the same lines. When it is set, the generated Xcode project carries it too, so Xcode can
     * sign after `openIosProject`.
     */
    public abstract val teamId: Property<String>

    /**
     * Which way the player holds the phone or iPad: [landscape], the default, [portrait] or
     * [any], given by name inside the block, as in `orientation = portrait`. The plugin writes
     * it into the app's `Info.plist`, so the launch screen comes up the right way; the engine
     * reads nothing about it while the game runs. Landscape and portrait each allow both ways
     * round, except that an iPhone is never upside down in portrait, and [any] allows all of
     * them. A turn publishes `WindowResized` and `WindowSafeAreaChanged` when the size or the
     * area changes, as between portrait and landscape, and may publish nothing between the two
     * landscapes. A game locked to [landscape] or [portrait] runs full screen on an iPad, with no
     * Split View.
     */
    public abstract val orientation: Property<IosOrientation>

    /** [IosOrientation.LANDSCAPE], for `orientation = landscape`. */
    public val landscape: IosOrientation
        get() = IosOrientation.LANDSCAPE

    /** [IosOrientation.PORTRAIT], for `orientation = portrait`. */
    public val portrait: IosOrientation
        get() = IosOrientation.PORTRAIT

    /** [IosOrientation.ANY], for `orientation = any`. */
    public val any: IosOrientation
        get() = IosOrientation.ANY
}

/** The ways an iOS app may be held, set with `klyph { ios { orientation } }`. */
public enum class IosOrientation {
    /** Wider than tall, with the home indicator to the left or to the right. */
    LANDSCAPE,

    /** Taller than wide, the right way up; an iPad also upside down. */
    PORTRAIT,

    /** Every orientation of [LANDSCAPE] and [PORTRAIT]. */
    ANY,
}
