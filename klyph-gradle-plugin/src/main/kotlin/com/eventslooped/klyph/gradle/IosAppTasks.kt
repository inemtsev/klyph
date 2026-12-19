package com.eventslooped.klyph.gradle

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.plugin.mpp.Executable
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import java.io.File

/**
 * Registers the iOS app tasks of a game: `checkIosSetup`, `generateIosProject`,
 * `assembleIosSimulator[Debug]`, `assembleIosDevice[Debug]`, `runIosDevice[Debug]`,
 * `openIosProject` and the `checkIosRun` and `selectIosDevice` they use. When the build cannot
 * make an app, each is an [IosStop] that names the fix and depends on nothing, so the stop comes
 * before anything links; on a Mac `checkIosSetup` still runs, to show what is missing, the stop
 * among it. The phone builds and runs stop the same way without a team id, through
 * [IosTeamIdStop], which names the team ids of the keychain's certificates.
 */
internal class IosAppTasks(private val project: Project, private val extension: KlyphExtension) {
    private val tasks = project.tasks
    private val out = project.layout.buildDirectory.dir("klyph/ios")

    /**
     * Registers the tasks. [stop] is why no app can be built here, or `null`; when it is `null`,
     * [executables] holds the four iOS executables by target name and build type and
     * [xcframework] the `SDL3.xcframework` they link.
     */
    fun register(stop: String?, bundleId: String?, executables: Map<Pair<String, NativeBuildType>, Executable>, xcframework: File?) {
        val team = teamId()
        val isMac = extension.hostTarget.get() == KlyphTargets.MACOS_ARM64
        if (stop != null || bundleId == null || xcframework == null) {
            val reason = stop ?: IosStops.missingBundleId()
            // A Mac without the iPhone SDK fails the Xcode lines, which say more than the stop.
            val buildStop = reason.takeUnless { it == IosSupport.NO_SDK_STOP }
            for (name in TASKS.keys) if (name == CHECK_SETUP && isMac) setupCheck(team, buildStop) else stopTask(name, reason)
            return
        }
        setupCheck(team, null)
        fun executable(target: String, type: NativeBuildType): Executable = executables.getValue(target to type)
        val phoneDebug = executable(KlyphTargets.IOS_ARM64, NativeBuildType.DEBUG)
        val phoneRelease = executable(KlyphTargets.IOS_ARM64, NativeBuildType.RELEASE)
        val simulatorDebug = executable(KlyphTargets.IOS_SIMULATOR_ARM64, NativeBuildType.DEBUG)
        val simulatorRelease = executable(KlyphTargets.IOS_SIMULATOR_ARM64, NativeBuildType.RELEASE)
        val name = IosApp.productName(project.name)

        val generate = tasks.register(GENERATE, GenerateIosProject::class.java) {
            describe(GENERATE)
            appName.set(name)
            this.bundleId.set(bundleId)
            displayName.set(extension.ios.displayName.map { it.trim() }.filter { it.isNotEmpty() }.orElse(project.name))
            marketingVersion.set(IosApp.marketingVersion(project.version.toString()))
            orientation.set(extension.ios.orientation)
            if (team != null) {
                this.teamId.set(team.value)
                teamIdSource.set(team.source)
            }
            icon.set(extension.ios.icon)
            this.xcframework.set(xcframework.path)
            debugDeviceExecutable.set(phoneDebug.outputFile.path)
            debugSimulatorExecutable.set(simulatorDebug.outputFile.path)
            releaseDeviceExecutable.set(phoneRelease.outputFile.path)
            releaseSimulatorExecutable.set(simulatorRelease.outputFile.path)
            debugDeviceLink.set(taskPath(phoneDebug.linkTaskName))
            debugSimulatorLink.set(taskPath(simulatorDebug.linkTaskName))
            releaseDeviceLink.set(taskPath(phoneRelease.linkTaskName))
            releaseSimulatorLink.set(taskPath(simulatorRelease.linkTaskName))
            gradleRoot.set(project.rootDir.path)
            assetsDirectory.set(extension.assetsDir)
            assetExcludes.set(extension.assetExcludes)
            outputDirectory.set(out)
        }
        val select = selectTask(team)
        // A wrong icon or a missing phone stops the build before the slow links, not after.
        for (binary in listOf(phoneDebug, phoneRelease, simulatorDebug, simulatorRelease)) {
            binary.linkTaskProvider.configure { mustRunAfter(generate, select) }
        }

        app(SIMULATOR, "Release", simulatorRelease, generate, device = null)
        app(SIMULATOR_DEBUG, "Debug", simulatorDebug, generate, device = null)
        phoneTasks(team, bundleId, name, phoneDebug, phoneRelease, generate, select)
        tasks.register(OPEN, OpenIosProject::class.java) {
            describe(OPEN)
            dependsOn(generate, phoneDebug.linkTaskProvider, phoneRelease.linkTaskProvider)
            projectDirectory.set(out.map { it.dir("$name.xcodeproj") })
            gradleTask.set(taskPath(OPEN))
        }
    }

