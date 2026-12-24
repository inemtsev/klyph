package klyph.input

import klyph.math.Vec2
import klyph.platform.FingerId
import klyph.render.Camera

/**
 * One finger on the screen, from the moment it touches until it lifts, read through
 * [Input.fingers].
 *
 * Every touch is a new object, so two references are the same finger when they are the same
 * object, and a game may keep one, for example the finger that holds a joystick, as long as it
 * likes. A finger stays in [Input.fingers] while it is down and after it lifts, until both a frame
 * and a fixed step have seen the lift, so a tap that begins and ends inside one frame is seen, by
 * the systems of a frame and by those of `Phase.FIXED_UPDATE`. After it has left the list it stays
 * safe to read: [isDown] is `false`, [position] and [worldPosition] hold where it lifted, [delta]
 * is zero and neither edge is set.
 *
 * Positions are in screen units, window points or design units, with (0, 0) at the top-left
 * corner, as for [Mouse]. [isJustPressed] is `true` for the frame the finger touched in and [isJustReleased]
 * for the frame it lifted in; a tap within one frame reads as both, with [isDown] already `false`.
 * Inside `Phase.FIXED_UPDATE` they are `true` for one fixed step instead, the first after the
 * change, as [Keyboard.isJustPressed] describes for keys.
 *
 * [toString] gives the position and the state, for example
 * `Finger(position=Vec2(10.0, 20.0), isDown=true, isCancelled=false, isOnTouchGamepad=false)`.
 *
 * @sample samples.guide.InputGuide.fingers
 */
