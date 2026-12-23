// Rooftop Roller. `run` plays it from the debug build and `distribute` zips the release build with
// assets/ and SDL3; KLYPH_AUTOPILOT, KLYPH_FRAMES, KLYPH_SECONDS and KLYPH_VALIDATION come from
// the shell or from -Pklyph.autopilot, -Pklyph.frames and so on.
plugins {
    id("com.eventslooped.klyph")
    id("klyph.lint")
}

klyph {
    entryPoint = "klyph.roller.main"
    ios {
        // One bundle id per game under a prefix. An id belongs to the first team that signs it,
        // so sign with your own team under your own prefix: klyph.ios.bundleIdPrefix=com.example
        // in ~/.gradle/gradle.properties.
        bundleId = providers.gradleProperty("klyph.ios.bundleIdPrefix").orElse("com.eventslooped.klyph").map { "$it.roller" }
        displayName = "Rooftop Roller"
        icon = layout.projectDirectory.file("icon.png")
        // A side-scroller is played across the screen.
        orientation = landscape
    }
}

kotlin {
    sourceSets.nativeMain.dependencies {
        implementation(project(":klyph"))
    }
}
