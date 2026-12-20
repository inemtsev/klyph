package com.eventslooped.klyph.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.FileTree
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.util.Properties
import javax.inject.Inject

/**
 * Lets one `xcodebuild` run at a time in the whole build. Two at once in one `derived/` folder
 * fail with Xcode's "database is locked", and two in different folders gain little, as each
 * uses every core. Registered with `maxParallelUsages = 1`; the tasks only declare it.
 */
internal abstract class XcodebuildService : BuildService<BuildServiceParameters.None> {
    companion object {
        /** The name the service is registered under. */
        const val NAME: String = "klyphXcodebuild"
    }
}

/**
 * Lets one phone run go at a time in the whole build. A second launch while one app runs sends
 * the first to the background, whose task then waits for an end that never comes, and a second
 * app of one project replaces the first. Registered with `maxParallelUsages = 1`; the tasks only
 * declare it.
 */
internal abstract class DeviceRunService : BuildService<BuildServiceParameters.None> {
    companion object {
        /** The name the service is registered under. */
        const val NAME: String = "klyphIosDeviceRun"
    }
}

/**
 * Writes the Xcode project of the iOS app into [outputDirectory] (`build/klyph/ios/`): the
 * project itself, `Info.plist`, the asset catalog with the icon when there is one, and a copy of
 * the game's assets. Xcode's own build folders, `derived/` and `logs/`, sit beside them and are
 * left alone. Only the files this task writes are its outputs, not the `.xcodeproj` folder, so
 * the `project.xcworkspace/` and `xcuserdata/` Xcode adds there keep the task up to date.
 */
@DisableCachingByDefault(because = "Writes a few small files; restoring them is no faster.")
internal abstract class GenerateIosProject @Inject constructor(private val objects: ObjectFactory) : DefaultTask() {
    @get:Input
    abstract val appName: Property<String>

    @get:Input
    abstract val bundleId: Property<String>

    @get:Input
    abstract val displayName: Property<String>

    @get:Input
    abstract val marketingVersion: Property<String>

    @get:Input
    abstract val orientation: Property<IosOrientation>

    @get:Input
    @get:Optional
    abstract val teamId: Property<String>

    /** Where [teamId] came from, as a stop names it. */
    @get:Internal
    abstract val teamIdSource: Property<String>

    @get:Internal
    abstract val icon: RegularFileProperty

    /**
     * The icon as an input that may be missing, so a wrong path gets the sentence of
     * [IosStops.missingIcon] instead of Gradle's own error about an input file.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    val iconFiles: FileCollection
        get() = objects.fileCollection().from(icon.map { listOf(it) }.orElse(emptyList()))

    /** Absolute path of `SDL3.xcframework`, which the project embeds from where it is. */
    @get:Input
    abstract val xcframework: Property<String>

    @get:Input
    abstract val debugDeviceExecutable: Property<String>

    @get:Input
    abstract val debugSimulatorExecutable: Property<String>

    @get:Input
    abstract val releaseDeviceExecutable: Property<String>

    @get:Input
    abstract val releaseSimulatorExecutable: Property<String>

    @get:Input
    abstract val debugDeviceLink: Property<String>

    @get:Input
    abstract val debugSimulatorLink: Property<String>

    @get:Input
    abstract val releaseDeviceLink: Property<String>

    @get:Input
    abstract val releaseSimulatorLink: Property<String>

    /** The folder `./gradlew` runs in, which the copy script names with the link task. */
    @get:Input
    abstract val gradleRoot: Property<String>

    @get:Internal
    abstract val assetsDirectory: DirectoryProperty

    @get:Input
    abstract val assetExcludes: ListProperty<String>

    @get:InputFiles
    @get:IgnoreEmptyDirectories
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val assetFiles: FileTree
        get() = objects.fileTree().from(assetsDirectory).apply { exclude(assetExcludes.get()) }

    @get:Internal
    abstract val outputDirectory: DirectoryProperty

    @get:Internal
    val projectDirectory: File
        get() = outputDirectory.get().asFile.resolve("${appName.get()}.xcodeproj")

    @get:OutputFile
    val pbxproj: File
        get() = projectDirectory.resolve("project.pbxproj")

    @get:OutputFile
    val infoPlist: File
        get() = outputDirectory.get().asFile.resolve("Info.plist")