    private fun selectTask(team: IosSetting?): TaskProvider<SelectIosDevice> =
        tasks.register(SELECT, SelectIosDevice::class.java) {
            description = "Picks the iPhone or iPad the phone build is for: the paired one, wired before Wi-Fi, " +
                "or the one -P${IosDevices.DEVICE_PROPERTY}=<name or UDID> names."
            wanted.set(project.providers.gradleProperty(IosDevices.DEVICE_PROPERTY))
            if (team != null) {
                teamId.set(team.value)
                teamIdSource.set(team.source)
            }
            developerDirectory.set(project.providers.environmentVariable(ProcessTools.DEVELOPER_DIR))
            listFile.set(out.map { it.file("logs/devices.json") })
            deviceFile.set(out.map { it.file("device.properties") })
        }

    /**
     * Registers the phone builds and runs, or, without [team], stops that name it, and the
     * `checkIosRun` the runs start with.
     */
    private fun phoneTasks(
        team: IosSetting?,
        bundleId: String,
        name: String,
        phoneDebug: Executable,
        phoneRelease: Executable,
        generate: TaskProvider<GenerateIosProject>,
        select: TaskProvider<SelectIosDevice>,
    ) {
        if (team == null) {
            for (task in listOf(DEVICE, DEVICE_DEBUG, RUN, RUN_DEBUG)) {
                tasks.register(task, IosTeamIdStop::class.java) {
                    describe(task)
                    signingTask.set(task)
                }
            }
        } else {
            val check = tasks.register(CHECK_RUN, CheckIosRun::class.java) {
                description = "Checks that the KLYPH_* run properties can go to a phone, before anything links."
                properties.set(project.providers.gradlePropertiesPrefixedBy("klyph."))
                environment.set(project.providers.environmentVariablesPrefixedBy("KLYPH_"))
            }
            // A path on the Mac stops the run before the phone is asked for and before the slow links.
            for (task in listOf(generate, select, phoneDebug.linkTaskProvider, phoneRelease.linkTaskProvider)) {
                task.configure { mustRunAfter(check) }
            }
            val release = app(DEVICE, "Release", phoneRelease, generate, select, team)
            val debug = app(DEVICE_DEBUG, "Debug", phoneDebug, generate, select, team)
            run(RUN, "Release", release, select, check, bundleId, name)
            run(RUN_DEBUG, "Debug", debug, select, check, bundleId, name)
        }
    }

