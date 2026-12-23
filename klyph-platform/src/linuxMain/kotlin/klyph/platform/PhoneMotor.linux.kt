package klyph.platform

/** Returns `null`: this system has no phone motor, and [HapticDevice] taps the gamepads alone. */
internal actual fun phoneMotorOrNull(): PhoneMotor? = null