    @get:OutputDirectory
    val assetsCopy: File
        get() = outputDirectory.get().asFile.resolve("assets")

    @get:OutputDirectory
    @get:Optional
    val catalogDirectory: File?
        get() = if (icon.isPresent) outputDirectory.get().asFile.resolve(XcodeProject.ASSET_CATALOG) else null

    @TaskAction
    fun generate() {
        val iconFile = icon.orNull?.asFile
        iconFile?.let { iconProblemOf(it) }?.let { throw GradleException(it) }
        val spec = XcodeProjectSpec(
            name = appName.get(),
            bundleId = bundleId.get(),
            displayName = displayName.get(),
            marketingVersion = marketingVersion.get(),
            orientation = orientation.get(),
            teamId = teamId.orNull,
            hasIcon = iconFile != null,
            xcframework = xcframework.get(),
            executables = IosExecutables(
                debugDevice = debugDeviceExecutable.get(),
                debugSimulator = debugSimulatorExecutable.get(),
                releaseDevice = releaseDeviceExecutable.get(),
                releaseSimulator = releaseSimulatorExecutable.get(),
            ),
            linkTasks = IosExecutables(
                debugDevice = debugDeviceLink.get(),
                debugSimulator = debugSimulatorLink.get(),
                releaseDevice = releaseDeviceLink.get(),
                releaseSimulator = releaseSimulatorLink.get(),
            ),
            gradleRoot = gradleRoot.get(),
        )
        IosApp.projectProblem(spec, teamIdSource.getOrElse("klyph { ios { teamId } }"))?.let { throw GradleException(it) }
        val out = outputDirectory.get().asFile
        pbxproj.parentFile.mkdirs()
        pbxproj.writeText(XcodeProject.pbxproj(spec))
        infoPlist.writeText(XcodeProject.INFO_PLIST)

        val catalog = File(out, XcodeProject.ASSET_CATALOG)
        deleteTree(catalog.toPath())
        if (iconFile != null) {
            val iconSet = File(catalog, "AppIcon.appiconset").apply { mkdirs() }
            File(catalog, "Contents.json").writeText(XcodeProject.CATALOG_CONTENTS)
            File(iconSet, "Contents.json").writeText(XcodeProject.APP_ICON_CONTENTS)
            Files.copy(iconFile.toPath(), File(iconSet, XcodeProject.ICON_FILE).toPath(), StandardCopyOption.REPLACE_EXISTING)
        }

        deleteTree(assetsCopy.toPath())
        assetsCopy.mkdirs()
        assetFiles.visit {
            val copy = File(assetsCopy, relativePath.pathString)
            if (isDirectory) {
                copy.mkdirs()
            } else {
                copy.parentFile.mkdirs()
                Files.copy(file.toPath(), copy.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
        logger.lifecycle("Xcode project: $projectDirectory")
    }

    private fun iconProblemOf(file: File): String? = if (file.isFile) {
        IosApp.iconProblem(file.path, file.inputStream().use { it.readNBytes(24) })
    } else {
        IosStops.missingIcon(file.path)
    }
}

/**
 * Makes the checks a phone build needs before anything links, then picks the iPhone or iPad it
 * is for from `devicectl`'s device list, prints it and writes its ids into [deviceFile] for the
 * tasks that build for it. An Xcode older than [IosSetup.MINIMUM_XCODE], no phone, an unpaired
 * one or one with Developer Mode off stops the build, every such sentence at once; a keychain
 * without a certificate of [teamId] is only a warning, as `xcodebuild` makes one when Xcode is
 * signed in. `-Pklyph.ios.device` picks the phone by name, UDID or identifier.
 */
@DisableCachingByDefault(because = "Asks which phones are connected now.")
internal abstract class SelectIosDevice @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Input
    @get:Optional
    abstract val wanted: Property<String>

    /** The team that signs the build, whose certificate the checks look for. */
    @get:Input
    @get:Optional
    abstract val teamId: Property<String>

    /** Where [teamId] came from, which a warning about its certificate names. */
    @get:Internal
    abstract val teamIdSource: Property<String>

    /** The shell's `DEVELOPER_DIR`, which wins over `xcode-select`. */
    @get:Input
    @get:Optional
    abstract val developerDirectory: Property<String>

    /** Where `devicectl` writes its list, kept for a look when the choice surprises. */
    @get:Internal
    abstract val listFile: RegularFileProperty

    @get:OutputFile
    abstract val deviceFile: RegularFileProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun select() {
        val started = System.nanoTime()
        val build = teamId.orNull?.let {
            val team = IosSetting(it, teamIdSource.get())
            IosSetupCheck(ProcessTools(developerDirectory.orNull), Instant.now(), ZoneId.systemDefault(), temporaryDir).phoneBuild(team)
        }
        for (warning in build?.warnings.orEmpty()) logger.warn(warning)
        val list = listFile.get().asFile
        list.parentFile.mkdirs()
        list.delete()
        CommandRunner(exec).run(listOf("xcrun", "devicectl", "list", "devices", "--json-output", list.path))
        val choice = IosDevices.choose(IosDevices.parse(list.readText()), wanted.orNull)
        logger.info("The checks before the phone build took ${(System.nanoTime() - started) / NANOS_PER_MILLI} ms.")
        val stops = build?.stops.orEmpty() + listOfNotNull((choice as? DeviceChoice.Failed)?.message)
        if (stops.isNotEmpty()) throw GradleException(stops.joinToString("\n"))
        write((choice as DeviceChoice.Chosen), list)
    }

    private fun write(choice: DeviceChoice.Chosen, list: File) {
        for (note in choice.notes) logger.lifecycle(note)
        val device = choice.device
        val udid = device.udid ?: throw GradleException("devicectl gives no UDID for ${device.describe()}. The device list is in $list.")
        logger.lifecycle("iOS device: ${device.describe()}, UDID $udid")
        val properties = Properties()
        // The phone as checkIosSetup and every stop name it, for the run's own lines.
        properties["description"] = device.describe()
        properties["udid"] = udid
        properties["identifier"] = device.identifier
        // Gradle makes the folder of an output file, but the task does not count on it.
        val file = deviceFile.get().asFile.apply { parentFile.mkdirs() }
        file.outputStream().use { properties.store(it, null) }
    }
}

/**
 * Builds the iOS app with `xcodebuild` from the generated project, for the simulator or, when
 * [deviceFile] is set, for the phone it names, signed by [teamId]. Xcode's output goes to
 * [logFile]; the console gets the app's path, or on failure the error lines and the log's path.
 */
@DisableCachingByDefault(because = "xcodebuild keeps its own incremental state in derived/.")
internal abstract class BuildIosApp @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Internal
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    abstract val appName: Property<String>

    /** `Debug` or `Release`. */
    @get:Input
    abstract val configuration: Property<String>

    @get:Input
    @get:Optional
    abstract val teamId: Property<String>

    /** Where [teamId] came from, as the signing line names it. */
    @get:Internal
    abstract val teamIdSource: Property<String>

    /** The app's bundle id, which the stops for a failed build name. */
    @get:Internal
    abstract val bundleId: Property<String>

    /** The service that lets one `xcodebuild` run at a time; the task declares it with `usesService`. */
    @get:Internal
    abstract val xcodebuildService: Property<BuildService<*>>

    /** The file [SelectIosDevice] writes; absent for a simulator build. */
    @get:Internal
    abstract val deviceFile: RegularFileProperty

    @get:Internal
    abstract val logFile: RegularFileProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun build() {
        val out = outputDirectory.get().asFile
        val name = appName.get()
        val destination = if (deviceFile.isPresent) {
            val properties = Properties().apply { deviceFile.get().asFile.inputStream().use { load(it) } }
            // A line in ~/.gradle/gradle.properties signs every game on the machine, so say which team signs this one.
            logger.lifecycle(IosApp.signingWith(teamId.get(), teamIdSource.get()))
            IosDestination.Device(udid = properties.getProperty("udid"), teamId = teamId.get())
        } else {
            IosDestination.Simulator
        }
        val derived = File(out, "derived")
        val app = Xcodebuild.appPath(derived, name, configuration.get(), destination)
        // Xcode leaves files of an earlier build in the bundle, such as the AppIcon PNGs after
        // the icon is removed, so every build starts from no bundle; that costs a second or two.
        deleteTree(app.toPath())
        val command = Xcodebuild.command(File(out, "$name.xcodeproj"), name, configuration.get(), destination, derived)
        val log = logFile.get().asFile
        log.parentFile.mkdirs()
        val result = log.outputStream().use { stream ->
            exec.exec {
                commandLine(command)
                standardOutput = stream
                errorOutput = stream
                isIgnoreExitValue = true
            }
        }
        if (result.exitValue != 0) throw GradleException(Xcodebuild.failure(result.exitValue, log.readText(), log, bundleId.get()))
        logger.lifecycle("iOS app: $app")
        logger.lifecycle("xcodebuild log: $log")
    }
}

/** Opens the generated Xcode project in Xcode. */
@DisableCachingByDefault(because = "Opens an application.")
internal abstract class OpenIosProject @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Internal
    abstract val projectDirectory: DirectoryProperty

