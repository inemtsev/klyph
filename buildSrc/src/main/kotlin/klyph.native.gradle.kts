// Convention plugin for the engine modules (klyph-platform, klyph, samples). The klyph Gradle
// plugin's library mode, com.eventslooped.klyph.library, configures the Kotlin/Native targets
// selected by klyph.targets, finds SDL3 and adds the SDL3 link flags every test binary needs,
// exactly as it does for a game. This plugin adds what only the engine build wants on top: tests
// run on the host's own target and, on a Mac, in the iOS Simulator, `check` compiles every other
// target, and, through klyph.lint, native interop stays inside klyph-platform. The executables
// apply com.eventslooped.klyph instead.
//
// The engine build expects an installed SDL3 for the desktop targets: the root gradle.properties
// sets klyph.sdl3.download=false, so the plugin stops with the folders it searched instead of
// downloading SDL's release. No system has an SDL3 for iOS, so for those targets the plugin
// still fetches SDL3.xcframework from that release unless -Psdl3.xcframework names one.

import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget

plugins {
    id("com.eventslooped.klyph.library")
    id("klyph.lint")
}

// The plugin creates the targets once the build script has run, so everything below is lazy.
// A macOS host compiles every target and runs its cinterop with the toolchains Kotlin/Native
// keeps in ~/.konan and, for iOS, with Xcode; Linux and Windows hosts cannot build macosArm64,
// and Kotlin/Native disables it there with a warning. The plugin never configures the iOS
// targets on those hosts.
val hostTarget: String = klyph.hostTarget.get()

// On a Mac with Xcode the plugin adds the iOS targets by itself when no targets property is
// given, so that the games' iOS apps can link against these modules. `check` leaves those
// targets to the builds that need them; with -Pklyph.targets or -Pklyph.target naming them, it
// compiles and tests them as below.
val targetsNamed: Boolean = providers.gradleProperty("klyph.targets").isPresent || providers.gradleProperty("klyph.target").isPresent
fun checksTarget(name: String): Boolean = targetsNamed || !name.startsWith("ios")

kotlin {
    // Tests run on the host's own target and, when iosSimulatorArm64 is named, in the iOS
    // Simulator, whose test binary the plugin links for a library on a Mac: `check` runs both.
    // Any other target's test binary cannot execute here. The plugin already skips linking it;
    // `check` still compiles the main and test sources of every such target.
    targets.withType<KotlinNativeTarget>().matching { it.name != hostTarget && it.name != "iosSimulatorArm64" && checksTarget(it.name) }.configureEach {
        val target = this
        tasks.matching { it.name == target.name + "Test" }.configureEach { enabled = false }
        tasks.named("check") {
            dependsOn(target.compilations.getByName("main").compileTaskProvider)
            dependsOn(target.compilations.getByName("test").compileTaskProvider)
        }
    }
}

// With several targets, nativeMain is a shared source set compiled against the commonized
// interop; checking it here catches a declaration the commonizer leaves out.
val configuredTargets: Provider<List<String>> = klyph.configuredTargets
val metadataCompilations = tasks.matching { it.name.startsWith("compile") && it.name.endsWith("KotlinMetadata") }
tasks.named("check") {
    dependsOn(configuredTargets.map { targets -> if (targets.count { checksTarget(it) } > 1) metadataCompilations.toList() else emptyList() })
}
