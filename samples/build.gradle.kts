plugins {
    id("klyph.native")
}

kotlin {
    // The samples also run on the JVM, which the engine modules build their commonMain for.
    klyphJvm()

    sourceSets {
        commonTest.dependencies {
            implementation(project(":klyph"))
            implementation(project(":klyph-physics"))
            implementation(project(":klyph-platform"))
            implementation(kotlin("test"))
        }
    }
}

// The guide's Kotlin snippets are copies of functions in src/commonTest/kotlin/samples/guide/,
// which compile with the samples; this check fails when a page and its source drift apart.
val checkGuideSnippets = tasks.register<CheckGuideSnippetsTask>("checkGuideSnippets") {
    description = "Checks that the Kotlin snippets of the guide pages in docs/ match their sources."
    pages.from(rootProject.layout.projectDirectory.dir("docs").asFileTree.matching { include("*.md") })
    sources.from(layout.projectDirectory.dir("src/commonTest/kotlin/samples/guide").asFileTree)
    rootDirectory.set(rootProject.layout.projectDirectory)
}

tasks.named("check") { dependsOn(checkGuideSnippets) }

// The JVM target has only part of its platform code: the rest of klyph-platform's JVM actuals call
// jniNotYet(). The samples that reach one of those are left out of the JVM run and still run on
// Kotlin/Native. Take each out of this list when its function is implemented.
tasks.named<Test>("jvmTest") {
    filter {
        // Vorbis decoding.
        excludeTestsMatching("samples.audio.MusicTracks.fromOggOrNull")
        excludeTestsMatching("samples.platform.Audio.openOrNull")
    }
}

// The samples that reach klyph-platform's native library, which is not built everywhere (buildSrc's Jni.kt).
klyphJniTests(
    // Files.basePath, the folder next to the program that Storage reads under.
    "samples.app.Storages",
    // Image decoding.
    "samples.platform.Images.decodeOrNull",
    // Sdl.environmentVariable, which AppConfig.fromEnvironment reads.
    "samples.app.AppConfigs.fromEnvironment",
)