    @get:Input
    abstract val gradleTask: Property<String>

    @TaskAction
    fun open() {
        val project = projectDirectory.get().asFile
        CommandRunner(exec).run(listOf("open", project.path))
        logger.lifecycle("Opened $project in Xcode.")
        logger.lifecycle(
            "Xcode builds from the executables linked now; after changing the game, run ./gradlew ${gradleTask.get()} again.",
        )
    }
}

/**
 * Stands in for an iOS task that cannot work in this build and stops with [reason], which names
 * the fix. Registered in place of the real task, so it depends on nothing and nothing links.
 */
@DisableCachingByDefault(because = "Only fails.")
internal abstract class IosStop : DefaultTask() {
    @get:Input
    abstract val reason: Property<String>

    @TaskAction
    fun stop() {
        throw GradleException(reason.get())
    }
}

/**
 * Checks before anything links that the run properties can go to a phone: a malformed
 * `klyph.screenshot`, or a path on the Mac in it or in `klyph.music`, stops here with the
 * sentence of [RunEnvironment.deviceProblem], not after a release link of several minutes.
 */
@DisableCachingByDefault(because = "Only checks properties.")
internal abstract class CheckIosRun : DefaultTask() {
    /** The `klyph.*` Gradle properties. */
    @get:Input
    abstract val properties: MapProperty<String, String>

