// Convention plugin for the engine modules (klyph-platform, klyph, klyph-physics, samples). The
// klyph Gradle plugin's library mode, com.eventslooped.klyph.library, configures the
// Kotlin/Native targets selected by klyph.targets, finds SDL3 and adds the SDL3 link flags every
// test binary needs, exactly as it does for a game. This plugin adds what only the engine build
// wants on top: the targets host and ios, tests on the host's own target and, when a targets
// setting names iosSimulatorArm64 or all, in the iOS Simulator, `check` compiling every other
// target, and, through klyph.lint, native interop staying inside klyph-platform. The executables
// apply com.eventslooped.klyph instead.
//
// The engine build expects an installed SDL3 for the desktop targets: the root gradle.properties
// sets klyph.sdl3.download=false, so the plugin stops with the folders it searched instead of
// downloading SDL's release. No system has an SDL3 for iOS, so on a Mac with Xcode, where ios
// selects the two iOS targets, the plugin still fetches SDL3.xcframework from that release once
// unless -Psdl3.xcframework names one.

import org.jetbrains.kotlin.gradle.InternalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.mpp.AbstractKotlinTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinVariant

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

// The engine opts in to the iOS targets, which ios selects only on a Mac with Xcode's iPhone SDK,
// so that the games' iOS apps (squish, the sandbox) link against these modules. Elsewhere it
// selects nothing, and the modules build for the host alone.
klyph {
    targets.set(listOf("host", "ios"))
}

kotlin {
    // Tests run on the host's own target and, when a targets setting names iosSimulatorArm64 or
    // all, in the iOS Simulator, whose test binary the plugin then links: `check` runs both. Any
    // other target's test binary cannot execute here. The plugin already skips linking it;
    // `check` still compiles the main and test sources of every such target, iosArm64 included.
    // iosSimulatorArm64 is left out here because Kotlin's allTests, part of `check`, already
    // compiles its sources through its (then disabled) test task.
    targets.withType<KotlinNativeTarget>().matching { it.name != hostTarget && it.name != "iosSimulatorArm64" }.configureEach {
        val target = this
        tasks.matching { it.name == target.name + "Test" }.configureEach { enabled = false }
        tasks.named("check") {
            dependsOn(target.compilations.getByName("main").compileTaskProvider)
            dependsOn(target.compilations.getByName("test").compileTaskProvider)
        }
    }
}

// A JVM target is built and tested but not published yet. Marking its variant unpublishable keeps
// both its publication and its entry in the root module's metadata out, which only the Kotlin
// plugin's internals can do. It must be registered here, before klyph.publish applies
// maven-publish, so that it runs before the Kotlin plugin creates the target's publication.
// Delete this block to publish the JVM artifacts.
@OptIn(InternalKotlinGradlePluginApi::class)
kotlin.targets.matching { it.platformType == KotlinPlatformType.jvm }.configureEach {
    (this as AbstractKotlinTarget).kotlinComponents.filterIsInstance<KotlinVariant>().forEach { it.publishable = false }
}

// With several targets, nativeMain is a shared source set compiled against the commonized
// interop; checking it here catches a declaration the commonizer leaves out.
val configuredTargets: Provider<List<String>> = klyph.configuredTargets
val metadataCompilations = tasks.matching { it.name.startsWith("compile") && it.name.endsWith("KotlinMetadata") }
tasks.named("check") {
    dependsOn(configuredTargets.map { targets -> if (targets.size > 1) metadataCompilations.toList() else emptyList() })
}

// A JVM target beside one native target already shares commonMain, and only its metadata
// compilation resolves that against the common standard library: a call that the JVM and Native
// both have and common lacks compiles for every target. So `check` runs it on every host.
val commonMetadataCompilation = tasks.matching { it.name == "compileCommonMainKotlinMetadata" }
kotlin.targets.matching { it.platformType == KotlinPlatformType.jvm }.configureEach {
    tasks.named("check") { dependsOn(commonMetadataCompilation) }
}