    private fun app(
        taskName: String,
        configuration: String,
        binary: Executable,
        generate: TaskProvider<GenerateIosProject>,
        device: TaskProvider<SelectIosDevice>?,
        team: IosSetting? = null,
    ): TaskProvider<BuildIosApp> {
        val service = xcodebuild
        return tasks.register(taskName, BuildIosApp::class.java) {
            describe(taskName)
            usesService(service)
            xcodebuildService.set(service)
            dependsOn(generate, binary.linkTaskProvider)
            outputDirectory.set(out)
            appName.set(IosApp.productName(project.name))
            this.configuration.set(configuration)
            bundleId.set(generate.flatMap { it.bundleId })
            if (team != null) {
                teamId.set(team.value)
                teamIdSource.set(team.source)
            }
            if (device != null) {
                dependsOn(device)
                deviceFile.set(device.flatMap { it.deviceFile })
            }
            logFile.set(out.map { it.file("logs/$taskName.log") })
        }
    }

    private fun run(
        taskName: String,
        configuration: String,
        assemble: TaskProvider<BuildIosApp>,
        select: TaskProvider<SelectIosDevice>,
        check: TaskProvider<CheckIosRun>,
        bundleId: String,
        name: String,
    ) {
        val service = deviceRun
        tasks.register(taskName, RunIosApp::class.java) {
            describe(taskName)
            usesService(service)
            deviceRunService.set(service)
            dependsOn(check, assemble)
            this.bundleId.set(bundleId)
            app.set(out.map { it.dir("derived/" + Xcodebuild.productPath(name, configuration, "iphoneos")) })
            deviceFile.set(select.flatMap { it.deviceFile })
            properties.set(project.providers.gradlePropertiesPrefixedBy("klyph."))
            environment.set(project.providers.environmentVariablesPrefixedBy("KLYPH_"))
            rootDirectory.set(project.layout.settingsDirectory)
            logDirectory.set(out.map { it.dir("logs") })
        }
    }

    /** The build's one [XcodebuildService], looked up once for the project's builds. */
    private val xcodebuild: Provider<out BuildService<*>> by lazy { oneAtATime(XcodebuildService.NAME, XcodebuildService::class.java) }

    /** The build's one [DeviceRunService], looked up once for the project's runs. */
    private val deviceRun: Provider<out BuildService<*>> by lazy { oneAtATime(DeviceRunService.NAME, DeviceRunService::class.java) }

    /**
     * Returns the build's one service of [type] registered as [name] with `maxParallelUsages = 1`,
     * so the tasks that use it run one at a time. The first copy of the plugin to register [name]
     * records its class in the build's extra properties. Should another copy, loaded by another
     * class loader, find a different class there, it registers its own service under a second
     * name, which serializes only its own tasks. Comparing the classes leaves the service itself
     * unmade until a task runs.
     */
    private fun <T : BuildService<BuildServiceParameters.None>> oneAtATime(name: String, type: Class<T>): Provider<out BuildService<*>> {
        val extra = project.gradle.extensions.extraProperties
        val key = "$SERVICE_OWNER_KEY.$name"
        if (!extra.has(key)) extra.set(key, type)
        val unique = if (extra.get(key) === type) name else "$name-${System.identityHashCode(type)}"
        return project.gradle.sharedServices.registerIfAbsent(unique, type) { maxParallelUsages.set(1) }
    }

    /**
     * Returns the team id that signs the phone build and where it came from, or `null` when
     * neither sets one: the Gradle property `klyph.ios.teamId` wins over `ios { teamId }`, as
     * `-P` properties win over the build file elsewhere, so a contributor signs a project whose
     * build file names its owner's team. A blank value counts as not set.
     */
    private fun teamId(): IosSetting? {
        val property = project.providers.gradleProperty(TEAM_ID_PROPERTY).orNull?.trim()?.takeIf { it.isNotEmpty() }
        if (property != null) return IosSetting(property, "the Gradle property $TEAM_ID_PROPERTY")
        return extension.ios.teamId.orNull?.trim()?.takeIf { it.isNotEmpty() }?.let { IosSetting(it, "klyph { ios { teamId } }") }
    }

