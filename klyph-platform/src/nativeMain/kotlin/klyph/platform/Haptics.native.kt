package klyph.platform

import sdl3.SDL_RumbleGamepad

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
    for (index in 0 until rumblingGamepads.size) {
        SDL_RumbleGamepad(rumblingGamepads[index], speed, speed, TAP_RUMBLE_MILLISECONDS)
    }
}
