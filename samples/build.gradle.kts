plugins {
    id("klyph.native")
}

kotlin {
    sourceSets {
        // commonTest holds the samples of the declarations in an engine module's commonMain,
        // which Dokka wants in a root of their own (klyph.docs).
        commonTest.dependencies {
            implementation(project(":klyph-platform"))
            implementation(kotlin("test"))
        }
        nativeTest.dependencies {
            implementation(project(":klyph"))
            implementation(project(":klyph-physics"))
        }
    }
}

// The guide's Kotlin snippets are copies of functions in src/nativeTest/kotlin/samples/guide/,
// which compile with the samples; this check fails when a page and its source drift apart.
val checkGuideSnippets = tasks.register<CheckGuideSnippetsTask>("checkGuideSnippets") {
    description = "Checks that the Kotlin snippets of the guide pages in docs/ match their sources."
    pages.from(rootProject.layout.projectDirectory.dir("docs").asFileTree.matching { include("*.md") })
    sources.from(layout.projectDirectory.dir("src/nativeTest/kotlin/samples/guide").asFileTree)
    rootDirectory.set(rootProject.layout.projectDirectory)
}

tasks.named("check") { dependsOn(checkGuideSnippets) }
