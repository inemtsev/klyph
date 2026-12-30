// Convention plugin for the modules in the API reference (klyph, klyph-platform, klyph-physics): Dokka over their
// sources, with @sample bodies taken from the samples module and source links to GitHub. The root
// project applies org.jetbrains.dokka too and aggregates these modules into one site, which
// `./gradlew dokkaGenerate` writes to build/dokka/html. Dokka is not part of `check`.

plugins {
    id("org.jetbrains.dokka")
}

val commonSampleSources: File = rootDir.resolve("samples/src/commonTest/kotlin")
val nativeSampleSources: File = rootDir.resolve("samples/src/nativeTest/kotlin")
val repositoryPath: String = projectDir.relativeTo(rootDir).invariantSeparatorsPath

dokka {
    dokkaSourceSets.configureEach {
        // Module documentation; Dokka takes the "# Module <name>" section matching this module
        // from each file. The site's landing page, docs/index.md, is the root project's include.
        includes.from(rootDir.resolve("docs/klyph.md"), rootDir.resolve("docs/klyph-platform.md"), rootDir.resolve("docs/klyph-physics.md"))
        sourceLink {
            localDirectory.set(projectDir.resolve("src"))
            remoteUrl("https://github.com/inemtsev/klyph/tree/main/$repositoryPath/src")
            remoteLineSuffix.set("#L")
        }
    }
    // Dokka resolves a declaration's @sample references against the samples of its own source set,
    // and a sample root may belong to one source set only, so the samples module mirrors them. In a
    // module without a nativeMain folder, such as klyph, whose code is all in commonMain while its
    // samples are in nativeTest, both roots belong to commonMain.
    val hasNativeMain = projectDir.resolve("src/nativeMain").isDirectory
    dokkaSourceSets.matching { it.name == "commonMain" }.configureEach {
        samples.from(commonSampleSources)
        if (!hasNativeMain) samples.from(nativeSampleSources)
    }
    dokkaSourceSets.matching { it.name == "nativeMain" }.configureEach {
        if (hasNativeMain) samples.from(nativeSampleSources)
    }
    // The JVM target is not published (klyph.native), so the reference leaves it out.
    dokkaSourceSets.matching { it.name == "jvmMain" }.configureEach {
        suppress.set(true)
    }
}
