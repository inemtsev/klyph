import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.io.File
import java.io.Serializable

/**
 * The Android NDK the engine's C is compiled with, as [AndroidNdkLocator] found it: its folder,
 * version and clang, or, with no usable NDK, [problem], why there is none.
 */
class AndroidNdk private constructor(
    val directory: String?,
    val revision: String?,
    val clang: String?,
    val problem: String?,
) : Serializable {
    override fun equals(other: Any?): Boolean = other is AndroidNdk && other.directory == directory &&
        other.revision == revision && other.clang == clang && other.problem == problem

    override fun hashCode(): Int = listOf(directory, revision, clang, problem).hashCode()

    override fun toString(): String = if (problem == null) "AndroidNdk($directory, $revision)" else "AndroidNdk($problem)"

    companion object {
        fun found(directory: String, revision: String, clang: String): AndroidNdk = AndroidNdk(directory, revision, clang, null)

        fun missing(problem: String): AndroidNdk = AndroidNdk(null, null, null, problem)

        private const val serialVersionUID = 1L
    }
}

/** What says where an NDK may be: the `klyph.android.ndk` property and the environment. */
class AndroidNdkSettings(
    val property: String? = null,
    val ndkHome: String? = null,
    val ndkRoot: String? = null,
    val androidHome: String? = null,
    val androidSdkRoot: String? = null,
    val localAppData: String? = null,
    val userHome: String,
    val osName: String,
    val rootDirectory: File,
)

/**
 * Finds the Android NDK. Order: the `klyph.android.ndk` Gradle property, `ANDROID_NDK_HOME`,
 * `ANDROID_NDK_ROOT`, then the highest version under `ndk/` of the SDK folders `ANDROID_HOME`,
 * `ANDROID_SDK_ROOT` and the system's usual one. A set property is the only candidate, so a wrong
 * one is reported rather than replaced by another NDK; anything else unusable is passed over.
 */
object AndroidNdkLocator {
    /** The oldest NDK release the engine builds with. */
    const val MINIMUM_MAJOR: Int = 27

    fun locate(settings: AndroidNdkSettings): AndroidNdk {
        val property = settings.property?.trim().orEmpty()
        if (property.isNotEmpty()) {
            val given = File(property).takeIf { it.isAbsolute } ?: File(settings.rootDirectory, property)
            return usable(given, settings.osName, "-Pklyph.android.ndk=$property")
        }
        val passedOver = mutableListOf<String>()
        for ((name, path) in listOf("ANDROID_NDK_HOME" to settings.ndkHome, "ANDROID_NDK_ROOT" to settings.ndkRoot)) {
            if (path.isNullOrBlank()) continue
            val ndk = usable(File(path), settings.osName, "$name=$path")
            if (ndk.problem == null) return ndk
            passedOver += ndk.problem
        }
        for (sdk in sdkFolders(settings)) {
            val newestFirst = File(sdk, "ndk").listFiles().orEmpty()
                .mapNotNull { folder -> revisionOf(folder)?.let { folder to it } }
                .sortedWith { first, second -> compareRevisions(second.second, first.second) }
            for ((folder, _) in newestFirst) {
                val ndk = usable(folder, settings.osName, folder.path)
                if (ndk.problem == null) return ndk
                passedOver += ndk.problem
            }
        }
        val searched = "no NDK in ANDROID_NDK_HOME, ANDROID_NDK_ROOT or the ndk folder of an Android SDK"
        return AndroidNdk.missing(passedOver.firstOrNull()?.let { "$searched is usable: $it" } ?: searched)
    }

    /** Returns the SDK folders to look in: the two variables, then the system's usual folder. */
    fun sdkFolders(settings: AndroidNdkSettings): List<File> {
        val usual = when {
            settings.osName.startsWith("Mac") -> "${settings.userHome}/Library/Android/sdk"
            settings.osName.startsWith("Windows") -> settings.localAppData?.takeIf { it.isNotBlank() }?.let { "$it/Android/Sdk" }
            else -> "${settings.userHome}/Android/Sdk"
        }
        return listOfNotNull(settings.androidHome, settings.androidSdkRoot, usual).filter { it.isNotBlank() }.distinct().map(::File)
    }

