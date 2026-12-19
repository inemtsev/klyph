package com.eventslooped.klyph.gradle

import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/**
 * Whether this machine builds iOS apps: [Available] with the version of the installed iPhone
 * SDK, or [Unavailable] with the sentence every iOS task stops with. Off a Mac it is
 * unavailable without asking any Apple tool.
 */
internal sealed interface IosSupport {
    class Available(val sdkVersion: String) : IosSupport {
        override fun toString(): String = "Available(iPhone SDK $sdkVersion)"
    }

    class Unavailable(val reason: String) : IosSupport {
        override fun toString(): String = "Unavailable($reason)"
    }

    companion object {
        /** The command whose output is the iPhone SDK's version, and whose failure means there is none. */
        val SDK_VERSION_COMMAND: List<String> = listOf("xcrun", "--sdk", "iphoneos", "--show-sdk-version")

        /** The stop on a Mac without the iPhone SDK. */
        val NO_SDK_STOP: String = IosSetup.noXcode(SDK_VERSION_COMMAND.joinToString(" "))

        /**
         * Returns the support of a machine whose own target is [host] and whose
         * [SDK_VERSION_COMMAND] printed [sdkVersion], `null` when it failed or was not run.
         */
        fun of(host: String, sdkVersion: String?): IosSupport = when {
            host != KlyphTargets.MACOS_ARM64 -> Unavailable(IosSetup.notAMac(host))
            sdkVersion == null -> Unavailable(NO_SDK_STOP)
            else -> Available(sdkVersion)
        }

        /** Returns the SDK version in the output of [SDK_VERSION_COMMAND], or `null` when it holds none. */
        fun parseSdkVersion(output: String): String? = output.trim().takeIf { Regex("\\d+(\\.\\d+)*").matches(it) }
    }
}

/**
 * Runs [IosSupport.SDK_VERSION_COMMAND] as a configuration input, so the configuration cache is
 * dropped when Xcode is installed, removed or updated. Returns the SDK version, or nothing when
 * the command fails. The plugin asks only on macOS, once per build.
 */
internal abstract class IosSdkVersionSource @Inject constructor(
    private val exec: ExecOperations,
) : ValueSource<String, ValueSourceParameters.None> {
    override fun obtain(): String? {
        val output = ByteArrayOutputStream()
        return try {
            val result = exec.exec {
                commandLine(IosSupport.SDK_VERSION_COMMAND)
                standardOutput = output
                errorOutput = ByteArrayOutputStream()
                isIgnoreExitValue = true
            }
            if (result.exitValue == 0) IosSupport.parseSdkVersion(output.toString(Charsets.UTF_8)) else null
        } catch (_: RuntimeException) {
            // No xcrun at all, so no iPhone SDK either.
            null
        }
    }
}
