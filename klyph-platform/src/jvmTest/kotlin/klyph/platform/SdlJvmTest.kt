package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SdlJvmTest {
    @Test
    fun theEventSubsystemStartsAndStops() {
        Sdl.init(setOf(Subsystem.EVENTS))
        try {
            Sdl.delay(1)
        } finally {
            Sdl.quit()
        }
    }

    @Test
    fun environmentVariablesComeFromSdl() {
        assertEquals(System.getenv("PATH"), Sdl.environmentVariable("PATH"))
        assertNull(Sdl.environmentVariable("KLYPH_NO_SUCH_VARIABLE"))
    }
}
