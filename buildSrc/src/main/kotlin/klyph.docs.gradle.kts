// Convention plugin for the modules in the API reference (klyph, klyph-platform, klyph-physics): Dokka over their
// sources, with @sample bodies taken from the samples module and source links to GitHub. The root
// project applies org.jetbrains.dokka too and aggregates these modules into one site, which
// `./gradlew dokkaGenerate` writes to build/dokka/html. Dokka is not part of `check`.

plugins {
    id("org.jetbrains.dokka")
}

val sampleSources: File = rootDir.resolve("samples/src/commonTest/kotlin")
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
    // Dokka resolves a declaration's @sample references against the samples of its own source set.
    // The samples are in one root, which goes to commonMain, where every declaration with a
    // @sample is.
    dokkaSourceSets.matching { it.name == "commonMain" }.configureEach {
        samples.from(sampleSources)
    }
    // The JVM target is not published (klyph.native), so the reference leaves it out.
    dokkaSourceSets.matching { it.name == "jvmMain" }.configureEach {
        suppress.set(true)
    }
}
