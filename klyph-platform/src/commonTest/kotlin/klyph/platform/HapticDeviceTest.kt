package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Taps the phone's motor where no motor runs that anyone feels: a desktop and the JVM have no
 * phone motor, and in the iOS Simulator UIKit's impact feedback does nothing. The taps must
 * neither throw nor crash in any of them.
 */
class HapticDeviceTest {
    @Test
    fun phoneTapsWithoutAFeltMotorDoNothing() {
        val device = HapticDevice()
        device.tapPhone(0f)
        device.tapPhone(0.5f)
        device.tapPhone(1f)
    }

    @Test
    fun aPhoneStrengthOutsideZeroToOneThrows() {
        val device = HapticDevice()
        for (strength in OUT_OF_RANGE) {
            val error = assertFailsWith<IllegalArgumentException> { device.tapPhone(strength) }
            assertEquals("Strength $strength is not between 0 and 1.", error.message)
        }
    }

    @Test
    fun aStrengthTooSmallToRumbleGivesNoSpeed() {
        assertEquals(0u.toUShort(), rumbleSpeedOf(0f))
        assertEquals(0u.toUShort(), rumbleSpeedOf(0.000005f))
        assertEquals(32768u.toUShort(), rumbleSpeedOf(0.5f))
        assertEquals(UShort.MAX_VALUE, rumbleSpeedOf(1f))
    }

    internal companion object {
        val OUT_OF_RANGE = listOf(-0.1f, 1.1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)
    }
}
