package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.RegularFile
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.Sync
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Zip
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.mpp.Executable
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable
import org.jetbrains.kotlin.gradle.tasks.CInteropProcess
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.KonanTarget
import java.io.File

/**
 * Turns a project into a klyph game: applies Kotlin Multiplatform, configures the klyph targets
 * with one executable each, finds or downloads SDL3, and registers `run`, `runRelease`,
 * `copyAssets`, `distribute` and, when SDL3 has to be downloaded, one `fetchSdl3` on the root
 * project for the whole build (`fetchSdl3Xcframework` for the iOS targets).
 *
 * With a bundle id in `klyph { ios { } }`, on a Mac with Xcode, the build also configures
 * `iosArm64` and `iosSimulatorArm64` and makes the iOS app from their executables: it writes an
 * Xcode project under `build/klyph/ios/` and builds the app with `xcodebuild`, unsigned for the
 * simulator (`assembleIosSimulator`) or signed for the phone on the cable (`assembleIosDevice`).
 * `runIosDevice` installs that app with `devicectl`, runs it with the `-Pklyph.<name>` run
 * properties, streams its output and fails unless it exits with code 0, and copies a relative
 * `klyph.screenshot` back from the phone. `checkIosSetup` prints what a first run on a phone
 * needs, one line per requirement with the fix, and the phone tasks make the same checks first.
 *
 * Configure it through [KlyphExtension] (`klyph { entryPoint = "my.game.main" }`).
 */
public class KlyphPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        KlyphBuild.apply(project, game = true)
    }
}

/**
 * Turns a project into a klyph library, such as the shared code of a game split into modules:
 * the same targets, SDL3 lookup and link settings for its test binaries as [KlyphPlugin], but no
 * executable, no `entryPoint` and none of the run, asset, distribution or iOS app tasks. It
 * builds for the host alone unless its targets say otherwise; `listOf("host", "ios")` adds
 * `iosArm64` and `iosSimulatorArm64` on a Mac with the iPhone SDK, for a game of the same build
 * that makes an iOS app. Its `iosSimulatorArm64` tests link and run in the iOS Simulator when a
 * targets setting names that target or is `all`.
 *
 * Its id is `com.eventslooped.klyph.library`; configure it through [KlyphExtension].
 */
public class KlyphLibraryPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        KlyphBuild.apply(project, game = false)
    }
}

private const val FETCH_TASK = "fetchSdl3"
private const val FETCH_XCFRAMEWORK_TASK = "fetchSdl3Xcframework"
private const val FETCH_ANDROID_TASK = "fetchSdl3Android"
private const val FETCH_PREFIX = "com.eventslooped.klyph.sdl3.fetchPrefix"

/**
 * Where a project's targets take SDL3 from: [prefix] for the desktop targets and [xcframework]
 * for the iOS ones, each `null` when no such target is configured, with the task that downloads
 * it when it is not on the machine yet.
 */
private class LocatedSdl3(
    val prefix: File?,
    val fetch: TaskProvider<Task>?,
    val xcframework: File?,
    val fetchXcframework: TaskProvider<Task>?,
)

/**
 * Which binaries of a build link. Desktop binaries link against the one SDL3 prefix found for the
 * [host], which holds the host's library only. So a build that configures the host links only the
 * host's executables and test binaries; the other targets still compile. A build without the host
 * target is a cross build (-Pklyph.target=mingwX64 -Psdl3.prefix=<MinGW folder>, or
 * -Pklyph.target=iosArm64) and links them all. A library's iosSimulatorArm64 test binary, which
 * runs on the Mac that built it, follows its own rule: it links when the targets setting names
 * that target or is `all` ([runsSimulatorTests]), and not for `ios` alone, which only compiles.
 * The iOS executables of a game with a bundle id ([isIosApp]) link too, since its iOS app is made
 * of them.
 */
private class LinkRules(
    val host: String,
    targetNames: List<String>,
    private val isLibrary: Boolean,
    private val isIosApp: Boolean,
    private val runsSimulatorTests: Boolean,
) {
    private val crossBuild = host !in targetNames

    fun linksTests(name: String): Boolean = when {
        name == host -> true
        isLibrary && name == KlyphTargets.IOS_SIMULATOR_ARM64 -> runsSimulatorTests
        else -> crossBuild
    }

    fun linksExecutables(name: String): Boolean = linksTests(name) || (isIosApp && KlyphTargets.isIos(name))

    override fun toString(): String = "LinkRules($host, crossBuild=$crossBuild, isLibrary=$isLibrary, isIosApp=$isIosApp)"
}