    /** The `KLYPH_*` variables of the shell. */
    @get:Input
    abstract val environment: MapProperty<String, String>

    @TaskAction
    fun check() {
        RunEnvironment.deviceProblem(properties.get(), environment.get())?.let { throw GradleException(it) }
    }
}

/**
 * Installs the app [assembleIosDevice] built on the phone [SelectIosDevice] chose, runs it with
 * the `KLYPH_*` run properties, streams its output and fails unless it exits with code 0; see
 * [IosDeviceRun]. A relative `klyph.screenshot` path comes back to that path under
 * [rootDirectory].
 */
@DisableCachingByDefault(because = "Runs the game on a phone.")
internal abstract class RunIosApp : DefaultTask() {
    @get:Input
    abstract val bundleId: Property<String>

    /** The service that lets one phone run go at a time; the task declares it with `usesService`. */
    @get:Internal
    abstract val deviceRunService: Property<BuildService<*>>

    /** The `.app` folder to install. */
    @get:Internal
    abstract val app: DirectoryProperty

    /** The file [SelectIosDevice] writes. */
    @get:Internal
    abstract val deviceFile: RegularFileProperty

    /** The `klyph.*` Gradle properties. */
    @get:Input
    abstract val properties: MapProperty<String, String>

    /** The `KLYPH_*` variables of the shell. */
    @get:Input
    abstract val environment: MapProperty<String, String>

    /** The root project's folder, which a relative screenshot path is under. */
    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    @get:Internal
    abstract val logDirectory: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun run() {
        val device = Properties().apply { deviceFile.get().asFile.inputStream().use { load(it) } }
        val values = RunEnvironment.forDevice(properties.get(), environment.get())
        val console = RunConsole(task = { logger.lifecycle(it) }, app = { println(it) }, warn = { logger.warn(it) })
        IosDeviceRun(Devicectl.TOOL, logDirectory.get().asFile, name, console).run(
            app = app.get().asFile,
            bundleId = bundleId.get(),
            device = RunDevice(name = device.getProperty("description"), identifier = device.getProperty("identifier")),
            environment = values,
            screenshot = values["KLYPH_SCREENSHOT"]?.let { RunEnvironment.screenshotPathOf(it) },
            rootDirectory = rootDirectory.get().asFile,
        )
    }
}
