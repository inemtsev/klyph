import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// The coordinates the engine build's klyph.docs asks for in dokkaPlugin; Gradle substitutes this
// project for them because the root settings include this build.
group = "com.eventslooped.klyph.tools"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    // Dokka provides its API and the standard library when it loads the plugin, so none of them
    // goes on the dokkaPlugin classpath.
    compileOnly(libs.dokka.core)
    compileOnly(libs.dokka.base)
    testImplementation(libs.dokka.core)
    testImplementation(libs.dokka.base)
    testImplementation(libs.dokka.test.api)
    testImplementation(libs.dokka.base.test.utils)
    // The Kotlin analysis Dokka runs with, which the test needs to read its sources.
    testRuntimeOnly(libs.dokka.analysis.kotlin.symbols)
    testImplementation(kotlin("test-junit5"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