private fun KotlinMultiplatformExtension.createKlyphTarget(name: String): KotlinNativeTarget = when (name) {
    KlyphTargets.MACOS_ARM64 -> macosArm64()
    KlyphTargets.LINUX_X64 -> linuxX64()
    KlyphTargets.LINUX_ARM64 -> linuxArm64()
    KlyphTargets.MINGW_X64 -> mingwX64()
    KlyphTargets.IOS_ARM64 -> iosArm64()
    KlyphTargets.IOS_SIMULATOR_ARM64 -> iosSimulatorArm64()
    else -> throw GradleException("Unknown klyph target '$name'.")
}

/**
 * Returns the build's one task named [taskName] (`fetchSdl3`, `fetchSdl3Xcframework` for the
 * iOS targets or `fetchSdl3Android`), on the root project, registering it for the first project
 * that needs it. Every project of a build downloads into the same [prefix], so a later project
 * that wants another one stops the build. The prefix is recorded as a string in the root's extra
 * properties because projects may load this plugin in different class loaders.
 */
private fun registerFetch(project: Project, taskName: String, prefix: File, release: Sdl3Release): TaskProvider<Task> {
    val root = project.rootProject
    val extra = root.extensions.extraProperties
    val key = "$FETCH_PREFIX.$taskName"
    val registered = if (extra.has(key)) extra.get(key) as String else null
    if (registered != null) {
        if (registered != prefix.path) {
            throw GradleException(
                "${project.path} downloads SDL3 into $prefix, but another project of this build downloads it into $registered. " +
                    "Set the same klyph { sdl3Version } in every project.",
            )
        }
        return root.tasks.named(taskName)
    }
    extra.set(key, prefix.path)
    val service = project.gradle.sharedServices.registerIfAbsent(Sdl3FetchService.NAME, Sdl3FetchService::class.java) {}
    val rootProviders = root.providers
    root.tasks.register(taskName, FetchSdl3::class.java) {
        group = "build setup"
        description = "Downloads SDL ${release.version} for ${release.target} into $prefix, once for every project of the build."
        fetcher.set(service)
        usesService(service)
        url.set(release.url)
        fileName.set(release.fileName)
        target.set(release.target)
        version.set(release.version)
        sha256.set(rootProviders.provider { release.sha256 }.orElse(rootProviders.gradleProperty("klyph.sdl3.sha256")))
        downloadDirectory.set(prefix.parentFile)
        prefixDirectory.set(prefix)
    }
    return root.tasks.named(taskName)
}

/** Does the work of [KlyphExtension.sdl3AndroidAar]. */
private fun sdl3AndroidAarOf(project: Project, extension: KlyphExtension): Provider<RegularFile> {
    val providers = project.providers
    val given = Sdl3Locator.givenPath(
        property = providers.gradleProperty("sdl3.android").orNull,
        rootDirectory = project.layout.settingsDirectory.asFile,
    )
    val givenHasEntries = given != null && providers.of(Sdl3AarSource::class.java) { parameters.aar.set(given.path) }.get()
    val location = Sdl3Android.locate(
        given = given,
        givenHasEntries = givenHasEntries,
        version = extension.sdl3Version.get(),
        cacheRoot = File(project.gradle.gradleUserHomeDir, "caches/klyph/sdl3"),
    )
    project.logger.info("klyph: SDL3 for Android in ${project.path} is $location")
    val file = location.file
    val path = if (location is Sdl3Aar.Download) {
        // Mapped from the task, so that whatever reads the file runs after the download.
        registerFetch(project, FETCH_ANDROID_TASK, location.prefix, location.release).map { file }
    } else {
        providers.provider { file }
    }
    return project.layout.file(path)
}

