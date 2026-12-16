package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class KlyphTargetsTest {
    private val host = KlyphTargets.MACOS_ARM64
    private val choices =
        "Use host, all, or a comma-separated list of host, ios, macosArm64, linuxX64, linuxArm64, mingwX64, iosArm64, iosSimulatorArm64."

    @Test
    fun hostDetection() {
        assertEquals("macosArm64", KlyphTargets.host("Mac OS X", "aarch64"))
        assertEquals("linuxX64", KlyphTargets.host("Linux", "amd64"))
        assertEquals("linuxArm64", KlyphTargets.host("Linux", "aarch64"))
        assertEquals("mingwX64", KlyphTargets.host("Windows 11", "amd64"))
        assertFailsWith<GradleException> { KlyphTargets.host("Mac OS X", "x86_64") }
    }

    @Test
    fun defaultIsTheHost() {
        assertEquals(listOf(host), KlyphTargets.resolve(null, null, listOf("host"), host))
        assertEquals(listOf("linuxArm64"), KlyphTargets.resolve("host", null, listOf("all"), "linuxArm64"))
    }

    @Test
    fun allAsTheWholeValueSelectsEveryTarget() {
        assertEquals(KlyphTargets.all, KlyphTargets.resolve(null, null, listOf("all"), host))
        assertEquals(KlyphTargets.all, KlyphTargets.resolve(" all ", null, listOf("host"), host))
        assertEquals(KlyphTargets.all, KlyphTargets.resolve(null, "all", listOf("host"), host))
    }

    @Test
    fun allLeavesIosOutOffAMac() {
        val desktop = listOf("macosArm64", "linuxX64", "linuxArm64", "mingwX64")
        assertEquals(desktop + listOf("iosArm64", "iosSimulatorArm64"), KlyphTargets.allOn("macosArm64"))
        for (other in listOf("linuxX64", "linuxArm64", "mingwX64")) {
            assertEquals(desktop, KlyphTargets.allOn(other))
            assertEquals(desktop, KlyphTargets.resolve("all", null, listOf("host"), other))
            assertEquals(desktop, KlyphTargets.resolve(null, null, listOf("all"), other))
        }
    }

    @Test
    fun iosTargetNamedOffAMacFails() {
        val failure = assertFailsWith<GradleException> { KlyphTargets.resolve(null, "iosArm64", listOf("host"), "linuxX64") }
        assertEquals(
            "Cannot build iosArm64 on this machine: an iOS target needs macOS, and this host builds linuxX64.",
            failure.message,
        )
        val several = assertFailsWith<GradleException> {
            KlyphTargets.resolve("host,iosSimulatorArm64,iosArm64,iosArm64", null, listOf("host"), "mingwX64")
        }
        assertEquals(
            "Cannot build iosSimulatorArm64, iosArm64 on this machine: an iOS target needs macOS, and this host builds mingwX64.",
            several.message,
        )
    }

    @Test
    fun iosTargetsAreNamedOnAMac() {
        assertEquals(listOf("iosSimulatorArm64"), KlyphTargets.resolve(null, "iosSimulatorArm64", listOf("host"), host))
        assertEquals(
            listOf("macosArm64", "iosArm64", "iosSimulatorArm64"),
            KlyphTargets.resolve("iosSimulatorArm64,host,iosArm64", null, listOf("host"), host),
        )
    }

    @Test
    fun allInsideAListIsUnknown() {
        val fromProperty = assertFailsWith<GradleException> { KlyphTargets.resolve("all,mingwX64", null, listOf("host"), host) }
        assertEquals(
            "Unknown klyph target all. $choices",
            fromProperty.message,
        )
        assertFailsWith<GradleException> { KlyphTargets.resolve(null, null, listOf("all", "host"), host) }
    }

    @Test
    fun bothPropertiesFail() {
        val failure = assertFailsWith<GradleException> { KlyphTargets.resolve("macosArm64", " mingwX64", listOf("host"), host) }
        assertEquals("Set klyph.targets or klyph.target, not both: klyph.targets=macosArm64, klyph.target=mingwX64.", failure.message)
    }

    @Test
    fun unknownTargetFails() {
        val failure = assertFailsWith<GradleException> { KlyphTargets.resolve(null, null, listOf("tvosArm64", "wasm"), host) }
        assertEquals(
            "Unknown klyph target tvosArm64, wasm. $choices",
            failure.message,
        )
    }

    @Test
    fun noTargetFails() {
        val failure = assertFailsWith<GradleException> { KlyphTargets.resolve(" , ", null, listOf("host"), host) }
        assertEquals(
            "No klyph target is selected. $choices",
            failure.message,
        )
        assertFailsWith<GradleException> { KlyphTargets.resolve(null, null, emptyList(), host) }
    }

    @Test
    fun resultIsInCanonicalOrderWithoutRepeats() {
        assertEquals(
            listOf("macosArm64", "linuxX64", "mingwX64"),
            KlyphTargets.resolve("mingwX64, linuxX64,host,macosArm64,mingwX64", null, listOf("all"), host),
        )
        assertEquals(listOf("linuxArm64", "mingwX64"), KlyphTargets.resolve(null, null, listOf("mingwX64", "linuxArm64"), host))
    }

    @Test
    fun propertiesWinOverTheExtension() {
        assertEquals(listOf("mingwX64"), KlyphTargets.resolve(null, "mingwX64", listOf("host"), host))
        assertEquals(listOf("linuxX64"), KlyphTargets.resolve("linuxX64", null, listOf("all"), host))
    }

    @Test
    fun familyOfEachTarget() {
        assertEquals(listOf("OSX", "LINUX", "LINUX", "MINGW", "IOS", "IOS"), KlyphTargets.all.map { KlyphTargets.family(it) })
        assertEquals(listOf("iosArm64", "iosSimulatorArm64"), KlyphTargets.all.filter { KlyphTargets.isIos(it) })
    }

    @Test
    fun anIosAppAddsTheIosTargetsUnlessAPropertyNamesTargets() {
        val withIos = listOf("macosArm64", "iosArm64", "iosSimulatorArm64")
        assertEquals(withIos, KlyphTargets.resolve(null, null, listOf("host"), host, addIos = true))
        assertEquals(withIos, KlyphTargets.resolve(null, null, listOf("host", "iosArm64"), host, addIos = true))
        assertEquals(listOf(host), KlyphTargets.resolve("host", null, listOf("host"), host, addIos = true))
        assertEquals(listOf("iosArm64"), KlyphTargets.resolve(null, "iosArm64", listOf("host"), host, addIos = true))
        assertEquals(KlyphTargets.all, KlyphTargets.resolve("all", null, listOf("host"), host, addIos = true))
        assertEquals(listOf(host), KlyphTargets.resolve(null, null, listOf("host"), host, addIos = false))
    }

    private val bothIos = listOf("iosArm64", "iosSimulatorArm64")

    /** Resolves the extension's [names] with no property set, on [host], with or without the iPhone SDK. */
    private fun resolveIos(names: List<String>, host: String, sdk: Boolean): List<String> =
        KlyphTargets.resolve(null, null, names, host, iosBuildable = { sdk })

    @Test
    fun iosSelectsBothIosTargetsOnAMacWithTheSdk() {
        assertEquals(listOf("macosArm64") + bothIos, resolveIos(listOf("host", "ios"), host, sdk = true))
        assertEquals(bothIos, resolveIos(listOf("ios"), host, sdk = true))
        assertEquals(listOf("macosArm64") + bothIos, KlyphTargets.resolve("host,ios", null, listOf("host"), host, iosBuildable = { true }))
        assertEquals(bothIos, KlyphTargets.resolve(null, "ios", listOf("host"), host, iosBuildable = { true }))
        // Mixed with explicit names, repeats drop out.
        val mixed = resolveIos(listOf("iosArm64", "ios", "linuxX64", "host"), host, sdk = true)
        assertEquals(listOf("macosArm64", "linuxX64") + bothIos, mixed)
    }

    @Test
    fun iosSelectsNothingWithoutTheSdkOrOffAMac() {
        assertEquals(listOf("macosArm64"), resolveIos(listOf("host", "ios"), host, sdk = false))
        for (other in listOf("linuxX64", "linuxArm64", "mingwX64")) {
            // Off a Mac the SDK is never asked about.
            val names = KlyphTargets.resolve(null, null, listOf("host", "ios"), other, iosBuildable = { error("asked") })
            assertEquals(listOf(other), names)
        }
        assertEquals(listOf("linuxX64"), KlyphTargets.resolve("host,ios", null, listOf("host"), "linuxX64"))
    }

    @Test
    fun iosIsAskedAboutOnlyWhenNamed() {
        assertEquals(listOf(host), KlyphTargets.resolve(null, null, listOf("host"), host, iosBuildable = { error("asked") }))
    }

    @Test
    fun iosAloneThatSelectsNothingSaysWhy() {
        for ((machine, sdk) in listOf("linuxX64" to false, host to false)) {
            val failure = assertFailsWith<GradleException> { resolveIos(listOf("ios"), machine, sdk) }
            assertEquals(
                "No klyph target is selected: ios selects iosArm64 and iosSimulatorArm64 only on a Mac with Xcode's iPhone SDK, " +
                    "and this machine builds $machine. Add host, as in host,ios, to build for this machine too.",
                failure.message,
            )
        }
        assertFailsWith<GradleException> { KlyphTargets.resolve(null, "ios", listOf("host"), "mingwX64") }
    }

    @Test
    fun allKeepsItsMeaningAndIosIsANameInAList() {
        assertEquals(KlyphTargets.all, KlyphTargets.resolve("all", null, listOf("host"), host, iosBuildable = { false }))
        assertEquals(KlyphTargets.allOn("linuxX64"), KlyphTargets.resolve("all", null, listOf("host"), "linuxX64"))
        val failure = assertFailsWith<GradleException> { KlyphTargets.resolve("all,ios", null, listOf("host"), host) }
        assertEquals("Unknown klyph target all. $choices", failure.message)
    }

    @Test
    fun onlyAnExplicitSimulatorOrAllRunsTheSimulatorTests() {
        assertEquals(false, KlyphTargets.namesSimulator(null, null, listOf("host", "ios")))
        assertEquals(false, KlyphTargets.namesSimulator(null, null, listOf("host")))
        assertEquals(true, KlyphTargets.namesSimulator("host,iosSimulatorArm64", null, listOf("host")))
        assertEquals(true, KlyphTargets.namesSimulator(null, "iosSimulatorArm64", listOf("host")))
        assertEquals(true, KlyphTargets.namesSimulator("all", null, listOf("host", "ios")))
        assertEquals(true, KlyphTargets.namesSimulator(null, null, listOf("all")))
        assertEquals(false, KlyphTargets.namesSimulator("host,ios", null, listOf("all")))
    }
}
