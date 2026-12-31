package klyph.platform

import klyph.platform.HapticDeviceTest.Companion.OUT_OF_RANGE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The part of [HapticDeviceTest] that needs the platform: which system has a motor, and rumbling
 * gamepads with none open and SDL's gamepad subsystem stopped, so no motor runs that anyone feels.
 */
class HapticDeviceNativeTest {
    @Test
    fun aPhoneMotorExistsOnIosAlone() {
        val text = HapticDevice().toString()
        // The simulator answers for the device it simulates, an iPhone or an iPad.
        if (platformSendsLifecycleSignals) {
            assertTrue(text == "HapticDevice(phone=true)" || text == "HapticDevice(phone=false)", text)
        } else {
            assertEquals("HapticDevice(phone=false)", text)
        }
    }

    @Test
    fun aPumpWithNoGamepadRumblesNothing() {
        Sdl.init(setOf(Subsystem.EVENTS))
        try {
            EventPump().use { pump ->
                pump.rumbleGamepads(0f)
                pump.rumbleGamepads(0.5f)
                pump.rumbleGamepads(1f)
                for (strength in OUT_OF_RANGE) {
                    assertFailsWith<IllegalArgumentException> { pump.rumbleGamepads(strength) }
                }
                pump.close()
                pump.rumbleGamepads(1f)
            }
        } finally {
            Sdl.quit()
        }
    }
}
