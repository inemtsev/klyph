package klyph.platform

import klyph.platform.sdl.SDL_GAMEPAD_AXIS_COUNT
import klyph.platform.sdl.SDL_GAMEPAD_AXIS_LEFTX
import klyph.platform.sdl.SDL_GAMEPAD_AXIS_LEFTY
import klyph.platform.sdl.SDL_GAMEPAD_AXIS_LEFT_TRIGGER
import klyph.platform.sdl.SDL_GAMEPAD_AXIS_RIGHTX
import klyph.platform.sdl.SDL_GAMEPAD_AXIS_RIGHTY
import klyph.platform.sdl.SDL_GAMEPAD_AXIS_RIGHT_TRIGGER
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_BACK
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_COUNT
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_DPAD_DOWN
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_DPAD_LEFT
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_DPAD_RIGHT
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_DPAD_UP
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_EAST
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_GUIDE
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_LEFT_SHOULDER
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_LEFT_STICK
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_NORTH
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_RIGHT_STICK
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_SOUTH
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_START
import klyph.platform.sdl.SDL_GAMEPAD_BUTTON_WEST
import klyph.platform.sdl.SDL_JOYSTICK_AXIS_MAX
import kotlin.jvm.JvmInline

/**
 * Identifies a connected gamepad for as long as it stays connected. SDL never reuses an id, so a
 * gamepad that is unplugged and plugged back in gets a new one.
 */
@JvmInline
public value class GamepadId(
    /** SDL's joystick instance id. */
    public val value: UInt,
) {
    override fun toString(): String = "GamepadId($value)"
}

/**
 * A gamepad button in SDL's standard layout, named by position rather than by label: [SOUTH] is
 * the bottom face button, A on an Xbox pad and cross on a PlayStation pad.
 *
 * Every button [EventPump] reports has an [index] below [COUNT], so button state can live in a flat
 * array indexed by [index]. Indices without a constant here are extra buttons some pads have, such
 * as paddles, a touchpad press or a share button.
 */
@JvmInline
public value class GamepadButton(public val index: Int) {
    override fun toString(): String = "GamepadButton($index)"

    /** Holds the buttons a gamepad reports. */
    public companion object {
        /** The bottom face button: A on Xbox, cross on PlayStation, B on Nintendo. */
        public val SOUTH: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_SOUTH)
        /** The right face button: B on Xbox, circle on PlayStation, A on Nintendo. */
        public val EAST: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_EAST)
        /** The left face button: X on Xbox, square on PlayStation, Y on Nintendo. */
        public val WEST: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_WEST)
        /** The top face button: Y on Xbox, triangle on PlayStation, X on Nintendo. */
        public val NORTH: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_NORTH)
        /** The back (view, select, minus) button. */
        public val BACK: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_BACK)
        /** The guide (home, logo) button. */
        public val GUIDE: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_GUIDE)
        /** The start (menu, options, plus) button. */
        public val START: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_START)
        /** A press on the left stick. */
        public val LEFT_STICK: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_LEFT_STICK)
        /** A press on the right stick. */
        public val RIGHT_STICK: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_RIGHT_STICK)
        /** The left shoulder button above the left trigger. */
        public val LEFT_SHOULDER: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_LEFT_SHOULDER)
        /** The right shoulder button above the right trigger. */
        public val RIGHT_SHOULDER: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER)
        /** Up on the directional pad. */
        public val DPAD_UP: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_DPAD_UP)
        /** Down on the directional pad. */
        public val DPAD_DOWN: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_DPAD_DOWN)
        /** Left on the directional pad. */
        public val DPAD_LEFT: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_DPAD_LEFT)
        /** Right on the directional pad. */
        public val DPAD_RIGHT: GamepadButton = GamepadButton(SDL_GAMEPAD_BUTTON_DPAD_RIGHT)

        /** The number of gamepad buttons; every button [EventPump] reports has an index below it. */
        public val COUNT: Int = SDL_GAMEPAD_BUTTON_COUNT
    }
}