    /**
     * Registers `checkIosSetup`, which reads the [team] id it may have been given and asks the
     * tools only when it runs, and fails a line with [buildStop], the build's own stop, if any.
     */
    private fun setupCheck(team: IosSetting?, buildStop: String?) {
        tasks.register(CHECK_SETUP, CheckIosSetup::class.java) {
            describe(CHECK_SETUP)
            if (team != null) {
                teamId.set(team.value)
                teamIdSource.set(team.source)
            }
            if (buildStop != null) this.buildStop.set(buildStop)
            wanted.set(project.providers.gradleProperty(IosDevices.DEVICE_PROPERTY))
            developerDirectory.set(project.providers.environmentVariable(ProcessTools.DEVELOPER_DIR))
            appName.set(IosApp.productName(project.name))
            productsDirectory.set(out.map { it.dir("derived/Build/Products") })
        }
    }

    private fun stopTask(taskName: String, reason: String) {
        tasks.register(taskName, IosStop::class.java) {
            describe(taskName)
            this.reason.set(reason)
        }
    }

    private fun Task.describe(taskName: String) {
        group = GROUP
        description = TASKS.getValue(taskName)
    }

    private fun taskPath(taskName: String): String = if (project.path == ":") taskName else "${project.path}:$taskName"

    companion object {
        const val GROUP: String = "application"
        private const val TEAM_ID_PROPERTY = "klyph.ios.teamId"
        private const val SERVICE_OWNER_KEY = "com.eventslooped.klyph.serviceClass"
        const val GENERATE: String = "generateIosProject"
        const val SIMULATOR: String = "assembleIosSimulator"
        const val SIMULATOR_DEBUG: String = "assembleIosSimulatorDebug"
        const val DEVICE: String = "assembleIosDevice"
        const val DEVICE_DEBUG: String = "assembleIosDeviceDebug"
        const val OPEN: String = "openIosProject"
        const val SELECT: String = "selectIosDevice"
        const val RUN: String = "runIosDevice"
        const val RUN_DEBUG: String = "runIosDeviceDebug"
        const val CHECK_RUN: String = "checkIosRun"
        const val CHECK_SETUP: String = "checkIosSetup"

        /** The public iOS tasks and their descriptions, as `./gradlew tasks` shows them. */
        val TASKS: Map<String, String> = linkedMapOf(
            CHECK_SETUP to "Checks what running the game on an iPhone needs, one line each with the fix when it is missing: " +
                "Xcode, a signing certificate, the team id, the paired phone with Developer Mode on, " +
                "and the profile of an app built before.",
            GENERATE to "Writes the Xcode project of the iOS app into build/klyph/ios/, with the assets, the icon and the Info.plist.",
            SIMULATOR to "Builds the iOS Simulator app from the release executable. Unsigned: it needs no team id and no phone.",
            SIMULATOR_DEBUG to "Builds the iOS Simulator app from the debug executable. Unsigned: it needs no team id and no phone.",
            DEVICE to "Builds and signs the iPhone app from the release executable, for the paired iPhone, cable before Wi-Fi. " +
                "Release is the default because a debug build runs too slowly on a phone to judge a game by. Needs klyph.ios.teamId.",
            DEVICE_DEBUG to "Builds and signs the iPhone app from the debug executable, for the paired iPhone, cable before Wi-Fi. " +
                "Needs klyph.ios.teamId.",
            RUN to "Installs the release iPhone app on the paired iPhone and runs it, its output streamed here, " +
                "failing unless it exits with code 0. Release because a debug build runs too slowly on a phone to judge a game by. " +
                "Run properties such as -Pklyph.frames reach the app. Needs klyph.ios.teamId.",
            RUN_DEBUG to "Installs the debug iPhone app on the paired iPhone and runs it, its output streamed here, " +
                "failing unless it exits with code 0. Needs klyph.ios.teamId.",
            OPEN to "Links the phone executables, writes the Xcode project and opens it in Xcode, for its debugger and Instruments.",
        )
    }
}
