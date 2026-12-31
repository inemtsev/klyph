package klyph.platform

import klyph.platform.sdl.SDLK_A
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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

    @Test
    fun anSdlFailureLeavesItsTextToBeRead() {
        // No file can be removed from inside a file, and SDL says why.
        assertEquals(false, platformRemovePath("${System.getProperty("java.home")}/release/no-such-file"))
        assertNotNull(platformSdlErrorOrNull())
    }

    @Test
    fun theKeyboardLayoutGivesAKeyItsScancode() {
        assertEquals(Scancode.A.code, platformScancodeFromKey(SDLK_A))
    }
}
