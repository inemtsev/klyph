package com.eventslooped.klyph.gradle

import org.gradle.api.Action
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import org.gradle.api.file.ProjectLayout
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import java.io.File
import javax.inject.Inject

/**
 * Configures a klyph game build, registered as `klyph { }` by [KlyphPlugin] and by
 * [KlyphLibraryPlugin].
 *
 * Only [entryPoint] is required, and only for a game; [ios] configures the game's iOS app. The
 * plugin reads every property after the build script has run, so assignments may appear
 * anywhere in the script. [hostTarget], [supportedTargets], [allTargets], [configuredTargets],
 * [sdl3IncludeDir] and [sdl3FrameworkDirOf] are read-only results for build logic of your own.
 */
public abstract class KlyphExtension @Inject constructor(
    private val providers: ProviderFactory,
    private val layout: ProjectLayout,
    objects: ObjectFactory,
) {
    /**
     * Fully qualified name of the game's `main` function, such as `"my.game.main"`.
     *
     * The build fails at configuration time when it is not set.
     */
    public abstract val entryPoint: Property<String>

    /**
     * The game's iOS app: its bundle id, name, icon, orientation and signing team. Setting
     * [KlyphIosExtension.bundleId] on a Mac with Xcode adds the iOS targets and tasks; see
     * [KlyphIosExtension]. A library ignores it.
     */
    public val ios: KlyphIosExtension = objects.newInstance(KlyphIosExtension::class.java)

    /**
     * Configures [ios], as in `klyph { ios { bundleId = "com.example.mygame" } }`. Using the
     * block registers the iOS tasks even before a bundle id is set, so they can say it is
     * missing.
     */
    public fun ios(action: Action<in KlyphIosExtension>) {
        iosBlockUsed = true
        action.execute(ios)
    }

    /** Whether the build script used the [ios] block. */
    internal var iosBlockUsed: Boolean = false

    /**
     * Returns whether [configuredTargets] adds the iOS targets when no targets property is
     * given. The plugin sets it once it is applied: a game with a bundle id on a Mac with the
     * iPhone SDK.
     */
    internal var addsIosTargets: () -> Boolean = { false }

    /**
     * Returns whether this machine builds the iOS targets, which is what the target name `ios`
     * selects. The plugin sets it once it is applied: a Mac with the iPhone SDK.
     */
    internal var buildsIos: () -> Boolean = { false }

    /**
     * Folder copied to `assets/` next to every executable after each link and into every
     * distribution. Defaults to `assets` in the project directory; a missing folder copies nothing.
     */
    public abstract val assetsDir: DirectoryProperty

    /**
     * Ant-style patterns, relative to [assetsDir], of files left out of every copy of the assets
     * folder, such as `"*.psd"`. Defaults to `listOf("README.md")`, so a note about the art
     * stays out of the game folder; set it to an empty list to copy everything.
     */
    public abstract val assetExcludes: ListProperty<String>

    /**
     * Folder that contains `include/SDL3/SDL.h` and the SDL3 library in `lib/` (on Linux also
     * `lib64/` or `lib/<architecture>-linux-gnu/`), plus `bin/SDL3.dll` on Windows.
     *
     * The Gradle property `sdl3.prefix` overrides it. When neither is set, or neither folder holds
     * the header, the plugin looks in the usual system locations and then downloads SDL's own
     * release on macOS and Windows.
     *
     * The iOS targets do not use it: they link the frameworks of `SDL3.xcframework`, which the
     * Gradle property `sdl3.xcframework` names and the plugin otherwise takes from SDL's release.
     */
    public abstract val sdl3Prefix: Property<String>

    /**
     * SDL3 release downloaded when no installation is found. Defaults to the version the plugin
     * pins a SHA-256 for; other versions need the Gradle property `klyph.sdl3.sha256`.
     */
    public abstract val sdl3Version: Property<String>

    /**
     * Kotlin/Native targets to configure: `"host"` (the default), `"all"`, or names among
     * `host`, `ios`, `macosArm64`, `linuxX64`, `linuxArm64`, `mingwX64`, `iosArm64` and
     * `iosSimulatorArm64`. `"all"` is [allTargets]. `"ios"` is `iosArm64` and
     * `iosSimulatorArm64` on a Mac with Xcode's iPhone SDK and nothing anywhere else, so
     * `listOf("host", "ios")` builds a library for a game's iOS app on a Mac and for the desktop
     * alone on Linux and Windows. An iOS target named by its own name on Linux or Windows fails
     * the build.
     *
     * The Gradle property `klyph.targets` (a comma-separated list) or `klyph.target` (one name)
     * overrides it.
     */
    public abstract val targets: ListProperty<String>

    /**
     * Target of the machine running the build: `macosArm64`, `linuxX64`, `linuxArm64` or
     * `mingwX64`. Only its binaries run here, so it is the target for tasks of your own that run
     * an executable. Reading it on any other machine fails the build.
     */
    public val hostTarget: Provider<String> = providers.systemProperty("os.name")
        .zip(providers.systemProperty("os.arch")) { name, arch -> KlyphTargets.host(name, arch) }

    /** Every target klyph builds for, in the order a build configures them. */
    public val supportedTargets: List<String> = KlyphTargets.all

    /**
     * Targets `"all"` selects on this machine: [supportedTargets] on macOS, and the same without
     * `iosArm64` and `iosSimulatorArm64` on Linux and Windows, where Kotlin/Native cannot build
     * them.
     */
    public val allTargets: Provider<List<String>> = hostTarget.map { KlyphTargets.allOn(it) }

    /**
     * Targets this project configures: [targets], or the Gradle property `klyph.targets` or
     * `klyph.target` that overrides it, in the order of [supportedTargets]. Without either
     * property, on a Mac with the iPhone SDK, it also holds `iosArm64` and `iosSimulatorArm64`
     * for a game with an [ios] bundle id.
     *
     * It follows [targets], so read it after the build script has run, such as in a task action.
     * Reading it fails the build when both properties are set, a name is unknown, nothing is
     * selected (`ios` alone off a Mac selects nothing) or an iOS target is named on a host that
     * is not macOS.
     */
    public val configuredTargets: Provider<List<String>> = providers.provider {
        KlyphTargets.resolve(
            targetsProperty = providers.gradleProperty("klyph.targets").orNull,
            targetProperty = providers.gradleProperty("klyph.target").orNull,
            extension = targets.get(),
            host = hostTarget.get(),
            addIos = addsIosTargets(),
            iosBuildable = { buildsIos() },
        )
    }

    /** Returns whether [targets] or a targets property names `iosSimulatorArm64` itself or is `all`. */
    internal fun namesSimulator(): Boolean = KlyphTargets.namesSimulator(
        targetsProperty = providers.gradleProperty("klyph.targets").orNull,
        targetProperty = providers.gradleProperty("klyph.target").orNull,
        extension = targets.get(),
    )

    /**
     * The `include` folder of the SDL3 this project's desktop targets compile and link against,
     * for a cinterop of your own: `includeDirs(klyph.sdl3IncludeDir)`. An iOS target takes its
     * headers from [sdl3FrameworkDirOf] instead.
     *
     * It has no value until the plugin has located SDL3, right after the build script has run,
     * and none at all in a build that configures only iOS targets. When SDL3 is downloaded, the
     * folder fills when `fetchSdl3` runs, which every desktop cinterop task of the project runs
     * after.
     */
    public val sdl3IncludeDir: Provider<Directory> = layout.dir(providers.provider { locatedSdl3?.resolve("include") })

    /**
     * Returns the folder that holds `SDL3.framework` for the iOS target [target], for a cinterop
     * of your own: `compilerOpts("-F" + klyph.sdl3FrameworkDirOf(target.name).get().asFile)`.
     * SDL3's headers are inside the framework there, which is why an iOS target has no include
     * folder. Any other [target], a desktop one or a name klyph does not know, fails at the call:
     * only `iosArm64` and `iosSimulatorArm64` link SDL3 as a framework.
     *
     * The result has no value until the plugin has located SDL3, right after the build script
     * has run, and none in a build that configures no iOS target. When SDL3 is downloaded, the
     * folder fills when `fetchSdl3Xcframework` runs, which every iOS cinterop task of the
     * project runs after.
     *
     * @throws IllegalArgumentException if [target] is not `iosArm64` or `iosSimulatorArm64`.
     */
    public fun sdl3FrameworkDirOf(target: String): Provider<Directory> {
        require(target in KlyphTargets.all && KlyphTargets.isIos(target)) {
            "Target $target has no SDL3 framework folder: only iosArm64 and iosSimulatorArm64 link SDL3 as a framework."
        }
        val slice = Sdl3Locator.xcframeworkSlice(target)
        return layout.dir(providers.provider { locatedSdl3Xcframework?.resolve(slice) })
    }

    /**
     * The folder of the same SDL3 that holds its library for the host, for native code of your
     * own that links against it: `lib/`, or on Linux also `lib64/` or `lib/<architecture>-linux-gnu/`.
     * It has a value when [sdl3IncludeDir] has one and the folder belongs to the host's SDL3,
     * which in a cross build (the host is not among [configuredTargets]) it may not.
     */
    public val sdl3LibraryDir: Provider<Directory> = layout.dir(
        providers.provider { locatedSdl3?.let { Sdl3Locator.libraryDir(it, hostTarget.get()) } },
    )

    /**
     * Returns the `.aar` of SDL's Android package, which holds SDL's headers and `libSDL3.so` for
     * each ABI, for native code of your own built for Android. The Gradle property `sdl3.android`
     * names one; without it the root project's task `fetchSdl3Android`, registered by the first
     * call, copies the one in SDL's release of [sdl3Version] into the Gradle user home, and the
     * returned provider carries that task, so whatever reads it runs after the download.
     *
     * The version is read at the call, so call this after setting [sdl3Version]. Call it while the
     * build script runs and hand the provider to the task: Gradle lets no task be registered inside
     * `tasks.register { }`, so a first call there fails.
     *
     * @throws org.gradle.api.GradleException if `sdl3.android` names a file that is not SDL's `.aar`.
     */
    public fun sdl3AndroidAar(): Provider<RegularFile> = locateSdl3Android()

    /** Does the work of [sdl3AndroidAar]; the plugin sets it once it is applied. */
    internal var locateSdl3Android: () -> Provider<RegularFile> = { error("The klyph plugin is not applied.") }

    /** The SDL3 prefix the plugin settled on for the desktop targets, set once it has located SDL3. */
    internal var locatedSdl3: File? = null

    /** The `SDL3.xcframework` the plugin settled on for the iOS targets, set once it has located SDL3. */
    internal var locatedSdl3Xcframework: File? = null

    /**
     * Returns the `KLYPH_*` environment for a run task: each variable comes from the Gradle
     * property `klyph.<name>`, the name in lower camel case such as `klyph.frameDelta`, or, failing
     * that, from the shell, on top of [defaults].
     *
     * `KLYPH_MUSIC` is a path and resolves against the root project directory. The `run` and
     * `runRelease` tasks already use this; call it for extra `Exec` tasks of your own.
     */
    public fun runEnvironment(defaults: Map<String, String> = emptyMap()): Map<String, String> =
        RunEnvironment.of(
            property = { providers.gradleProperty(it).orNull },
            environment = { providers.environmentVariable(it).orNull },
            rootDirectory = layout.settingsDirectory.asFile,
            defaults = defaults,
        )
}