public class Finger internal constructor(
    /** The id the platform reports the finger with while it is down. */
    internal val id: FingerId,
    private val clock: StepClock,
    x: Float,
    y: Float,
) {
    /** Horizontal position in screen units, as of the last event. */
    internal var x: Float = x
        private set

    /** Vertical position in screen units, as of the last event. */
    internal var y: Float = y
        private set

    private var deltaX = 0f
    private var deltaY = 0f
    private var worldX = 0f
    private var worldY = 0f

    // The vectors are made when read and the value changed since, so held and moving fingers cost
    // the engine nothing per frame.
    private var positionVector = Vec2(x, y)
    private var deltaVector = Vec2.ZERO
    private var worldVector = Vec2.ZERO

    private var isPressedThisFrame = true
    private var isReleasedThisFrame = false

    /** Number of the fixed step that sees the touch, as `ButtonStates` stamps a press. */
    private val pressedStep = clock.step + 1

    /** Number of the fixed step that sees the lift, or 0, which no step has, while the finger is down. */
    private var releasedStep: Long = 0

    /**
     * `true` once the finger has lifted and both a frame and a fixed step have seen the lift. Read at
     * the start of a frame, after one whose systems ran, so that frame saw every lift before it.
     */
    internal val isLiftSeen: Boolean
        get() = !isDown && clock.step >= releasedStep

    /** The finger's position in screen units, as of its last event of this frame. */
    public val position: Vec2
        get() {
            if (positionVector.x != x || positionVector.y != y) positionVector = Vec2(x, y)
            return positionVector
        }

    /**
     * The world point under the finger, [position] seen through `App.camera` as the camera stood at
     * the start of this frame's `Phase.INPUT`, offsets included, as [Mouse.worldPosition] is. The
     * engine updates it every frame the finger is down, so it follows the camera while the finger
     * is held still, and a last time in the frame the finger lifts in; after that it holds the
     * world point where the finger lifted, however the camera moves.
     */
    public val worldPosition: Vec2
        get() {
            if (worldVector.x != worldX || worldVector.y != worldY) worldVector = vectorOf(worldX, worldY)
            return worldVector
        }

    /**
     * How far the finger moved this frame in screen units, the sum of every movement reported this
     * frame. Positive x is to the right and positive y is down. It is zero in a frame without
     * movement.
     */
    public val delta: Vec2
        get() {
            if (deltaVector.x != deltaX || deltaVector.y != deltaY) deltaVector = vectorOf(deltaX, deltaY)
            return deltaVector
        }

    /** `true` while the finger touches the screen, `false` once it has lifted or its touch was cancelled. */
    public var isDown: Boolean = true
        private set

    /**
     * `true` once the system has taken the touch away, as an iPhone does when Control Center opens
     * or a call comes in, and when the window loses focus. The finger then reads as lifted, with
     * [isJustReleased] set, but the player did not lift it on purpose, so a game should not act
     * on the lift, for example by firing a shot it was aiming.
     */
    public var isCancelled: Boolean = false
        private set

    /**
     * `true` for a finger that landed on a button of the touch gamepad or took one of its sticks,
     * `false` for every other. The pad is the one declared with [klyph.app.addTouchGamepad] or
     * [klyph.scene.SceneBuilder.addTouchGamepad]. A game that reads [Input.fingers] itself skips
     * these fingers, so that a press of the pad's pause button does nothing else, such as flipping
     * the flipper on that half of the screen.
     *
     * It is decided as the finger touches and does not change afterwards, even when the pad is
     * hidden or another scene's pad takes its place: a finger that slides off a button stays
     * `true`, and one that slides onto a button stays `false` and presses nothing. A finger that
     * lands on a button another finger holds presses nothing and is `true` too. It stays readable
     * after the finger lifts.
     */
    public var isOnTouchGamepad: Boolean = false
        internal set

    /**
     * `true` in the frame the finger touched the screen in.
     *
     * Inside `Phase.FIXED_UPDATE` it answers for fixed steps instead of frames: it is `true` in the
     * first step after the touch, and in no other, even when frames ran no step in between or a
     * frame runs several steps.
     */
    public val isJustPressed: Boolean
        get() = if (clock.isInFixedStep) pressedStep == clock.step else isPressedThisFrame

    /**
     * `true` in the frame the finger lifted in, or its touch was cancelled in.
     *
     * Inside `Phase.FIXED_UPDATE` it answers for fixed steps instead of frames: it is `true` in the
     * first step after the lift, and in no other. A tap before a step reads as both just pressed
     * and just released in it.
     */
    public val isJustReleased: Boolean
        get() = if (clock.isInFixedStep) releasedStep == clock.step else isReleasedThisFrame

    /** Puts the finger at ([x], [y]) with no movement, as the screen mapping changing does. */
    internal fun moveTo(x: Float, y: Float) {
        this.x = x
        this.y = y
    }

    /** Moves the finger to ([x], [y]), adding ([dx], [dy]) to this frame's movement. */
    internal fun move(x: Float, y: Float, dx: Float, dy: Float) {
        this.x = x
        this.y = y
        deltaX += dx
        deltaY += dy
    }

    /** Lifts the finger at ([x], [y]), as cancelled when [cancelled] is `true`. */
    internal fun lift(x: Float, y: Float, cancelled: Boolean) {
        this.x = x
        this.y = y
        isDown = false
        isCancelled = cancelled
        isReleasedThisFrame = true
        releasedStep = clock.step + 1
    }

    /** Forgets this frame's edges and movement. */
    internal fun beginFrame() {
        isPressedThisFrame = false
        isReleasedThisFrame = false
        deltaX = 0f
        deltaY = 0f
    }

    /**
     * Whether the finger is down or lifted in this frame, so its [position] and [worldPosition]
     * still follow the screen mapping and the camera. Once a finger has lifted in an earlier frame
     * and is only listed until a fixed step has seen the lift, both stay where it lifted.
     */
    internal val isLive: Boolean
        get() = isDown || isReleasedThisFrame

    /**
     * Computes the world position through [camera], whose screen coordinates are screen units, while the
     * finger is [isLive], and leaves it as it was after that.
     */
    internal fun endFrame(camera: Camera) {
        if (!isLive) return
        worldX = camera.worldXOf(x, y)
        worldY = camera.worldYOf(x, y)
    }

    override fun toString(): String =
        "Finger(position=$position, isDown=$isDown, isCancelled=$isCancelled, isOnTouchGamepad=$isOnTouchGamepad)"

    private fun vectorOf(x: Float, y: Float): Vec2 = if (x == 0f && y == 0f) Vec2.ZERO else Vec2(x, y)
}

/**
 * Names whether the mouse also acts as a finger, set through `AppConfig.touchSimulation`, so a game
 * made for a phone can be tried on a desktop.
 */
public enum class TouchSimulation {
    /** The mouse is the mouse. */
    NONE,

    /**
     * The mouse acts as one finger: the left button going down is the finger touching, moving with
     * the button held moves it, and the button going up lifts it. That finger drives
     * [Input.mouse] through [MouseEmulation] as on a phone, so the mouse does not follow the
     * pointer while no button is held, the other buttons and the wheel do nothing, and
     * [Input.lastUsedDevice] reads [InputDevice.TOUCH]. A second finger needs a touch screen.
     */
    MOUSE,
}
