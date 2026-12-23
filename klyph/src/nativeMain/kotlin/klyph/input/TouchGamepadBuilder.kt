package klyph.input

import klyph.platform.GamepadButton

/**
 * Receiver of the block passed to `addTouchGamepad`, on `App` or on a scene's builder. Names the
 * sticks and buttons of a gamepad that the engine draws on a touch screen and reads as a real
 * [Gamepad]; the engine decides where each one goes, so a call names what the game reads and
 * nothing else.
 *
 * The left stick floats in the left half of the screen and the right stick in the right half: each
 * rests faintly at a home spot near its bottom corner, jumps under the thumb wherever it touches its
 * half, follows the thumb to the edge of its travel and goes home when the thumb lifts. The face
 * buttons, [GamepadButton.SOUTH], [GamepadButton.EAST], [GamepadButton.WEST] and
 * [GamepadButton.NORTH], sit at the bottom right in a controller's diamond, with a right stick's
 * home to their left, or above them where the screen is too narrow. [GamepadButton.START] is a
 * small pause button at the top right and [GamepadButton.BACK] a small button at the top left.
 * [GamepadButton.LEFT_SHOULDER] sits above the left stick's home and
 * [GamepadButton.RIGHT_SHOULDER] above the face buttons. Other buttons have no place and are
 * rejected.
 *
 * Use it only inside that block: what it receives afterwards changes nothing. [toString] gives
 * the sticks and the buttons with their labels, for example
 * `TouchGamepadBuilder(leftStick=true, rightStick=false, buttons=[SOUTH "JUMP", START])`.
 *
 * @sample samples.input.TouchGamepads.addTouchGamepad
 */
public class TouchGamepadBuilder internal constructor() {
    private var hasLeftStick = false
    private var hasRightStick = false
    private val buttons = ArrayList<TouchButtonSpec>()

    /**
     * Adds the left stick, read as [Gamepad.leftStick] and the left stick's axes, which floats in
     * the left half of the screen. A pad has one left stick: a second call throws.
     *
     * @throws IllegalArgumentException if the left stick was added already.
     *
     * @sample samples.input.TouchGamepads.addTouchGamepad
     */
    public fun leftStick() {
        require(!hasLeftStick) { "Touch gamepad already has a left stick." }
        hasLeftStick = true
    }

    /**
     * Adds the right stick, read as [Gamepad.rightStick] and the right stick's axes, which floats in
     * the right half of the screen, outside the buttons. A pad has one right stick: a second call
     * throws.
     *
     * @throws IllegalArgumentException if the right stick was added already.
     *
     * @sample samples.input.TouchGamepads.addTouchGamepad
     */
    public fun rightStick() {
        require(!hasRightStick) { "Touch gamepad already has a right stick." }
        hasRightStick = true
    }

    /**
     * Adds [button], read through [Gamepad.isDown] and the other button reads, at the place the
     * engine keeps for it, with [label] drawn in it in the built-in font, shrunk to fit, or as a
     * plain circle without one ([GamepadButton.START] then shows a pause sign). Keep a label short,
     * a word such as `"JUMP"`.
     *
     * The button goes down when a finger touches it and up when that finger lifts or slides off it;
     * a finger that slides onto it from elsewhere does not press it, as on most phones.
     *
     * A button the pad has no place for, such as a d-pad button, throws, and so do a button that was
     * added already and a blank [label].
     *
     * @throws IllegalArgumentException if [button] is not one of [GamepadButton.SOUTH],
     *   [GamepadButton.EAST], [GamepadButton.WEST], [GamepadButton.NORTH], [GamepadButton.START],
     *   [GamepadButton.BACK], [GamepadButton.LEFT_SHOULDER] and [GamepadButton.RIGHT_SHOULDER],
     *   if it was added already, or if [label] is blank.
     *
     * @sample samples.input.TouchGamepads.addTouchGamepad
     */
    public fun button(button: GamepadButton, label: String? = null) {
        val place = touchPlaceOf(button)
        require(place != TouchPlace.NONE) {
            "Button ${nameOf(button)} has no place on a touch gamepad; use SOUTH, EAST, WEST, NORTH, START, BACK, " +
                "LEFT_SHOULDER or RIGHT_SHOULDER."
        }
        require(buttons.none { it.button == button }) { "Touch gamepad already has button ${nameOf(button)}." }
        require(label == null || label.isNotBlank()) { "Label of button ${nameOf(button)} is blank; pass null for a plain button." }
        buttons += TouchButtonSpec(button, label, place)
    }

    /** Returns the declaration this builder holds. */
    internal fun build(): TouchGamepadSpec {
        require(hasLeftStick || hasRightStick || buttons.isNotEmpty()) { "Touch gamepad has no stick and no button; add at least one." }
        return TouchGamepadSpec(hasLeftStick, hasRightStick, buttons.toList())
    }

