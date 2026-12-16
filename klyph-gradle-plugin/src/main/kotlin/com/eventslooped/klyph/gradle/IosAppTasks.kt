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
        val teamId = extension.ios.teamId.map { it.trim() }.filter { it.isNotEmpty() }.orNull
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

        val generate = tasks.register(GENERATE, GenerateIosProject::class.java) {
            describe(GENERATE)
            appName.set(name)
            this.bundleId.set(bundleId)
            displayName.set(extension.ios.displayName.map { it.trim() }.filter { it.isNotEmpty() }.orElse(project.name))
            marketingVersion.set(IosApp.marketingVersion(project.version.toString()))
            if (teamId != null) this.teamId.set(teamId)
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
        val select = tasks.register(SELECT, SelectIosDevice::class.java) {
            description = "Picks the iPhone or iPad the phone build is for: the paired one, wired before Wi-Fi, " +
                "or the one -P${IosDevices.DEVICE_PROPERTY}=<name or UDID> names."
            wanted.set(project.providers.gradleProperty(IosDevices.DEVICE_PROPERTY))
            listFile.set(out.map { it.file("logs/devices.json") })
            deviceFile.set(out.map { it.file("device.properties") })
        }
        // A wrong icon or a missing phone stops the build before the slow links, not after.
        for (binary in listOf(phoneDebug, phoneRelease, simulatorDebug, simulatorRelease)) {
            binary.linkTaskProvider.configure { mustRunAfter(generate, select) }
        }

        app(SIMULATOR, "Release", simulatorRelease, generate, device = null)
        app(SIMULATOR_DEBUG, "Debug", simulatorDebug, generate, device = null)
        if (teamId == null) {
            stopTask(DEVICE, IosStops.missingTeamId(DEVICE))
            stopTask(DEVICE_DEBUG, IosStops.missingTeamId(DEVICE_DEBUG))
        } else {
            app(DEVICE, "Release", phoneRelease, generate, select, teamId)
            app(DEVICE_DEBUG, "Debug", phoneDebug, generate, select, teamId)
        }
        tasks.register(OPEN, OpenIosProject::class.java) {
            describe(OPEN)
            dependsOn(generate, phoneDebug.linkTaskProvider, phoneRelease.linkTaskProvider)
            projectDirectory.set(out.map { it.dir("$name.xcodeproj") })
            gradleTask.set(taskPath(OPEN))
        }
    }

    private fun app(
        taskName: String,
        configuration: String,
        binary: Executable,
        generate: TaskProvider<GenerateIosProject>,
        device: TaskProvider<SelectIosDevice>?,
        teamId: String? = null,
    ) {
        val service = xcodebuildService()
        tasks.register(taskName, BuildIosApp::class.java) {
            describe(taskName)
            usesService(service)
            xcodebuildService.set(service)
            dependsOn(generate, binary.linkTaskProvider)
            outputDirectory.set(out)
            appName.set(IosApp.productName(project.name))
            this.configuration.set(configuration)
            if (teamId != null) this.teamId.set(teamId)
            if (device != null) {
                dependsOn(device)
                deviceFile.set(device.flatMap { it.deviceFile })
            }
            logFile.set(out.map { it.file("logs/$taskName.log") })
        }
    }

    /**
     * Returns the build's one [XcodebuildService]. Should another copy of the plugin, loaded by
     * another class loader, have registered the name first, this copy registers its own under a
     * second name, which serializes only its own builds.
     */
    private fun xcodebuildService(): Provider<out BuildService<*>> {
        val services = project.gradle.sharedServices
        val existing = services.registrations.findByName(XcodebuildService.NAME)
        val name = if (existing == null || existing.service.get() is XcodebuildService) {
            XcodebuildService.NAME
        } else {
            "${XcodebuildService.NAME}-${System.identityHashCode(XcodebuildService::class.java)}"
        }
        return services.registerIfAbsent(name, XcodebuildService::class.java) { maxParallelUsages.set(1) }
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
