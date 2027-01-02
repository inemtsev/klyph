package klyph.platform

import kotlin.test.Test
import kotlin.test.assertTrue

class TouchFirstJvmTest {
    // The JVM target is Android's.
    @Test
    fun theJvmTargetIsTouchFirst() {
        assertTrue(Sdl.isTouchFirst)
    }
}