    override fun toString(): String = "TouchGamepadBuilder(${TouchGamepadSpec(hasLeftStick, hasRightStick, buttons).describe()})"
}

/**
 * Builds the declaration of a touch gamepad from [builder], for `App.addTouchGamepad` and
 * `SceneBuilder.addTouchGamepad`.
 */
internal fun touchGamepadSpecOf(builder: TouchGamepadBuilder.() -> Unit): TouchGamepadSpec =
    TouchGamepadBuilder().apply(builder).build()

/** What a touch gamepad declares: its sticks and its buttons in the order they were added. Immutable. */
internal class TouchGamepadSpec(
    val hasLeftStick: Boolean,
    val hasRightStick: Boolean,
    val buttons: List<TouchButtonSpec>,
) {
    /** Returns the sticks and buttons as `leftStick=true, rightStick=false, buttons=[SOUTH "JUMP", START]`. */
    fun describe(): String {
        val names = buttons.joinToString(prefix = "[", postfix = "]") { button ->
            if (button.label == null) nameOf(button.button) else "${nameOf(button.button)} \"${button.label}\""
        }
        return "leftStick=$hasLeftStick, rightStick=$hasRightStick, buttons=$names"
    }

    override fun toString(): String = "TouchGamepadSpec(${describe()})"
}

/** One button of a [TouchGamepadSpec]: which it is, its label or `null`, and where it goes. */
internal class TouchButtonSpec(val button: GamepadButton, val label: String?, val place: TouchPlace) {
    override fun toString(): String = "TouchButtonSpec(${nameOf(button)}, label=$label, place=$place)"
}

/** Where the layout puts a button of a touch gamepad. */
internal enum class TouchPlace {
    /** The bottom of the face buttons' diamond. */
    DIAMOND_BOTTOM,

    /** The right of the diamond. */
    DIAMOND_RIGHT,

    /** The left of the diamond. */
    DIAMOND_LEFT,

    /** The top of the diamond. */
    DIAMOND_TOP,

    /** The small button at the top right. */
    TOP_RIGHT,

    /** The small button at the top left. */
    TOP_LEFT,

    /** Above the left stick's home. */
    ABOVE_LEFT_STICK,

    /** Above the diamond. */
    ABOVE_DIAMOND,

    /** No place: the button cannot be on a touch gamepad. */
    NONE,
}

/** Returns where the layout puts [button], or [TouchPlace.NONE] for a button with no place. */
internal fun touchPlaceOf(button: GamepadButton): TouchPlace = when (button.index) {
    GamepadButton.SOUTH.index -> TouchPlace.DIAMOND_BOTTOM
    GamepadButton.EAST.index -> TouchPlace.DIAMOND_RIGHT
    GamepadButton.WEST.index -> TouchPlace.DIAMOND_LEFT
    GamepadButton.NORTH.index -> TouchPlace.DIAMOND_TOP
    GamepadButton.START.index -> TouchPlace.TOP_RIGHT
    GamepadButton.BACK.index -> TouchPlace.TOP_LEFT
    GamepadButton.LEFT_SHOULDER.index -> TouchPlace.ABOVE_LEFT_STICK
    GamepadButton.RIGHT_SHOULDER.index -> TouchPlace.ABOVE_DIAMOND
    else -> TouchPlace.NONE
}

/** Returns the name of [button] in SDL's standard layout, such as `SOUTH`, or its index for one klyph does not name. */
internal fun nameOf(button: GamepadButton): String =
    NAMED_BUTTONS.firstOrNull { it.first == button }?.second ?: button.toString()

private val NAMED_BUTTONS = listOf(
    GamepadButton.SOUTH to "SOUTH",
    GamepadButton.EAST to "EAST",
    GamepadButton.WEST to "WEST",
    GamepadButton.NORTH to "NORTH",
    GamepadButton.BACK to "BACK",
    GamepadButton.GUIDE to "GUIDE",
    GamepadButton.START to "START",
    GamepadButton.LEFT_STICK to "LEFT_STICK",
    GamepadButton.RIGHT_STICK to "RIGHT_STICK",
    GamepadButton.LEFT_SHOULDER to "LEFT_SHOULDER",
    GamepadButton.RIGHT_SHOULDER to "RIGHT_SHOULDER",
    GamepadButton.DPAD_UP to "DPAD_UP",
    GamepadButton.DPAD_DOWN to "DPAD_DOWN",
    GamepadButton.DPAD_LEFT to "DPAD_LEFT",
    GamepadButton.DPAD_RIGHT to "DPAD_RIGHT",
)
