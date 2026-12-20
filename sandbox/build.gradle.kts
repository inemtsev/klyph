// `run` opens the sandbox window from the debug build; KLYPH_FRAMES, KLYPH_VALIDATION and
// KLYPH_OVERLAY come from the shell or from -Pklyph.frames, -Pklyph.validation, -Pklyph.overlay.
plugins {
    id("com.eventslooped.klyph")
    id("klyph.lint")
}

klyph {
    entryPoint = "klyph.sandbox.main"
    ios {
        // One bundle id per game under a prefix. An id belongs to the first team that signs it,
        // so sign with your own team under your own prefix: klyph.ios.bundleIdPrefix=com.example
        // in ~/.gradle/gradle.properties.
        bundleId = providers.gradleProperty("klyph.ios.bundleIdPrefix").orElse("com.eventslooped.klyph").map { "$it.sandbox" }
        displayName = "klyph sandbox"
        // Turns with the phone, so the safe area outline can be checked upright and in both landscapes.
        orientation = any
    }
}

kotlin {
    sourceSets.nativeMain.dependencies {
        implementation(project(":klyph"))
    }
    // Drives the platform plumbing directly, as the engine does; games never opt in.
    sourceSets.all {
        languageSettings.optIn("klyph.platform.KlyphPlatformApi")
    }
}