/**
 * A gamepad axis in SDL's standard layout: the two sticks and the two analog triggers.
 *
 * [PlatformEvent.GamepadAxisMoved] reports stick values from -1 to 1, where negative is left on an
 * X axis and up on a Y axis, and trigger values from 0 (released) to 1 (fully pressed). Every axis
 * [EventPump] reports has an [index] below [COUNT].
 */
@JvmInline
public value class GamepadAxis(public val index: Int) {
    override fun toString(): String = "GamepadAxis($index)"

    /** Holds the axes a gamepad reports. */
    public companion object {
        /** The left stick's horizontal axis; negative is left. */
        public val LEFT_X: GamepadAxis = GamepadAxis(SDL_GAMEPAD_AXIS_LEFTX)
        /** The left stick's vertical axis; negative is up. */
        public val LEFT_Y: GamepadAxis = GamepadAxis(SDL_GAMEPAD_AXIS_LEFTY)
        /** The right stick's horizontal axis; negative is left. */
        public val RIGHT_X: GamepadAxis = GamepadAxis(SDL_GAMEPAD_AXIS_RIGHTX)
        /** The right stick's vertical axis; negative is up. */
        public val RIGHT_Y: GamepadAxis = GamepadAxis(SDL_GAMEPAD_AXIS_RIGHTY)
        /** The left analog trigger, from 0 (released) to 1 (fully pressed). */
        public val LEFT_TRIGGER: GamepadAxis = GamepadAxis(SDL_GAMEPAD_AXIS_LEFT_TRIGGER)
        /** The right analog trigger, from 0 (released) to 1 (fully pressed). */
        public val RIGHT_TRIGGER: GamepadAxis = GamepadAxis(SDL_GAMEPAD_AXIS_RIGHT_TRIGGER)

        /** The number of gamepad axes; every axis [EventPump] reports has an index below it. */
        public val COUNT: Int = SDL_GAMEPAD_AXIS_COUNT
    }
}

/**
 * Returns SDL's axis reading [raw], from -32768 to 32767, scaled to -1..1. Triggers read 0..32767,
 * so they land in 0..1.
 */
internal fun normalizedAxisValue(raw: Short): Float = (raw / SDL_JOYSTICK_AXIS_MAX.toFloat()).coerceIn(-1f, 1f)

/**
 * The gamepads a pump has open, each an id, the address of its native object and whether it has
 * rumble motors, in the order they opened. They are in arrays, so finding, walking and removing
 * one allocate nothing, as a map or a list of boxed numbers would.
 */
internal class OpenGamepads {
    private var ids = IntArray(INITIAL_CAPACITY)
    private var addresses = LongArray(INITIAL_CAPACITY)
    private var rumbles = BooleanArray(INITIAL_CAPACITY)

    /** How many gamepads are open. */
    var size: Int = 0
        private set

    /** Returns the index of the gamepad [id], or -1 when it is not open. */
    fun indexOf(id: UInt): Int {
        for (index in 0 until size) if (ids[index] == id.toInt()) return index
        return -1
    }

    /** Returns the address of the gamepad at [index]. */
    fun addressAt(index: Int): Long = addresses[index]

    /** Returns `true` when the gamepad at [index] has rumble motors. */
    fun hasRumbleAt(index: Int): Boolean = rumbles[index]

    /** Adds the gamepad [id] at [address] after the others. */
    fun add(id: UInt, address: Long, hasRumble: Boolean) {
        if (size == ids.size) {
            ids = ids.copyOf(size * 2)
            addresses = addresses.copyOf(size * 2)
            rumbles = rumbles.copyOf(size * 2)
        }
        ids[size] = id.toInt()
        addresses[size] = address
        rumbles[size] = hasRumble
        size++
    }

    /** Removes the gamepad at [index], keeping the others in their order. */
    fun removeAt(index: Int) {
        ids.copyInto(ids, index, index + 1, size)
        addresses.copyInto(addresses, index, index + 1, size)
        rumbles.copyInto(rumbles, index, index + 1, size)
        size--
    }

    /** Forgets every gamepad. */
    fun clear() {
        size = 0
    }

    override fun toString(): String = "OpenGamepads(size=$size)"

    private companion object {
        const val INITIAL_CAPACITY = 4
    }
}
