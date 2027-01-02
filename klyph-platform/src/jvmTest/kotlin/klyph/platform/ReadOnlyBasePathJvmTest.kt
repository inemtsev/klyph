package klyph.platform

import kotlin.test.Test
import kotlin.test.assertTrue

class ReadOnlyBasePathJvmTest {
    // The JVM target is Android's, where an app is installed where nothing can write.
    @Test
    fun theJvmTargetsBasePathIsReadOnly() {
        assertTrue(Files.isBasePathReadOnly)
    }
}
