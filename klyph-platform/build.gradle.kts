import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.konan.target.Family

plugins {
    id("klyph.native")
    id("klyph.publish")
}

description = "The SDL3, stb_image, stb_image_write and stb_vorbis bindings and the thin Kotlin API over them that the klyph engine is built on."

kotlin {
    explicitApi()

    // For one internal type, MappedMemory: an expect class that nativeMain actualizes with a pointer and
    // jvmMain with a FloatArray, so that MappedFloats' stores stay as fast as with a pointer.
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    // commonMain, the part of the module that needs no interop, also builds for the JVM, which
    // Android will run on. Not published yet (klyph.native).
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            // jvmTarget sets only the bytecode version; this also hides newer JDK API.
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }

    targets.withType<KotlinNativeTarget>().configureEach {
        val target = this
        compilations.getByName("main") {
            cinterops.create("sdl3") {
                definitionFile.set(file("src/nativeInterop/cinterop/sdl3.def"))
                packageName("sdl3")
                // The SDL3 the klyph plugin found (klyph.native applies it): an include folder
                // for a desktop target, and for an iOS target the folder of its SDL3.framework,
                // whose headers the compiler finds as <SDL3/...> through -F.
                if (target.konanTarget.family == Family.IOS) {
                    compilerOpts("-F" + klyph.sdl3FrameworkDirOf(target.name).get().asFile)
                } else {
                    includeDirs(klyph.sdl3IncludeDir)
                }
            }
            // stb_image and stb_image_write, vendored; their implementations are compiled into the interop stubs.
            cinterops.create("stb") {
                definitionFile.set(file("src/nativeInterop/cinterop/stb.def"))
                packageName("stb")
                includeDirs("src/nativeInterop/c/stb")
            }
            // stb_vorbis, vendored and compiled into the interop stubs the same way.
            cinterops.create("vorbis") {
                definitionFile.set(file("src/nativeInterop/cinterop/vorbis.def"))
                packageName("vorbis")
                includeDirs("src/nativeInterop/c/stb")
            }
        }
    }

    sourceSets {
        all {
            // The module defines the platform plumbing and calls it everywhere.
            languageSettings.optIn("klyph.platform.KlyphPlatformApi")
        }
        // The common and JVM source sets have no cinterop, so naming its marker there warns.
        matching { !it.name.startsWith("common") && !it.name.startsWith("jvm") }.configureEach {
            languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// This is the one module that is allowed to touch native interop.
tasks.named("checkNoInteropImports") {
    enabled = false
}
