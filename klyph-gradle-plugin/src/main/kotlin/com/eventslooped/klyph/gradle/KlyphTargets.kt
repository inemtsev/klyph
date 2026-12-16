package com.eventslooped.klyph.gradle

import org.gradle.api.GradleException

/**
 * The Kotlin/Native targets klyph builds for, and how a build picks among them. The engine build
 * and every game read these rules through [KlyphExtension], so they and their error texts live
 * here once.
 */
internal object KlyphTargets {
    const val MACOS_ARM64 = "macosArm64"
    const val LINUX_X64 = "linuxX64"
    const val LINUX_ARM64 = "linuxArm64"
    const val MINGW_X64 = "mingwX64"
    const val IOS_ARM64 = "iosArm64"
    const val IOS_SIMULATOR_ARM64 = "iosSimulatorArm64"

    /** Every target, in the order a build configures them. */
    val all: List<String> = listOf(MACOS_ARM64, LINUX_X64, LINUX_ARM64, MINGW_X64, IOS_ARM64, IOS_SIMULATOR_ARM64)

    /**
     * Returns the targets `all` selects on a machine whose own target is [host]: every target on
     * macOS, and every target but the iOS ones elsewhere, because Kotlin/Native builds iOS only
     * on a Mac.
     */
    fun allOn(host: String): List<String> = if (host == MACOS_ARM64) all else all.filterNot { isIos(it) }

    /** Returns the target of the machine running the build, from `os.name` and `os.arch`. */
    fun host(osName: String, osArch: String): String = when {
        osName == "Mac OS X" && osArch == "aarch64" -> MACOS_ARM64
        osName == "Linux" && osArch == "aarch64" -> LINUX_ARM64
        osName == "Linux" -> LINUX_X64
        osName.startsWith("Windows") -> MINGW_X64
        else -> throw GradleException("Unsupported host: $osName $osArch.")
    }

    /** Returns the Kotlin/Native family name of [target]: `OSX`, `LINUX`, `MINGW` or `IOS`. */
    fun family(target: String): String = when (target) {
        MACOS_ARM64 -> "OSX"
        LINUX_X64, LINUX_ARM64 -> "LINUX"
        MINGW_X64 -> "MINGW"
        IOS_ARM64, IOS_SIMULATOR_ARM64 -> "IOS"
        else -> throw GradleException("Unknown klyph target $target.")
    }

    /**
     * Returns whether [target] is an iOS target: one that builds only on macOS and links SDL3 as
     * a framework out of `SDL3.xcframework`, not as a library from an install folder.
     */
    fun isIos(target: String): Boolean = family(target) == "IOS"

    /**
     * Returns the targets to configure, in the order of [all] with repeats dropped.
     *
     * The Gradle property `klyph.targets` (comma-separated) wins, then `klyph.target`, then the
     * extension's list. `host` names the host's own target. `all` selects [allOn] the host, so the
     * iOS targets only on macOS, and only as the whole value: inside a list it is an unknown name.
     * Naming an iOS target on another host fails. With [addIos] and neither property set, the
     * iOS targets are added to the extension's list.
     *
     * @throws GradleException if both properties are set, a name is unknown, nothing is named, or
     * an iOS target is named on a host that is not macOS.
     */
    fun resolve(
        targetsProperty: String?,
        targetProperty: String?,
        extension: List<String>,
        host: String,
        addIos: Boolean = false,
    ): List<String> {
        val names = selected(targetsProperty, targetProperty, extension, host)
        val ios = if (addIos && targetsProperty == null && targetProperty == null) listOf(IOS_ARM64, IOS_SIMULATOR_ARM64) else emptyList()
        return all.filter { it in names || it in ios }
    }

    /** Returns the targets the properties or the extension name, as [resolve] describes, before the iOS targets of an app. */
    private fun selected(targetsProperty: String?, targetProperty: String?, extension: List<String>, host: String): List<String> {
        val list = targetsProperty?.trim()
        val single = targetProperty?.trim()
        if (list != null && single != null) {
            throw GradleException("Set klyph.targets or klyph.target, not both: klyph.targets=$list, klyph.target=$single.")
        }
        val value = list ?: single
        val entries = (value?.split(',') ?: extension).map { it.trim() }.filter { it.isNotEmpty() }
        val names = when {
            value == "all" -> allOn(host)
            value == null && entries == listOf("all") -> allOn(host)
            else -> entries.map { if (it == "host") host else it }
        }
        val unknown = names.filter { it !in all }
        if (unknown.isNotEmpty()) {
            throw GradleException(
                "Unknown klyph target ${unknown.joinToString()}. Use host, all, or a comma-separated list of ${all.joinToString()}.",
            )
        }
        if (names.isEmpty()) throw GradleException("No klyph target is selected. Use host, all, or a comma-separated list of ${all.joinToString()}.")
        val unbuildable = names.filter { it !in allOn(host) }.distinct()
        if (unbuildable.isNotEmpty()) {
            throw GradleException(
                "Cannot build ${unbuildable.joinToString()} on this machine: an iOS target needs macOS, and this host builds $host.",
            )
        }
        return names
    }
}
