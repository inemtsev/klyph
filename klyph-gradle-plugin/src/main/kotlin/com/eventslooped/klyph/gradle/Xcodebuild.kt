package com.eventslooped.klyph.gradle

import java.io.File

/** Where an iOS app is built for: the iOS Simulator, unsigned, or a phone, signed by a team. */
internal sealed interface IosDestination {
    /** Name of the SDK, which is also the suffix of Xcode's products folder. */
    val sdk: String

    object Simulator : IosDestination {
        override val sdk: String = "iphonesimulator"

        override fun toString(): String = "Simulator"
    }

    class Device(val udid: String, val teamId: String) : IosDestination {
        override val sdk: String = "iphoneos"

        override fun toString(): String = "Device($udid)"
    }
}

/** The `xcodebuild` command lines of the iOS tasks, and how their output is read. */
internal object Xcodebuild {
    /**
     * Returns the command that builds the scheme [scheme] of [project] in [configuration]
     * (`Debug` or `Release`) for [destination], with Xcode's build folders under [derivedData].
     *
     * A phone build lets Xcode register the phone and create the provisioning profile
     * (`-allowProvisioningUpdates` with the phone's UDID, which a free team needs) and signs
     * with the team. A simulator build names no team.
     */
    fun command(project: File, scheme: String, configuration: String, destination: IosDestination, derivedData: File): List<String> {
        val target = when (destination) {
            is IosDestination.Device -> listOf("-destination", "id=${destination.udid}")
            IosDestination.Simulator -> listOf("-sdk", destination.sdk, "-destination", "generic/platform=iOS Simulator")
        }
        val signing = when (destination) {
            is IosDestination.Device -> listOf("-allowProvisioningUpdates", "DEVELOPMENT_TEAM=${destination.teamId}")
            IosDestination.Simulator -> emptyList()
        }
        return listOf("xcrun", "xcodebuild", "-project", project.path, "-scheme", scheme, "-configuration", configuration) +
            target + listOf("-derivedDataPath", derivedData.path) + signing + "build"
    }

    /** Returns where the build of [name] in [configuration] for [destination] leaves the app. */
    fun appPath(derivedData: File, name: String, configuration: String, destination: IosDestination): File =
        File(derivedData, productPath(name, configuration, destination.sdk))

    /** Returns where under the derived data folder the build of [name] in [configuration] for [sdk] leaves the app. */
    fun productPath(name: String, configuration: String, sdk: String): String = "Build/Products/$configuration-$sdk/$name.app"

    /** Returns the lines of an `xcodebuild` [log] that report an error, each once and in order, at most [limit]. */
    fun errorLines(log: String, limit: Int = 12): List<String> =
        log.lineSequence().map { it.trim() }.filter { it.contains("error:") }.distinct().take(limit).toList()

    /**
     * Returns the failure message of an `xcodebuild` run for the app [bundleId] that ended with
     * [exitCode]: the stop [IosFailures] knows for its [log], or else the log's error lines, and
     * the path of the log file, [logFile].
     */
    fun failure(exitCode: Int, log: String, logFile: File, bundleId: String): String {
        val known = IosFailures.explainOrNull(log, bundleId)
        val errors = errorLines(log)
        return when {
            known != null -> "$known The whole log is in $logFile."
            errors.isEmpty() -> "xcodebuild failed with exit code $exitCode and printed no error line. The whole log is in $logFile."
            else -> "xcodebuild failed with exit code $exitCode:\n${errors.joinToString("\n")}\nThe whole log is in $logFile."
        }
    }
}
