package com.eventslooped.klyph.gradle

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.plugin.mpp.Executable
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import java.io.File

/**
 * Registers the iOS app tasks of a game: `generateIosProject`, `assembleIosSimulator[Debug]`,
 * `assembleIosDevice[Debug]`, `openIosProject` and the `selectIosDevice` they use. When the build
 * cannot make an app, each is an [IosStop] that names the fix and depends on nothing, so the
 * stop comes before anything links; the phone builds stop the same way without a team id.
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
        if (stop != null || bundleId == null || xcframework == null) {
            val reason = stop ?: IosStops.missingBundleId()
            for (name in TASKS.keys) stopTask(name, reason)
            return
        }
        fun executable(target: String, type: NativeBuildType): Executable = executables.getValue(target to type)
        val phoneDebug = executable(KlyphTargets.IOS_ARM64, NativeBuildType.DEBUG)
        val phoneRelease = executable(KlyphTargets.IOS_ARM64, NativeBuildType.RELEASE)
        val simulatorDebug = executable(KlyphTargets.IOS_SIMULATOR_ARM64, NativeBuildType.DEBUG)
        val simulatorRelease = executable(KlyphTargets.IOS_SIMULATOR_ARM64, NativeBuildType.RELEASE)
        val name = IosApp.productName(project.name)
        val team = teamId()

        val generate = tasks.register(GENERATE, GenerateIosProject::class.java) {
            describe(GENERATE)
            appName.set(name)
            this.bundleId.set(bundleId)
            displayName.set(extension.ios.displayName.map { it.trim() }.filter { it.isNotEmpty() }.orElse(project.name))
            marketingVersion.set(IosApp.marketingVersion(project.version.toString()))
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
        val select = selectTask()
        // A wrong icon or a missing phone stops the build before the slow links, not after.
        for (binary in listOf(phoneDebug, phoneRelease, simulatorDebug, simulatorRelease)) {
            binary.linkTaskProvider.configure { mustRunAfter(generate, select) }
        }

        app(SIMULATOR, "Release", simulatorRelease, generate, device = null)
        app(SIMULATOR_DEBUG, "Debug", simulatorDebug, generate, device = null)
        if (team == null) {
            stopTask(DEVICE, IosStops.missingTeamId(DEVICE))
            stopTask(DEVICE_DEBUG, IosStops.missingTeamId(DEVICE_DEBUG))
        } else {
            app(DEVICE, "Release", phoneRelease, generate, select, team)
            app(DEVICE_DEBUG, "Debug", phoneDebug, generate, select, team)
        }
        tasks.register(OPEN, OpenIosProject::class.java) {
            describe(OPEN)
            dependsOn(generate, phoneDebug.linkTaskProvider, phoneRelease.linkTaskProvider)
            projectDirectory.set(out.map { it.dir("$name.xcodeproj") })
            gradleTask.set(taskPath(OPEN))
        }
    }

    private fun selectTask(): TaskProvider<SelectIosDevice> =
        tasks.register(SELECT, SelectIosDevice::class.java) {
            description = "Picks the iPhone or iPad the phone build is for: the paired one, wired before Wi-Fi, " +
                "or the one -P${IosDevices.DEVICE_PROPERTY}=<name or UDID> names."
            wanted.set(project.providers.gradleProperty(IosDevices.DEVICE_PROPERTY))
            listFile.set(out.map { it.file("logs/devices.json") })
            deviceFile.set(out.map { it.file("device.properties") })
        }

    private fun app(
        taskName: String,
        configuration: String,
        binary: Executable,
        generate: TaskProvider<GenerateIosProject>,
        device: TaskProvider<SelectIosDevice>?,
        team: IosSetting? = null,
    ) {
        val service = xcodebuild
        tasks.register(taskName, BuildIosApp::class.java) {
            describe(taskName)
            usesService(service)
            xcodebuildService.set(service)
            dependsOn(generate, binary.linkTaskProvider)
            outputDirectory.set(out)
            appName.set(IosApp.productName(project.name))
            this.configuration.set(configuration)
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

    /**
     * The build's one [XcodebuildService], looked up once for the project's builds. The first copy
     * of the plugin to register it records its class in the build's extra properties. Should
     * another copy, loaded by another class loader, find a different class there, it registers
     * its own service under a second name, which serializes only its own builds. Comparing the
     * classes leaves the service itself unmade until a task runs.
     */
    private val xcodebuild: Provider<out BuildService<*>> by lazy {
        val extra = project.gradle.extensions.extraProperties
        val own = XcodebuildService::class.java
        if (!extra.has(SERVICE_OWNER_KEY)) extra.set(SERVICE_OWNER_KEY, own)
        val name = if (extra.get(SERVICE_OWNER_KEY) === own) {
            XcodebuildService.NAME
        } else {
            "${XcodebuildService.NAME}-${System.identityHashCode(own)}"
        }
        project.gradle.sharedServices.registerIfAbsent(name, own) { maxParallelUsages.set(1) }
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
        private const val SERVICE_OWNER_KEY = "com.eventslooped.klyph.xcodebuildServiceClass"
        const val GENERATE: String = "generateIosProject"
        const val SIMULATOR: String = "assembleIosSimulator"
        const val SIMULATOR_DEBUG: String = "assembleIosSimulatorDebug"
        const val DEVICE: String = "assembleIosDevice"
        const val DEVICE_DEBUG: String = "assembleIosDeviceDebug"
        const val OPEN: String = "openIosProject"
        const val SELECT: String = "selectIosDevice"

        /** The public iOS tasks and their descriptions, as `./gradlew tasks` shows them. */
        val TASKS: Map<String, String> = linkedMapOf(
            GENERATE to "Writes the Xcode project of the iOS app into build/klyph/ios/, with the assets, the icon and the Info.plist.",
            SIMULATOR to "Builds the iOS Simulator app from the release executable. Unsigned: it needs no team id and no phone.",
            SIMULATOR_DEBUG to "Builds the iOS Simulator app from the debug executable. Unsigned: it needs no team id and no phone.",
            DEVICE to "Builds and signs the iPhone app from the release executable, for the paired iPhone, cable before Wi-Fi. " +
                "Release is the default because a debug build runs too slowly on a phone to judge a game by. Needs klyph.ios.teamId.",
            DEVICE_DEBUG to "Builds and signs the iPhone app from the debug executable, for the paired iPhone, cable before Wi-Fi. " +
                "Needs klyph.ios.teamId.",
            OPEN to "Links the phone executables, writes the Xcode project and opens it in Xcode, for its debugger and Instruments.",
        )
    }
}
