package klyph.app

import klyph.input.InputDevice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Plays taps into a recording [HapticOutput], with no motor, and scripts the last used device. */
class HapticsTest {
    /** Every tap that reached the output, as "phone 0.5" or "pads 0.5". */
    private val taps = mutableListOf<String>()
    private val output = object : HapticOutput {
        override fun tapPhone(strength: Float) {
            taps += "phone $strength"
        }

        override fun rumbleGamepads(strength: Float) {
            taps += "pads $strength"
        }
    }
    private var device = InputDevice.TOUCH

    private fun haptics(start: HapticsStart = HapticsStart.ENABLED) = Haptics(output, start) { device }

    @Test
    fun afterATouchAPlayTapsThePhoneAlone() {
        val haptics = haptics()
        haptics.play(0.8f)
        haptics.play(0.2f)
        assertEquals(listOf("phone 0.8", "phone 0.2"), taps)
    }

    @Test
    fun afterAGamepadAPlayRumblesTheGamepadsAlone() {
        device = InputDevice.GAMEPAD
        haptics().play(0.6f)
        assertEquals(listOf("pads 0.6"), taps)
    }

    @Test
    fun afterTheKeyboardOrMouseAPlayTapsNothing() {
        device = InputDevice.KEYBOARD_MOUSE
        haptics().play(1f)
        assertEquals(emptyList(), taps)
    }

    @Test
    fun aPlayFollowsTheSwitchFromTouchToGamepad() {
        val haptics = haptics()
        haptics.play(0.3f)
        device = InputDevice.GAMEPAD
        haptics.play(0.7f)
        device = InputDevice.TOUCH
        haptics.play(0.4f)
        assertEquals(listOf("phone 0.3", "pads 0.7", "phone 0.4"), taps)
    }

    @Test
    fun aPlayWithoutStrengthIsHalfStrength() {
        haptics().play()
        assertEquals(listOf("phone 0.5"), taps)
    }

    @Test
    fun disabledPlaysNothingUntilEnabledAgain() {
        val haptics = haptics()
        haptics.isEnabled = false
        haptics.play(1f)
        assertEquals(emptyList(), taps)
        haptics.isEnabled = true
        haptics.play(1f)
        assertEquals(listOf("phone 1.0"), taps)
    }

    @Test
    fun theStartSettingSetsIsEnabled() {
        assertTrue(haptics(HapticsStart.ENABLED).isEnabled)
        val disabled = haptics(HapticsStart.DISABLED)
        assertFalse(disabled.isEnabled)
        disabled.play()
        assertEquals(emptyList(), taps)
    }

    @Test
    fun aStrengthOutsideZeroToOneIsClamped() {
        val haptics = haptics()
        for (strength in listOf(-0.5f, 1.5f, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, 0f, 1f)) haptics.play(strength)
        assertEquals(listOf("phone 0.0", "phone 1.0", "phone 0.0", "phone 1.0", "phone 0.0", "phone 1.0"), taps)
    }

    @Test
    fun aNanStrengthThrowsEvenWhenDisabled() {
        val error = assertFailsWith<IllegalArgumentException> { haptics().play(Float.NaN) }
        assertEquals("Strength is NaN.", error.message)
        assertFailsWith<IllegalArgumentException> { haptics(HapticsStart.DISABLED).play(Float.NaN) }
        device = InputDevice.KEYBOARD_MOUSE
        assertFailsWith<IllegalArgumentException> { haptics().play(Float.NaN) }
        assertEquals(emptyList(), taps)
    }

    @Test
    fun toStringShowsTheSwitch() {
        val haptics = haptics()
        assertEquals("Haptics(isEnabled=true)", haptics.toString())
        haptics.isEnabled = false
        assertEquals("Haptics(isEnabled=false)", haptics.toString())
    }
}
