plugins {
    id("klyph.native")
    id("klyph.publish")
}

description = "A 2D game engine in pure Kotlin/Native on SDL3 and SDL_GPU."

kotlin {
    explicitApi()

    // The whole engine is in commonMain, which also builds for the JVM.
    klyphJvm()

    sourceSets {
        // The engine is the one caller of the platform plumbing; games never opt in.
        all {
            languageSettings.optIn("klyph.platform.KlyphPlatformApi")
        }
        commonMain.dependencies {
            api(project(":klyph-platform"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// The JVM target has no platform code yet: klyph-platform's JVM actuals call jniNotYet(). The tests
// that reach one are left out of the JVM run and still run on Kotlin/Native. Take each out of this
// list when its function is implemented.
tasks.named<Test>("jvmTest") {
    filter {
        // Files.basePath, the folder next to the program that Assets and Storage read under. Every
        // test in these classes reaches it, through the class's own fixtures.
        excludeTestsMatching("klyph.app.AssetsTest")
        excludeTestsMatching("klyph.app.AtlasTest")
        excludeTestsMatching("klyph.app.StorageTest")
        excludeTestsMatching("klyph.tiles.TiledLoaderTest")
        // Vorbis decoding.
        excludeTestsMatching("klyph.audio.MusicTrackTest.fromOggKeepsItsOwnCopyOfTheBytes")
        excludeTestsMatching("klyph.audio.MusicTrackTest.fromOggReadsTheFormatAndLength")
        excludeTestsMatching("klyph.audio.MusicTrackTest.fromOggRejectsDataThatIsNotOggVorbis")
        excludeTestsMatching("klyph.audio.MusicTrackTest.oggStreamReadsTheSameFramesAsVorbisStream")
        excludeTestsMatching("klyph.audio.MusicTrackTest.oggTrackPlaysThroughTheRendererAndItsStreamIsClosedAtTheEnd")
        // WAV decoding.
        excludeTestsMatching("klyph.audio.SoundTest.decodedWavPlaysThroughTheRenderer")
        // The scancode the keyboard layout gives a key code.
        excludeTestsMatching("klyph.input.InputTest.keyCodeAxisCombinesTwoKeysByLabel")
        excludeTestsMatching("klyph.input.InputTest.keyCodeQueriesGoThroughTheScancode")
    }
}

// HLSL in src/shaders is compiled by SDL_shadercross into a checked-in Kotlin file. The task is
// skipped, with a warning, when the tool is not installed, and the checked-in file is used as is.
val shadercrossPath: String = providers.gradleProperty("klyph.shadercross")
    .getOrElse(System.getProperty("user.home") + "/.local/shadercross/bin/shadercross")

val compileShaders = tasks.register<CompileShadersTask>("compileShaders") {
    description = "Compiles src/shaders/*.hlsl with SDL_shadercross into generated Kotlin."
    group = "build"
    sources.from(fileTree("src/shaders") { include("*.hlsl") })
    tool.set(shadercrossPath)
    packageName.set("klyph.render.generated")
    output.set(file("src/commonMain/kotlin/klyph/render/generated/Shaders.kt"))
    workDir.set(layout.buildDirectory.dir("shaders"))
    // Plain locals only: the configuration cache cannot serialize references to the build script.
    val toolFile = file(shadercrossPath)
    val toolPath = shadercrossPath
    onlyIf("SDL_shadercross is installed at $toolPath") { task ->
        toolFile.canExecute().also { present ->
            if (!present) task.logger.warn("Skipping compileShaders: no shadercross at $toolPath; using the checked-in Shaders.kt.")
        }
    }
}

// Everything that reads src/commonMain runs after the shaders are generated into it: the Kotlin
// compilations of every target, the shared metadata compilation, the published sources jars and
// Dokka (which otherwise fails Gradle's dependency validation when `check` and `dokkaGenerate`
// run in one invocation).
tasks.matching {
    it.name.startsWith("compileKotlin") || it.name.endsWith("KotlinMetadata") ||
        it.name == "sourcesJar" || it.name.endsWith("SourcesJar") || it.name.startsWith("dokkaGenerate")
}.configureEach {
    dependsOn(compileShaders)
}
