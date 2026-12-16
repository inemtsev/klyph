package com.eventslooped.klyph.gradle

/**
 * The sentences the iOS app tasks stop with when the build cannot make the app, each naming the
 * setting to change and an example value. Pure functions, so the unit tests cover them.
 */
internal object IosStops {
    /** Returns the stop when the icon file at [path] does not exist. */
    fun missingIcon(path: String): String =
        "The icon $path from klyph { ios { icon } } does not exist. " +
            "Put a PNG of ${IosApp.ICON_SIZE} by ${IosApp.ICON_SIZE} pixels there, or point icon at the file."

    /**
     * Returns why a build cannot make the game's iOS app, as the sentence its tasks stop with, or
     * `null` when it can: the machine must build iOS ([support]), the bundle id must be set and
     * well formed, and [targetNames] must hold both iOS targets. [bundleIdSource] names where
     * the bundle id came from and [targetsProperty] the targets property in use, if any.
     */
    fun stop(
        support: IosSupport,
        bundleId: String?,
        bundleIdSource: String,
        targetNames: List<String>,
        targetsProperty: String?,
    ): String? =
        when {
            support is IosSupport.Unavailable -> support.reason
            bundleId == null -> missingBundleId()
            KlyphTargets.IOS_ARM64 !in targetNames || KlyphTargets.IOS_SIMULATOR_ARM64 !in targetNames ->
                targetsLeaveIosOut(targetsProperty ?: "klyph.targets")
            else -> IosApp.bundleIdProblem(bundleId, bundleIdSource)
        }

    /** Returns the stop for an iOS task when no bundle id is set. */
    fun missingBundleId(): String =
        "Building an iOS app needs a bundle id. Set klyph { ios { bundleId = \"${IosApp.EXAMPLE_BUNDLE_ID}\" } } in the build file."

    /** Returns the stop for a phone build of [task] when no team id is set. */
    fun missingTeamId(task: String): String =
        "$task signs the app with your Apple team, and no team id is set. " +
            "Add klyph.ios.teamId=${IosApp.EXAMPLE_TEAM_ID}, with your own ten-character team id, to ~/.gradle/gradle.properties " +
            "or set it in klyph { ios { teamId } }; ${IosApp.TEAM_ID_COMMAND} prints your teams' ids after OU=, " +
            "once Xcode has signed in to your Apple account under Settings, Accounts."

    /**
     * Returns the stop for an iOS task when the `klyph.targets` or `klyph.target` property in
     * [property] leaves out an iOS target the app needs.
     */
    fun targetsLeaveIosOut(property: String): String = if (property == "klyph.target") {
        "-Pklyph.target names one target, and the iOS app tasks link two, iosArm64 and iosSimulatorArm64. " +
            "Drop it, or pass -Pklyph.targets=host,iosArm64,iosSimulatorArm64 instead."
    } else {
        "-P$property leaves out iosArm64 or iosSimulatorArm64, which the iOS app tasks link. " +
            "Drop the property, or name both targets in it, as in -P$property=host,iosArm64,iosSimulatorArm64."
    }
}
