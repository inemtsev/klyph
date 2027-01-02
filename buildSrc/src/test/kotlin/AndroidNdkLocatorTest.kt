import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AndroidNdkLocatorTest {
    private val root: File = createTempDirectory("klyph-ndk").toFile()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** Makes a folder that looks like an NDK of [revision] to the locator. */
    private fun ndk(path: String, revision: String, clang: String = "bin/clang"): File {
        val directory = File(root, path)
        File(directory, "source.properties").apply { parentFile.mkdirs() }
            .writeText("Pkg.Desc = Android NDK\nPkg.Revision = $revision\n")
        File(directory, "toolchains/llvm/prebuilt/some-host/$clang").apply { parentFile.mkdirs() }.writeText("")
        return directory
    }

    private fun settings(
        property: String? = null,
        ndkHome: String? = null,
        ndkRoot: String? = null,
        androidHome: String? = null,
        androidSdkRoot: String? = null,
        osName: String = "Mac OS X",
        localAppData: String? = null,
    ) = AndroidNdkSettings(
        property = property,
        ndkHome = ndkHome,
        ndkRoot = ndkRoot,
        androidHome = androidHome,
        androidSdkRoot = androidSdkRoot,
        localAppData = localAppData,
        userHome = File(root, "home").path,
        osName = osName,
        rootDirectory = root,
    )

    @Test
    fun readsTheRevision() {
        assertEquals("30.0.16248370", AndroidNdkLocator.revision("Pkg.Desc = Android NDK\nPkg.Revision = 30.0.16248370\n"))
        assertEquals("28.0.1-beta1", AndroidNdkLocator.revision("Pkg.Revision=28.0.1-beta1"))
        assertNull(AndroidNdkLocator.revision("Pkg.Desc = Android NDK"))
        assertNull(AndroidNdkLocator.revision("Pkg.Revision = soon"))
    }

    @Test
    fun thePropertyComesFirstAndMayBeRelative() {
        ndk("given", "27.0.1")
        val other = ndk("other", "30.0.1")
        val found = AndroidNdkLocator.locate(settings(property = "given", ndkHome = other.path))
        assertEquals(File(root, "given").path, found.directory)
        assertEquals("27.0.1", found.revision)
        assertNotNull(found.clang)
    }

    @Test
    fun ofSeveralCompilerFoldersTheFirstByNameIsUsed() {
        val directory = ndk("given", "30.0.1")
        for (host in listOf("zz-host", "aa-host")) {
            File(directory, "toolchains/llvm/prebuilt/$host/bin/clang").apply { parentFile.mkdirs() }.writeText("")
        }
        File(directory, "toolchains/llvm/prebuilt/aa-empty").mkdirs()
        val found = AndroidNdkLocator.locate(settings(property = "given"))
        assertEquals(File(directory, "toolchains/llvm/prebuilt/aa-host/bin/clang").path, found.clang)
    }

    @Test
    fun aWrongPropertyIsReportedAndNothingElseIsTried() {
        val other = ndk("other", "30.0.1")
        val missing = AndroidNdkLocator.locate(settings(property = "/nowhere", ndkHome = other.path))
        assertNull(missing.directory)
        assertTrue(missing.problem!!.startsWith("-Pklyph.android.ndk=/nowhere is not an Android NDK"), missing.problem)
    }

    @Test
    fun theVariablesComeInOrderAndAnUnusableOneIsPassedOver() {
        val old = ndk("old", "26.3.11579264")
        val home = ndk("home-ndk", "27.0.1")
        val rootNdk = ndk("root-ndk", "29.0.1")
        assertEquals(home.path, AndroidNdkLocator.locate(settings(ndkHome = home.path, ndkRoot = rootNdk.path)).directory)
        assertEquals(rootNdk.path, AndroidNdkLocator.locate(settings(ndkHome = old.path, ndkRoot = rootNdk.path)).directory)
    }

    @Test
    fun theHighestVersionOfTheFirstSdkWins() {
        ndk("sdk/ndk/27.0.12077973", "27.0.12077973")
        ndk("sdk/ndk/9.0.1", "9.0.1")
        val newest = ndk("sdk/ndk/30.0.16248370", "30.0.16248370")
        ndk("second/ndk/31.0.1", "31.0.1")
        val found = AndroidNdkLocator.locate(
            settings(androidHome = File(root, "sdk").path, androidSdkRoot = File(root, "second").path),
        )
        assertEquals(newest.path, found.directory)
    }

    @Test
    fun theUsualSdkFolderDependsOnTheSystem() {
        val mac = ndk("home/Library/Android/sdk/ndk/29.0.1", "29.0.1")
        val linux = ndk("home/Android/Sdk/ndk/28.0.1", "28.0.1")
        val windows = ndk("local/Android/Sdk/ndk/27.0.1", "27.0.1", clang = "bin/clang.exe")
        assertEquals(mac.path, AndroidNdkLocator.locate(settings()).directory)
        assertEquals(linux.path, AndroidNdkLocator.locate(settings(osName = "Linux")).directory)
        val onWindows = settings(osName = "Windows 11", localAppData = File(root, "local").path)
        assertEquals(windows.path, AndroidNdkLocator.locate(onWindows).directory)
    }

    @Test
    fun anOldNdkIsNotUsed() {
        ndk("sdk/ndk/26.1.1", "26.1.1")
        val found = AndroidNdkLocator.locate(settings(androidHome = File(root, "sdk").path))
        assertNull(found.directory)
        assertTrue("older than r27" in found.problem!!, found.problem)
        assertTrue("sdkmanager" in found.skipWarning()!!)
    }

    @Test
    fun noNdkAnywhereSaysWhereItLooked() {
        val found = AndroidNdkLocator.locate(settings())
        assertEquals("no NDK in ANDROID_NDK_HOME, ANDROID_NDK_ROOT or the ndk folder of an Android SDK", found.problem)
    }
}
