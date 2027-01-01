// Standalone build for klyph's own Dokka plugin, which keeps the members Kotlin's own types hand
// down out of the API reference. The engine build includes it with includeBuild("tools/dokka-plugin")
// and klyph.docs adds it to dokkaPlugin; it also builds on its own:
// ./gradlew -p tools/dokka-plugin check
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    // The engine build's version catalog, which the root build reads by itself.
    versionCatalogs {
        create("libs") {
            from(files("../../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "dokka-plugin"
