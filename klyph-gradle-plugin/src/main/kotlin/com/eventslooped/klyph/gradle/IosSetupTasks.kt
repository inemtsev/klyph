package com.eventslooped.klyph.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.time.Instant
import java.time.ZoneId

/**
 * Prints one line per requirement of running the game on an iPhone, with its state and, when it
 * is not met, the fix, in the order a newcomer meets them (see [IosSetupCheck.lines]), and fails
 * at the end when one is not met or could not be checked, so one run shows everything. Notes,
 * such as whether the phone is locked now, are printed and not counted. It reads the keychain and
 * asks the phone only when it runs, and changes nothing. The lines print at the quiet level, so
 * `--quiet` keeps them with the summary.
 */
@DisableCachingByDefault(because = "Asks the Mac and the phone how they stand now.")
internal abstract class CheckIosSetup : DefaultTask() {
    @get:Input
    @get:Optional
    abstract val teamId: Property<String>

    /** Where [teamId] came from, which the Team id line names. */
    @get:Internal
    abstract val teamIdSource: Property<String>

    /** The `-Pklyph.ios.device` value, which picks the phone as the phone tasks do. */
    @get:Input
    @get:Optional
    abstract val wanted: Property<String>

    /** The shell's `DEVELOPER_DIR`, which wins over `xcode-select`. */
    @get:Input
    @get:Optional
    abstract val developerDirectory: Property<String>

    @get:Input
    abstract val appName: Property<String>

    /** The build's own stop, such as a missing bundle id, which every iOS task but this one stops with. */
    @get:Input
    @get:Optional
    abstract val buildStop: Property<String>

    /** The folder the phone builds leave the apps in, `derived/Build/Products`. */
    @get:Internal
    abstract val productsDirectory: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun check() {
        val started = System.nanoTime()
        val products = productsDirectory.get().asFile
        val apps = listOf("Release" to IosAppTasks.RUN, "Debug" to IosAppTasks.RUN_DEBUG).map { (configuration, task) ->
            BuiltApp("${appName.get()}.app ($configuration)", task, products.resolve("$configuration-iphoneos/${appName.get()}.app"))
        }
        val setup = IosSetupCheck(ProcessTools(developerDirectory.orNull), Instant.now(), ZoneId.systemDefault(), temporaryDir)
        val team = teamId.orNull?.let { IosSetting(it, teamIdSource.get()) }
        val lines = setup.lines(team, wanted.orNull, developerDirectory.orNull, apps, System.getProperty("os.version")) +
            listOfNotNull(buildStop.orNull?.let { SetupLine("Build", CheckState.FAILED, it) })
        logger.quiet("What running the game on an iPhone needs, in the order to set it up:")
        for (line in lines) logger.quiet(line.render())
        logger.info("checkIosSetup asked the tools in ${(System.nanoTime() - started) / NANOS_PER_MILLI} ms.")
        val failed = lines.count { it.state == CheckState.FAILED }
        val unknown = lines.count { it.state == CheckState.UNKNOWN }
        val total = lines.count { it.state != CheckState.NOTE }
        if (failed + unknown > 0) throw GradleException(IosSetup.setupSummary(failed, unknown, total))
        logger.quiet(IosSetup.setupSummary(0, 0, total))
    }
}

/**
 * Stands in for a phone task that signs the app when no team id is set, as [IosStop] does, and
 * stops with [IosSetup.missingTeamId]: the sentence names the team id of every Apple
 * Development certificate in the keychain as a line to add, read here when the task runs, so a
 * build that does not run it reads nothing. The plugin uses none of those ids by itself.
 */
@DisableCachingByDefault(because = "Only fails.")
internal abstract class IosTeamIdStop : DefaultTask() {
    @get:Input
    abstract val signingTask: Property<String>

    @TaskAction
    fun stop() {
        val hint = IosSetupCheck(ProcessTools(null), Instant.now(), ZoneId.systemDefault(), temporaryDir).teamIdHint()
        throw GradleException(IosSetup.missingTeamId(signingTask.get(), hint))
    }
}

/** Nanoseconds in a millisecond, for the timings the checks log at `--info`. */
internal const val NANOS_PER_MILLI: Long = 1_000_000
