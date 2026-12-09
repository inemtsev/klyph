package com.eventslooped.klyph.gradle

import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class KlyphExtensionTest {
    private val extension: KlyphExtension = ProjectBuilder.builder().build().extensions.create("klyph", KlyphExtension::class.java)

    @Test
    fun frameworkFolderOfAnotherTargetFails() {
        for (target in listOf("macosArm64", "linuxX64", "linuxArm64", "mingwX64", "iosX64", "host", "")) {
            val failure = assertFailsWith<IllegalArgumentException> { extension.sdl3FrameworkDirOf(target) }
            assertEquals(
                "Target $target has no SDL3 framework folder: only iosArm64 and iosSimulatorArm64 link SDL3 as a framework.",
                failure.message,
            )
        }
    }

    @Test
    fun frameworkFolderIsTheTargetsFolderOfTheXcframework() {
        val phone = extension.sdl3FrameworkDirOf("iosArm64")
        val simulator = extension.sdl3FrameworkDirOf("iosSimulatorArm64")
        // Nothing is located until the plugin has run, as with sdl3IncludeDir.
        assertFalse(phone.isPresent)
        val xcframework = File("/sdl/SDL3.xcframework").absoluteFile
        extension.locatedSdl3Xcframework = xcframework
        assertEquals(File(xcframework, "ios-arm64"), phone.get().asFile)
        assertEquals(File(xcframework, "ios-arm64_x86_64-simulator"), simulator.get().asFile)
    }
}
