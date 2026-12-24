// Convention plugin for the published engine modules (klyph, klyph-platform): Maven coordinates,
// the POM, signing and the Central Portal repository, through com.vanniktech.maven.publish.
//
// Credentials are Gradle properties, from ~/.gradle/gradle.properties or ORG_GRADLE_PROJECT_*
// environment variables: mavenCentralUsername and mavenCentralPassword for the upload,
// signingInMemoryKey and signingInMemoryKeyPassword for the signatures. Without
// signingInMemoryKey the publications are not signed, so publishToMavenLocal works in CI; the
// Central Portal rejects unsigned uploads, so a release needs the key.
//
// Maven Central limits how many bytes an organization releases in a month, and wants a javadoc jar
// on every publication. The Dokka HTML is the same for all of a module's publications, so only the
// root one, kotlinMultiplatform, carries it, and each target's jar holds a note saying where it is.

import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinMultiplatform

plugins {
    id("klyph.native")
    id("klyph.docs")
    id("com.vanniktech.maven.publish")
}

// A release carries every target. Publishing a subset would put a root module on the repository
// whose metadata names only some platforms, so any publish task fails before it starts unless
// the build configures what -Pklyph.targets=all selects on this machine. Only a macOS host builds
// every target (Kotlin/Native cannot run the macOS cinterop elsewhere, so other hosts skip
// macosArm64, and `all` leaves the iOS targets out there), so uploads to Maven Central must
// also come from macOS; publishToMavenLocal is allowed anywhere, which is what CI runs.
// The targets come from the klyph plugin, which klyph.native applies; it resolves them once the
// build script has run, so they are read when the task graph is ready.
val configuredTargets: Provider<List<String>> = klyph.configuredTargets
val allTargets: Provider<List<String>> = klyph.allTargets
val projectPath: String = path
val hostTarget: String = klyph.hostTarget.get()
gradle.taskGraph.whenReady {
    val publishTasks = allTasks.filter { it.project.path == projectPath && it.name.startsWith("publish") }
    val configured = configuredTargets.get()
    val missingTargets = allTargets.get() - configured.toSet()
    if (publishTasks.isNotEmpty() && missingTargets.isNotEmpty()) {
        throw GradleException(
            "Publishing $projectPath needs every target; run with -Pklyph.targets=all " +
                "(configured: ${configured.joinToString()}; missing: ${missingTargets.joinToString()}).",
        )
    }
    if (hostTarget != "macosArm64" && publishTasks.any { it.name.contains("MavenCentral") }) {
        throw GradleException(
            "Publishing $projectPath to Maven Central needs a macOS host, the only one that builds every target (this host builds $hostTarget).",
        )
    }
}

val signingKeyPresent: Boolean = !providers.gradleProperty("signingInMemoryKey").orNull.isNullOrBlank()

mavenPublishing {
    // The plugin's javadoc jar option applies to every publication alike, so the jars are added
    // below instead.
    configure(KotlinMultiplatform(javadocJar = JavadocJar.None()))
    publishToMavenCentral()
    if (signingKeyPresent) signAllPublications()

    coordinates(project.group.toString(), project.name, project.version.toString())

    pom {
        name.set(project.name)
        description.set(providers.provider { project.description })
        inceptionYear.set("2026")
        url.set("https://github.com/inemtsev/klyph")
        licenses {
            license {
                name.set("The Apache License, Version 2.0")
                url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("inemtsev")
                name.set("Ilya Nemtsev")
                url.set("https://github.com/inemtsev")
            }
        }
        scm {
            url.set("https://github.com/inemtsev/klyph")
            connection.set("scm:git:https://github.com/inemtsev/klyph.git")
            developerConnection.set("scm:git:ssh://git@github.com/inemtsev/klyph.git")
        }
    }
}

val javadocNote: File = rootDir.resolve("config/javadoc-jar/README.md")

publishing.publications.withType<MavenPublication>().configureEach {
    val publicationName = name
    // One jar task and file name per publication, as the plugin does itself, so that no two
    // publications sign or upload the same file.
    val javadocJar = tasks.register<Jar>("${publicationName}JavadocJar") {
        archiveBaseName = "${project.name}-$publicationName"
        archiveClassifier = "javadoc"
        if (publicationName == "kotlinMultiplatform") {
            from(tasks.named("dokkaGeneratePublicationHtml"))
        } else {
            from(javadocNote)
        }
    }
    artifact(javadocJar)
}
