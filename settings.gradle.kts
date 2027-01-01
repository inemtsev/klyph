pluginManagement {
    // The klyph Gradle plugin, which the executables (sandbox, games/shooter, games/squish,
    // games/roller, games/physics, games/topple, games/flipper, benchmarks) apply as
    // plugins { id("com.eventslooped.klyph") }, the same way a
    // game outside the repository does.
    includeBuild("klyph-gradle-plugin")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

// klyph's own detekt rules (tools/detekt-rules), which klyph.lint adds to detektPlugins by their
// coordinates; including the build substitutes its jar for them.
includeBuild("tools/detekt-rules")

// klyph's own Dokka plugin (tools/dokka-plugin), which klyph.docs adds to dokkaPlugin by its
// coordinates, substituted in the same way.
includeBuild("tools/dokka-plugin")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "klyph"

include(":klyph-platform")
include(":klyph")
include(":klyph-physics")
include(":sandbox")
include(":games:shooter")
include(":games:squish")
include(":games:roller")
include(":games:physics")
include(":games:topple")
include(":games:flipper")
include(":benchmarks")
include(":samples")