private class KlyphBuild(
    private val project: Project,
    private val extension: KlyphExtension,
    private val copyAssets: TaskProvider<Task>?,
) {
    private val providers = project.providers

    fun configure() {
        val entryPoint = if (copyAssets == null) {
            null
        } else {
            extension.entryPoint.orNull?.takeIf { it.isNotBlank() }
                ?: throw GradleException("Set klyph { entryPoint = \"my.game.main\" }.")
        }
        val host = extension.hostTarget.get()
        val targetNames = extension.configuredTargets.get()
        val sdl3 = locateSdl3For(targetNames, host)
        runCinteropsAfterFetch(sdl3)
        val isLibrary = copyAssets == null
        val bundleId = if (isLibrary) null else iosBundleIdOf(project, extension)
        val iosSupport = if (targetNames.any { KlyphTargets.isIos(it) }) iosSupportOf(project, host) else null
        val isIosApp = !isLibrary && (extension.iosBlockUsed || extension.ios.bundleId.isPresent)
        val stop = if (isIosApp) {
            val targetsProperty = listOf("klyph.targets", "klyph.target").firstOrNull { providers.gradleProperty(it).isPresent }
            IosStops.stop(iosSupport ?: iosSupportOf(project, host), bundleId, targetNames, targetsProperty)
        } else {
            null
        }
        // A stop replaces every iOS app task, so no task would use the iOS executables.
        val links = LinkRules(host, targetNames, isLibrary, isIosApp && stop == null, runsSimulatorTests = extension.namesSimulator())
        val iosExecutables = mutableMapOf<Pair<String, NativeBuildType>, Executable>()
        for (name in targetNames) {
            configureTarget(name, entryPoint, sdl3, links, (iosSupport as? IosSupport.Available)?.sdkVersion, iosExecutables)
        }
        if (isIosApp) IosAppTasks(project, extension).register(stop, bundleId?.value, iosExecutables, sdl3.xcframework)
    }

    /**
     * Creates the target [name] with an executable for a game, points its binaries at SDL3 and
     * gives its executables their tasks. The executables of an iOS target are recorded in
     * [iosExecutables] for the iOS app tasks.
     */
    private fun configureTarget(
        name: String,
        entryPoint: String?,
        sdl3: LocatedSdl3,
        links: LinkRules,
        sdkVersion: String?,
        iosExecutables: MutableMap<Pair<String, NativeBuildType>, Executable>,
    ) {
        val target = project.extensions.getByType(KotlinMultiplatformExtension::class.java).createKlyphTarget(name)
        val linksTests = links.linksTests(name)
        val linksBinaries = links.linksExecutables(name)
        if (entryPoint != null) target.binaries.executable { this.entryPoint = entryPoint }
        if (KlyphTargets.isIos(name)) {
            val slice = File(checkNotNull(sdl3.xcframework), Sdl3Locator.xcframeworkSlice(name))
            linkIosBinaries(target, slice, sdl3.fetchXcframework, linksBinaries, linksTests, sdkVersion)
            // An iOS game ships as an app bundle, which the iOS app tasks make, not as a zip.
            configureExecutables(target, distributionPrefix = null, fetch = null, isHost = false, linksBinaries)
            target.binaries.withType(Executable::class.java).forEach { iosExecutables[name to it.buildType] = it }
        } else {
            val prefix = checkNotNull(sdl3.prefix)
            linkDesktopBinaries(target, prefix, sdl3.fetch, linksBinaries)
            configureExecutables(target, distributionPrefix = prefix, fetch = sdl3.fetch, isHost = name == links.host, linksBinaries)
        }
        if (!linksTests) {
            // Kotlin leaves iosSimulatorArm64Test on for a Mac; without its binary it has nothing to run.
            project.tasks.matching { it.name == name + "Test" }.configureEach { enabled = false }
        }
    }

    /**
     * Returns where the targets named [targetNames] take SDL3 from, registering the tasks that
     * download it where it has to be downloaded, and records both places in the extension.
     * The desktop targets share one prefix, found for [host]; a build of iOS targets alone looks
     * for none. The iOS targets link the frameworks of `SDL3.xcframework`, one folder of it each.
     */
    private fun locateSdl3For(targetNames: List<String>, host: String): LocatedSdl3 {
        val iosNames = targetNames.filter { KlyphTargets.isIos(it) }
        val desktop = if (iosNames.size == targetNames.size) null else locateSdl3(host)
        val xcframework = if (iosNames.isEmpty()) null else locateXcframework()
        extension.locatedSdl3 = desktop?.prefix
        extension.locatedSdl3Xcframework = xcframework?.directory
        return LocatedSdl3(
            prefix = desktop?.prefix,
            fetch = (desktop as? Sdl3Location.Download)?.let { registerFetch(project, FETCH_TASK, it.prefix, it.release) },
            xcframework = xcframework?.directory,
            fetchXcframework = (xcframework as? Sdl3Xcframework.Download)?.let {
                registerFetch(project, FETCH_XCFRAMEWORK_TASK, it.prefix, it.release)
            },
        )
    }

    /**
     * Makes every cinterop task of the project run after the download of the SDL3 it may read
     * the headers of: `KlyphExtension.sdl3IncludeDir` for a desktop target, and for an iOS
     * target `sdl3FrameworkDirOf`, whose headers also become an input of the task. The plugin
     * cannot tell which cinterop reads SDL3, so every cinterop of an iOS target gets that input.
     * An iOS target the build script added by itself, such as `iosX64`, is left alone.
     */
    private fun runCinteropsAfterFetch(sdl3: LocatedSdl3) {
        project.tasks.withType(CInteropProcess::class.java).configureEach {
            val xcframework = sdl3.xcframework
            val iosName = when (konanTarget) {
                KonanTarget.IOS_ARM64 -> KlyphTargets.IOS_ARM64
                KonanTarget.IOS_SIMULATOR_ARM64 -> KlyphTargets.IOS_SIMULATOR_ARM64
                else -> null
            }
            if (konanTarget.family != Family.IOS) {
                sdl3.fetch?.let { dependsOn(it) }
            } else if (xcframework != null && iosName != null) {
                sdl3.fetchXcframework?.let { dependsOn(it) }
                val header = File(xcframework, "${Sdl3Locator.xcframeworkSlice(iosName)}/${Sdl3Locator.FRAMEWORK_HEADER}")
                inputs.dir(header.parentFile).withPropertyName("sdl3FrameworkHeaders").withPathSensitivity(PathSensitivity.RELATIVE)
            }
        }
    }

    private fun locateXcframework(): Sdl3Xcframework {
        val given = Sdl3Locator.givenPath(
            property = providers.gradleProperty("sdl3.xcframework").orNull,
            rootDirectory = project.layout.settingsDirectory.asFile,
        )
        val givenHasSlices = given != null &&
            providers.of(Sdl3XcframeworkSource::class.java) { parameters.xcframework.set(given.path) }.get()
        val location = Sdl3Locator.locateXcframework(
            given = given,
            givenHasSlices = givenHasSlices,
            version = extension.sdl3Version.get(),
            cacheRoot = File(project.gradle.gradleUserHomeDir, "caches/klyph/sdl3"),
        )
        project.logger.info("klyph: SDL3 for the iOS targets of ${project.path} is $location")
        return location
    }

    private fun locateSdl3(host: String): Sdl3Location {
        val propertyPrefix = providers.gradleProperty("sdl3.prefix").orNull
        val extensionPrefix = extension.sdl3Prefix.orNull
        val candidates = Sdl3Locator.candidates(
            propertyPrefix = propertyPrefix,
            extensionPrefix = extensionPrefix,
            ignoreSystem = providers.gradleProperty("klyph.sdl3.ignoreSystem").map { it.toBoolean() }.getOrElse(false),
            home = providers.systemProperty("user.home").get(),
        )
        val found = providers.of(Sdl3PrefixSource::class.java) { parameters.candidates.set(candidates) }.orNull
        val explicit = listOf("-Psdl3.prefix" to propertyPrefix, "klyph { sdl3Prefix }" to extensionPrefix)
            .filter { !it.second.isNullOrBlank() }
        for ((source, path) in explicit) {
            if (found != path) project.logger.warn("klyph: SDL3 prefix $path from $source has no ${Sdl3Locator.HEADER}; looking further.")
            else break
        }
        val location = Sdl3Locator.locate(
            found = found,
            looked = candidates,
            host = host,
            version = extension.sdl3Version.get(),
            cacheRoot = File(project.gradle.gradleUserHomeDir, "caches/klyph/sdl3"),
            download = providers.gradleProperty("klyph.sdl3.download").map { it.toBoolean() }.getOrElse(true),
        )
        project.logger.info("klyph: SDL3 for ${project.path} is $location")
        return location
    }

    /**
     * Points every binary of an iOS [target] (executables and test runners) at the framework in
     * [slice], its folder of `SDL3.xcframework`. The engine's cinterop klib carries
     * `-framework SDL3`, so only the search path and the runtime paths are added. Executables
     * also get the installed iPhone SDK's [sdkVersion] when it is known. [linksExecutables] and
     * [linksTests] say which of the binaries link; the others are skipped.
     */
    private fun linkIosBinaries(
        target: KotlinNativeTarget,
        slice: File,
        fetch: TaskProvider<Task>?,
        linksExecutables: Boolean,
        linksTests: Boolean,
        sdkVersion: String?,
    ) {
        val runsFromTheBuildFolder = target.name == KlyphTargets.IOS_SIMULATOR_ARM64
        target.binaries.configureEach {
            // Kotlin/Native writes the SDK it was built with into the binary, and iOS runs an app
            // that names an older SDK than the phone's in a letterboxed compatibility mode. The
            // installed SDK's version replaces it; the key covers the phone and the simulator.
            if (this is Executable && sdkVersion != null) freeCompilerArgs += "-Xoverride-konan-properties=sdkVersion.ios=$sdkVersion"
            // An app keeps its frameworks in <name>.app/Frameworks, next to the executable.
            linkerOpts("-F$slice", "-Wl,-rpath,@executable_path/Frameworks")
            // A simulator test binary is no app: it runs where the link left it, on this Mac's
            // own files, so it loads the framework from the xcframework itself.
            if (this is TestExecutable && runsFromTheBuildFolder) linkerOpts("-Wl,-rpath,$slice")
            val links = if (this is TestExecutable) linksTests else linksExecutables
            linkTaskProvider.configure {
                // Skipped, not removed, so `assemble`, `build` and `check` still succeed.
                enabled = links
                if (fetch != null) dependsOn(fetch)
            }
        }
    }

    /**
     * Points every binary of a desktop [target] (executables and test runners) at the SDL3
     * library of [prefix]. The engine's cinterop klib carries the library's name, so only the
     * search path and the runtime path are added.
     */
    private fun linkDesktopBinaries(target: KotlinNativeTarget, prefix: File, fetch: TaskProvider<Task>?, linksBinaries: Boolean) {
        val family = target.konanTarget.family
        val sdl3Lib = providers.of(Sdl3LibraryDirSource::class.java) {
            parameters.prefix.set(prefix.path)
            parameters.target.set(target.name)
        }.get()
        val sdl3Dll = File(prefix, "bin/SDL3.dll")

        target.binaries.configureEach {
            // Release executables look next to themselves first, where `distribute` puts SDL3.
            if (this is Executable && buildType == NativeBuildType.RELEASE) {
                when (family) {
                    Family.OSX -> linkerOpts("-Wl,-rpath,@executable_path")
                    Family.LINUX -> linkerOpts("-Wl,-rpath,\$ORIGIN")
                    else -> {}
                }
            }
            linkerOpts("-L$sdl3Lib")
            if (family != Family.MINGW) linkerOpts("-Wl,-rpath,$sdl3Lib")
            // Kotlin/Native links Linux binaries against its own sysroot with an old glibc, while
            // libSDL3.so from a current distro references newer glibc symbol versions. Skip the
            // link-time check; the loader resolves them against the host glibc at run time.
            if (family == Family.LINUX) linkerOpts("--allow-shlib-undefined")
            linkTaskProvider.configure {
                // Skipped, not removed, so `assemble`, `build` and `check` still succeed.
                enabled = linksBinaries
                if (fetch != null) dependsOn(fetch)
                // Windows has no rpath; it loads DLLs from the executable's own folder, so every
                // link copies SDL3.dll next to its output, as part of the link's outputs.
                if (family == Family.MINGW) {
                    inputs.files(sdl3Dll).withPropertyName("sdl3Dll").withPathSensitivity(PathSensitivity.NONE)
                    val destination = destinationDirectory
                    doLast {
                        if (!sdl3Dll.isFile) {
                            throw GradleException("Cannot find $sdl3Dll to copy next to the binary. Check the SDL3 prefix.")
                        }
                        sdl3Dll.copyTo(destination.get().asFile.resolve(sdl3Dll.name), overwrite = true)
                    }
                }
            }
        }
    }

    /**
     * Gives every executable of [target] its asset sync and, where they apply, its run and
     * distribution tasks. A library has no executable, so this does nothing for one.
     * [distributionPrefix] is the SDL3 a distribution ships and [fetch] the task that downloads
     * it, if any; both are `null` for a target that has no distribution.
     */
    private fun configureExecutables(
        target: KotlinNativeTarget,
        distributionPrefix: File?,
        fetch: TaskProvider<Task>?,
        isHost: Boolean,
        linksBinaries: Boolean,
    ) {
        val allAssets = copyAssets ?: return
        // A malformed KLYPH_SCREENSHOT stops the run tasks here, before the link, rather than
        // being ignored by the game. Only a task that runs the game depends on it.
        val checkRun = if (isHost) {
            project.tasks.register(CheckRun.NAME, CheckRun::class.java) {
                description = "Checks the KLYPH_SCREENSHOT value of the run tasks before anything links."
                properties.set(project.providers.gradlePropertiesPrefixedBy("klyph."))
                environment.set(project.providers.environmentVariablesPrefixedBy("KLYPH_"))
            }
        } else {
            null
        }
        target.binaries.withType(Executable::class.java).configureEach {
            val binary = this
            val link = binary.linkTaskProvider
            val suffix = binary.linkTaskName.removePrefix("link")

            // The game loads its files from the assets/ folder next to the executable, so every
            // link is followed by a sync into <output folder>/assets/. The sync runs after the
            // link, not before, so a link restored from the build cache cannot wipe it.
            val assets = project.tasks.register("copyAssets$suffix", Sync::class.java) {
                description = "Copies the assets folder next to the ${binary.name} binary for ${target.name}."
                from(extension.assetsDir) { exclude(extension.assetExcludes.get()) }
                into(binary.outputDirectoryProperty.dir("assets"))
                mustRunAfter(link)
                enabled = linksBinaries
            }
            link.configure { finalizedBy(assets) }
            allAssets.configure { dependsOn(assets) }

            if (checkRun != null) {
                link.configure { mustRunAfter(checkRun) }
                val debug = binary.buildType == NativeBuildType.DEBUG
                project.tasks.register(if (debug) "run" else "runRelease", Exec::class.java) {
                    group = "application"
                    description = "Runs the game (${binary.buildType.name.lowercase()} build). KLYPH_* variables come from the shell or -Pklyph.<name>."
                    dependsOn(checkRun, link, assets)
                    executable(binary.outputFile)
                    environment(extension.runEnvironment())
                }
            }

            if (linksBinaries && distributionPrefix != null && binary.buildType == NativeBuildType.RELEASE) {
                registerDistribution(binary, target, distributionPrefix, fetch, isHost)
            }
        }
    }

    private fun registerDistribution(
        binary: Executable,
        target: KotlinNativeTarget,
        prefix: File,
        fetch: TaskProvider<Task>?,
        isHost: Boolean,
    ) {
        val targetSuffix = target.name.replaceFirstChar { it.uppercase() }
        val folder = DistributionLayout.folderName(project.name, project.version.toString(), target.name)
        val prepare = project.tasks.register("prepareDistribution$targetSuffix", PrepareDistribution::class.java) {
            description = "Lays out the $folder distribution folder."
            dependsOn(binary.linkTaskProvider)
            if (fetch != null) dependsOn(fetch)
            executable.fileProvider(binary.linkTaskProvider.flatMap { it.outputFile })
            assetsDirectory.set(extension.assetsDir)
            assetExcludes.set(extension.assetExcludes)
            this.target.set(target.name)
            sdl3Prefix.set(prefix)
            destination.set(project.layout.buildDirectory.dir("klyph/distribution/${target.name}"))
        }
        val zip = project.tasks.register("distribute$targetSuffix", Zip::class.java) {
            group = "distribution"
            description = "Zips the release executable, its assets and SDL3 for ${target.name} into build/distributions/$folder.zip."
            from(prepare.flatMap { it.destination }) { into(folder) }
            // Gradle 9 archives use fixed permissions by default, which drops the executable bit.
            useFileSystemPermissions()
            archiveFileName.set("$folder.zip")
            destinationDirectory.set(project.layout.buildDirectory.dir("distributions"))
        }
        if (isHost) {
            project.tasks.register("distribute") {
                group = "distribution"
                description = "Zips the release executable, its assets and SDL3 for the host (${target.name})."
                dependsOn(zip)
            }
        }
    }

    companion object {
        private const val IOS_SDK_KEY = "com.eventslooped.klyph.iosSdkVersion"
        private const val BUNDLE_ID_PROPERTY = "klyph.ios.bundleId"

        /**
         * Returns the app's bundle id and where it came from, or `null` when the `ios { }` block
         * sets none. When it sets one, the Gradle property `klyph.ios.bundleId` replaces it unless
         * blank, so the property changes the id of every game of the build that has one and
         * switches iOS on for no other.
         */
        fun iosBundleIdOf(project: Project, extension: KlyphExtension): IosSetting? {
            val own = nonBlank(extension.ios.bundleId.orNull) ?: return null
            val property = nonBlank(project.providers.gradleProperty(BUNDLE_ID_PROPERTY).orNull)
            return if (property != null) IosSetting(property, "-P$BUNDLE_ID_PROPERTY") else IosSetting(own, "klyph { ios { bundleId } }")
        }

        private fun nonBlank(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() }

        /**
         * Returns whether this machine builds iOS apps. Off a Mac it asks no tool. On a Mac it
         * runs `xcrun --sdk iphoneos --show-sdk-version` once per build, the first project to ask
         * recording the answer as a string in the root project's extra properties, since
         * projects may load this plugin in different class loaders.
         */
        fun iosSupportOf(project: Project, host: String): IosSupport {
            if (host != KlyphTargets.MACOS_ARM64) return IosSupport.of(host, null)
            val extra = project.rootProject.extensions.extraProperties
            val recorded = if (extra.has(IOS_SDK_KEY)) extra.get(IOS_SDK_KEY) as String else null
            val version = recorded
                ?: (project.providers.of(IosSdkVersionSource::class.java) {}.orNull ?: "").also { extra.set(IOS_SDK_KEY, it) }
            return IosSupport.of(host, version.ifEmpty { null })
        }

        /** Applies klyph to [project]: a [game] gets executables and their tasks, a library does not. */
        fun apply(project: Project, game: Boolean) {
            if (project.pluginManager.hasPlugin("org.jetbrains.kotlin.multiplatform")) {
                val id = if (game) "com.eventslooped.klyph" else "com.eventslooped.klyph.library"
                throw GradleException(
                    "Apply $id before org.jetbrains.kotlin.multiplatform, or drop the Kotlin plugin: klyph applies it.",
                )
            }
            val extension = project.extensions.create("klyph", KlyphExtension::class.java)
            extension.assetsDir.convention(project.layout.projectDirectory.dir("assets"))
            extension.assetExcludes.convention(listOf("README.md"))
            extension.sdl3Version.convention(Sdl3Release.DEFAULT_VERSION)
            extension.targets.convention(listOf("host"))
            extension.ios.displayName.convention(project.name)
            extension.ios.orientation.convention(IosOrientation.LANDSCAPE)
            extension.buildsIos = { iosSupportOf(project, extension.hostTarget.get()) is IosSupport.Available }
            // A game adds the iOS targets for its app. A library adds them only when its
            // targets name them, as with listOf("host", "ios").
            extension.addsIosTargets = { game && iosBundleIdOf(project, extension) != null && extension.buildsIos() }
            // Registers nothing until a build script asks for SDL's Android package.
            extension.locateSdl3Android = { sdl3AndroidAarOf(project, extension) }

            val copyAssets = if (!game) {
                null
            } else {
                project.tasks.register("copyAssets") {
                    group = "application"
                    description = "Copies the assets folder next to every executable of this project."
                }
            }

            // Targets and binaries depend on the klyph { } block, which the build script sets after
            // this plugin is applied, so they are created once the script has run. The callback is
            // registered before Kotlin is applied so it runs ahead of Kotlin's own afterEvaluate
            // work, while Kotlin still treats new targets as if the build script declared them.
            project.afterEvaluate {
                if (project.state.failure == null) KlyphBuild(project, extension, copyAssets).configure()
            }
            project.pluginManager.apply("org.jetbrains.kotlin.multiplatform")
        }
    }
}
