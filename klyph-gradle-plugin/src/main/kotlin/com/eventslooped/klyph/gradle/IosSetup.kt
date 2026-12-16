package com.eventslooped.klyph.gradle

/**
 * The sentences the iOS tasks stop with when the Mac or the phone is not ready: Xcode, the team
 * id, a paired phone with Developer Mode on, and a trusted developer. Each names what to do,
 * where, and an example value. They live in one file so that a check of the whole setup, and the
 * explanations [IosFailures] gives for a tool's output, say the same thing in the same words.
 */
internal object IosSetup {
    /** Returns the stop off a Mac, whose own target is [host]. */
    fun notAMac(host: String): String =
        "iOS apps build only on a Mac with Xcode, and this machine builds $host. " +
            "Run the iOS tasks on a Mac; the desktop tasks work here as before."

    /** Returns the stop on a Mac without the iPhone SDK, which [command] failed to find. */
    fun noXcode(command: String): String =
        "This Mac has no iPhone SDK: $command failed, as it does with only the Command Line Tools. " +
            "Install Xcode from the App Store, then run sudo xcode-select -s /Applications/Xcode.app/Contents/Developer."

    /** Returns the stop for [task], which signs the app, when no team id is set. */
    fun missingTeamId(task: String): String =
        "$task signs the app with your Apple team, and no team id is set. " +
            "Add klyph.ios.teamId=${IosApp.EXAMPLE_TEAM_ID}, with your own ten-character team id, to ~/.gradle/gradle.properties " +
            "or set it in klyph { ios { teamId } }; ${IosApp.TEAM_ID_COMMAND} prints your teams' ids after OU=, " +
            "once Xcode has signed in to your Apple account under Settings, Accounts."

    /** Returns the stop when `devicectl` lists no iPhone or iPad at all. */
    fun noPhone(): String =
        "No iPhone or iPad is connected. " +
            "Plug the phone into this Mac with a cable, unlock it and tap Trust, then run the task again."

    /** Returns the stop when [phone], as [IosDevice.describe] gives it, is not paired with this Mac. */
    fun notPaired(phone: String): String =
        "$phone is not paired with this Mac. " +
            "Connect it with a cable, unlock it and tap Trust, or pair it in Xcode under Window > Devices and Simulators."

    /** Returns the stop when [phone], as [IosDevice.describe] gives it, has Developer Mode off. */
    fun developerModeOff(phone: String): String =
        "$phone has Developer Mode off, so it runs no app built here. " +
            "Turn it on in the phone's Settings, Privacy & Security, Developer Mode; the phone restarts, then run the task again."

    /**
     * Returns the stop when the phone refused to launch [bundleId] for its signature, its
     * entitlements or a profile the user has not trusted, which every first install of a free
     * team's app meets; trusting the developer is the fix to try first.
     */
    fun untrustedDeveloper(bundleId: String): String =
        "The phone refused to start $bundleId for an invalid signature, missing entitlements or a profile it does not trust; " +
            "on the first install of an app signed by a personal team, that is the developer certificate the phone does not trust yet. " +
            "On the phone open Settings, General, VPN & Device Management, tap the Apple Development entry, then Trust, " +
            "and run the task again; the app is already installed."
}
