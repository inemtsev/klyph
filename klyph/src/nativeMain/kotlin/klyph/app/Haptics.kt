package klyph.app

import klyph.input.InputDevice
import klyph.input.TouchGamepad

/**
 * The short taps the player feels, such as a jolt when the ship is hit. The player feels a tap in
 * what they are holding, which `App.input.lastUsedDevice` names:
 *
 * - [InputDevice.TOUCH]: the phone's own motor. Only an iPhone has one, so on an iPad or a desktop
 *   the tap does nothing.
 * - [InputDevice.GAMEPAD]: a rumble of 100 milliseconds on the gamepads, on a desktop and on an
 *   iPhone alike. Every connected gamepad with rumble motors rumbles together.
 * - [InputDevice.KEYBOARD_MOUSE]: nothing, since a keyboard and a mouse have no motor.
 *
 * So a controller player does not buzz the phone on its stand, and a keyboard player does not
 * rumble a pad lying on the desk. Where nothing can tap, the game runs the same, as it does without
 * sound when there is no audio device.
 *
 * [isEnabled] is the switch: it starts as [AppConfig.haptics] says, and a settings screen turns
 * it off and on while the game runs. `KLYPH_HAPTICS=0` turns it off from the start through
 * [AppConfig.fromEnvironment], for runs that test the game.
 *
 * Call it from systems, on the main thread, as the rest of [App].
 *
 * Has no sample because it needs a motor.
 */
public class Haptics internal constructor(
    /** Where the taps go: the motors in a running app, a recording in the tests. */
    private val output: HapticOutput,
    start: HapticsStart,
    /** Returns the device the player used last, which decides where a tap goes. */
    private val lastUsedDevice: () -> InputDevice,
) {
    /**
     * Whether [play] taps. When `false`, every [play] does nothing. It starts as
     * [AppConfig.haptics] says, `true` by default, and says nothing about whether a motor is
     * there: gamepads come and go while the game runs. It also switches the tap a press of a touch
     * gamepad button gives, see [addTouchGamepad].
     */
    public var isEnabled: Boolean = start == HapticsStart.ENABLED

    /**
     * Plays one short tap at [strength], from 0 (none) to 1 (the strongest the motor gives), 0.5
     * by default; a value outside is clamped. On an iPhone a strength under about 0.15 can
     * hardly be felt.
     *
     * The player feels it in what they are holding, as `App.input.lastUsedDevice` names it when
     * [play] is called: after a touch, the phone's motor gives one impact at [strength]; after a
     * gamepad, every connected gamepad with rumble motors runs them at [strength] of their full
     * speed for 100 milliseconds, cutting off a rumble it was playing; after the keyboard or the
     * mouse, nothing happens. The engine opens the gamepads as the first frame takes in its events,
     * so a play in the `setup` block of [runApp] or in a [Phase.STARTUP] system rumbles none. Nothing happens
     * either when [isEnabled] is `false` or where there is no motor. A NaN [strength] throws even
     * then, so the mistake shows on every system.
     *
     * @throws IllegalArgumentException if [strength] is NaN.
     */
    public fun play(strength: Float = 0.5f) {
        require(!strength.isNaN()) { "Strength is NaN." }
        if (!isEnabled) return
        val clamped = strength.coerceIn(0f, 1f)
        when (lastUsedDevice()) {
            InputDevice.TOUCH -> output.tapPhone(clamped)
            InputDevice.GAMEPAD -> output.rumbleGamepads(clamped)
            InputDevice.KEYBOARD_MOUSE -> {}
        }
    }

    /** Returns `Haptics(isEnabled=true)`. The format may change. */
    override fun toString(): String = "Haptics(isEnabled=$isEnabled)"
}

/** The strength of the tap a press of a touch gamepad button plays: light, yet felt on an iPhone. */
internal const val PAD_TAP_STRENGTH: Float = 0.3f

/**
 * Makes every press of a button of [pad] play one tap of [PAD_TAP_STRENGTH], as [Haptics.play]
 * does, so [Haptics.isEnabled] is read at each press. The tap goes to the phone's motor, because
 * the last used device reads `TOUCH` when a finger presses a button. The one action set here
 * serves every press, so a press allocates nothing for it.
 */
internal fun Haptics.tapOnPressesOf(pad: TouchGamepad) {
    pad.onButtonPressed = { play(PAD_TAP_STRENGTH) }
}

/**
 * Names whether [App.haptics] plays taps when the app starts, set through [AppConfig.haptics];
 * `App.haptics.isEnabled` changes it later.
 */
public enum class HapticsStart {
    /** Taps play from the start. */
    ENABLED,

    /** Taps do nothing until `App.haptics.isEnabled` is set to `true`, as in a run that tests the game. */
    DISABLED,
}

/** Receives the taps [Haptics] lets through, each with a strength from 0 to 1. */
internal interface HapticOutput {
    /** Gives one tap of the phone's motor at [strength], already clamped into 0..1. */
    fun tapPhone(strength: Float)

    /** Rumbles every connected gamepad once at [strength], already clamped into 0..1. */
    fun rumbleGamepads(strength: Float)
}