    /** Returns `Pkg.Revision` from the text of an NDK's `source.properties`, such as `27.0.12077973`, or `null`. */
    fun revision(sourceProperties: String): String? = sourceProperties.lineSequence()
        .map { it.split('=', limit = 2) }
        .firstOrNull { it.size == 2 && it[0].trim() == "Pkg.Revision" }
        ?.get(1)?.trim()?.takeIf { it.substringBefore('.').toIntOrNull() != null }

    private fun revisionOf(ndk: File): String? =
        File(ndk, "source.properties").takeIf { it.isFile }?.let { revision(it.readText()) }

    /** Compares two revisions number by number; a suffix such as `-beta1` is ignored. */
    private fun compareRevisions(first: String, second: String): Int {
        fun numbers(revision: String) = revision.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = numbers(first)
        val b = numbers(second)
        return (0 until maxOf(a.size, b.size)).map { a.getOrElse(it) { 0 }.compareTo(b.getOrElse(it) { 0 }) }
            .firstOrNull { it != 0 } ?: 0
    }

    private fun usable(directory: File, osName: String, source: String): AndroidNdk {
        val revision = revisionOf(directory)
            ?: return AndroidNdk.missing("$source is not an Android NDK: it has no source.properties with Pkg.Revision")
        if (revision.substringBefore('.').toInt() < MINIMUM_MAJOR) {
            return AndroidNdk.missing("$source is NDK $revision, older than r$MINIMUM_MAJOR")
        }
        // The one folder under prebuilt/ is named after the machine the NDK was made for. Sorted, so
        // that an NDK with more than one gives the same compiler on every file system.
        val name = if (osName.startsWith("Windows")) "bin/clang.exe" else "bin/clang"
        val clang = File(directory, "toolchains/llvm/prebuilt").listFiles().orEmpty().sortedBy { it.name }
            .map { File(it, name) }.firstOrNull { it.isFile }
            ?: return AndroidNdk.missing("$source has no $name under toolchains/llvm/prebuilt")
        return AndroidNdk.found(directory.path, revision, clang.path)
    }
}

/** Runs [AndroidNdkLocator.locate] as a configuration input, so the configuration cache is dropped when its answer changes. */
abstract class AndroidNdkSource : ValueSource<AndroidNdk, AndroidNdkSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val property: Property<String>
        val ndkHome: Property<String>
        val ndkRoot: Property<String>
        val androidHome: Property<String>
        val androidSdkRoot: Property<String>
        val localAppData: Property<String>
        val userHome: Property<String>
        val osName: Property<String>
        val rootDirectory: Property<String>
    }

    override fun obtain(): AndroidNdk = with(parameters) {
        AndroidNdkLocator.locate(
            AndroidNdkSettings(
                property = property.orNull,
                ndkHome = ndkHome.orNull,
                ndkRoot = ndkRoot.orNull,
                androidHome = androidHome.orNull,
                androidSdkRoot = androidSdkRoot.orNull,
                localAppData = localAppData.orNull,
                userHome = userHome.get(),
                osName = osName.get(),
                rootDirectory = File(rootDirectory.get()),
            ),
        )
    }
}

/** Returns the Android NDK of this machine for this build. */
fun Project.androidNdk(): AndroidNdk = providers.of(AndroidNdkSource::class.java) {
    parameters.property.set(providers.gradleProperty("klyph.android.ndk"))
    parameters.ndkHome.set(providers.environmentVariable("ANDROID_NDK_HOME"))
    parameters.ndkRoot.set(providers.environmentVariable("ANDROID_NDK_ROOT"))
    parameters.androidHome.set(providers.environmentVariable("ANDROID_HOME"))
    parameters.androidSdkRoot.set(providers.environmentVariable("ANDROID_SDK_ROOT"))
    parameters.localAppData.set(providers.environmentVariable("LOCALAPPDATA"))
    parameters.userHome.set(providers.systemProperty("user.home"))
    parameters.osName.set(providers.systemProperty("os.name"))
    parameters.rootDirectory.set(layout.settingsDirectory.asFile.path)
}.get()

/** Returns the one warning a build without an NDK prints, or `null` when [AndroidNdk] was found. */
fun AndroidNdk.skipWarning(): String? = problem?.let {
    "klyph: skipping the Android builds of libklyphjni.so: $it. Install NDK r${AndroidNdkLocator.MINIMUM_MAJOR} or newer with " +
        "sdkmanager \"ndk;27.0.12077973\", or pass -Pklyph.android.ndk=<NDK folder>."
}
