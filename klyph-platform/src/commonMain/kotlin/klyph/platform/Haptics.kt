package klyph.platform

import kotlin.math.roundToInt

/**
 * The motor of the phone the program runs on, which gives the player short taps to feel through
 * UIKit's impact feedback. Only an iPhone has one: on an iPad, a desktop and in an iOS Simulator
 * that simulates an iPad, [tapPhone] does nothing. Gamepads rumble through
 * [EventPump.rumbleGamepads] instead, since the pump holds them.
 *
 * Create it on the main thread and call it from that thread only. Creating it does not start the
 * motor; the first tap does. It holds nothing that needs closing.
 *
 * Has no sample because it needs a motor.
 */
@KlyphPlatformApi
public class HapticDevice {
    /** The phone's motor, or `null` on a system that has none. */
    private val phone: PhoneMotor? = phoneMotorOrNull()

    /**
     * Gives one short tap of the phone's motor at [strength], from 0 (none) to 1 (the strongest the
     * motor gives), as the impact's intensity. [strength] must be from 0 to 1 and not NaN, or it
     * throws. A [strength] of 0, and every tap where there is no phone motor, does nothing.
     *
     * @throws IllegalArgumentException if [strength] is NaN or outside 0..1.
     */
    public fun tapPhone(strength: Float) {
        requireStrength(strength)
        if (strength == 0f) return
        phone?.tap(strength)
    }

    /**
     * Returns `HapticDevice(phone=true)` where there is a phone motor, on an iPhone, and
     * `HapticDevice(phone=false)` everywhere else.
     */
    override fun toString(): String = "HapticDevice(phone=${phone != null})"
}

/**
 * Runs both rumble motors of every gamepad the pump has open at [strength] of their full speed
 * for 100 milliseconds, as one short tap the player feels, replacing any rumble a gamepad was
 * playing. [strength] must be from 0 (none) to 1 (full speed) and not NaN, or it throws. 0, and a
 * strength so small that it rounds to no speed, does nothing and leaves a rumble that is playing as
 * it is. All the open gamepads rumble together, and those SDL reported without rumble motors when
 * they opened are skipped. A gamepad is open only once a poll has handled its connection, so before
 * the first poll none rumbles, and after [EventPump.close] nothing does. It allocates nothing.
 *
 * @throws IllegalArgumentException if [strength] is NaN or outside 0..1.
 */
@KlyphPlatformApi
public fun EventPump.rumbleGamepads(strength: Float) {
    requireStrength(strength)
    val speed = rumbleSpeedOf(strength)
    if (speed == 0u.toUShort()) return
    for (index in 0 until gamepads.size) {
        if (gamepads.hasRumbleAt(index)) source.rumbleGamepad(gamepads.addressAt(index), speed, TAP_RUMBLE_MILLISECONDS)
    }
}

/**
 * How long a gamepad's motors run for one tap of [EventPump.rumbleGamepads], in milliseconds:
 * 100, short enough to read as one tap.
 */
internal const val TAP_RUMBLE_MILLISECONDS: UInt = 100u

/** Returns the motor speed SDL takes for [strength], from 0 to 1; a strength that rounds to 0 gives 0. */
internal fun rumbleSpeedOf(strength: Float): UShort = (strength * UShort.MAX_VALUE.toFloat()).roundToInt().toUShort()

/**
 * Checks that [strength] is a haptic strength, from 0 to 1.
 *
 * @throws IllegalArgumentException if [strength] is NaN or outside 0..1.
 */
internal fun requireStrength(strength: Float) {
    require(strength in 0f..1f) { "Strength $strength is not between 0 and 1." }
}

/** One impact of a phone's built-in motor, which only an iPhone has. */
internal fun interface PhoneMotor {
    /** Gives one impact at [strength], from above 0 to 1. */
    fun tap(strength: Float)
}

/**
 * Returns the motor of the phone the program runs on, or `null` on a system without one. Each
 * target's source set has its own: iOS's in `iosMain`, which answers `null` on an iPad, and a
 * `null` in `macosMain`, `linuxMain`, `mingwMain` and `jvmMain`.
 */
internal expect fun phoneMotorOrNull(): PhoneMotor?
