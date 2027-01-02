package klyph.app

import klyph.event.Events
import klyph.event.MemoryWarningReceived
import klyph.input.Input
import klyph.render.Camera
import klyph.scene.SceneStack
import kotlin.time.Duration

/**
 * Opens a frame: drops the last frame's events and input edges, hands the input the top scene's
 * touch gamepad, takes in the platform's events, then starts the frame's clocks and tells
 * [lifecycle] that a frame's systems begin, unless the app went to the background while the
 * events came in.
 *
 * A frame the background cuts short ends right after its events. It advances neither [time] nor
 * the scene clocks and counts as no frame, so [time] still reads as the last frame left it. What
 * it took in stays: its events in [events] and its input edges in [input] carry over, together
 * with whatever [takeInBackground] adds, to the first frame after the return, which drops nothing
 * first, so every event and every press reaches the systems once.
 */
internal class FrameIntake(
    private val time: Time,
    private val events: Events,
    private val input: Input,
    private val scenes: SceneStack,
    private val lifecycle: AppLifecycle,
) {
    /** Whether the last frame was cut short, so its events and edges belong to the next one. */
    private var isCarrying = false

    /** Whether the events of the frame being taken in, carried or not, already hold a [MemoryWarningReceived]. */
    private var hasWarned = false

    /**
     * Opens a frame of [delta]: takes in the platform's events through [translate], computes the
     * mouse's world position through [camera], and starts [time] and the top scene's clock.
     * Returns `true` when the frame goes on to its systems, and `false`, with no clock started, when
     * the app is in the background once the events are in.
     */
    fun begin(delta: Duration, camera: Camera, translate: () -> Unit): Boolean {
        if (!isCarrying) {
            events.endFrame()
            input.beginFrame()
            hasWarned = false
        }
        // The scene the last frame's transitions left on top declares the touch gamepad of this one,
        // applied before the events so this frame's touches meet the new scene's controls.
        input.touchGamepad.declare(scenes.currentOrNull?.touchGamepad, input.lastUsedDevice)
        translate()
        publishMemoryWarning()
        input.endFrame(camera)
        if (lifecycle.isInBackground) {
            isCarrying = true
            return false
        }
        isCarrying = false
        // From here App.isActive answers for this frame's systems.
        lifecycle.beginFrame()
        time.beginFrame(delta)
        // Outside a fixed step, so delta is the frame's duration and the scene clock counts frames, not steps.
        scenes.advanceClock(time.delta)
        return true
    }

    /** Takes in the platform's events through [translate] while no frame runs, for the next frame. */
    fun takeInBackground(translate: () -> Unit) {
        translate()
        publishMemoryWarning()
    }

    /**
     * Publishes [MemoryWarningReceived] after a low memory warning, at most once in the events of a
     * frame however many warnings came, in the frame or in the background before it.
     */
    private fun publishMemoryWarning() {
        if (lifecycle.takeMemoryWarning() && !hasWarned) {
            hasWarned = true
            events.publish(MemoryWarningReceived)
        }
    }

    override fun toString(): String = "FrameIntake(isCarrying=$isCarrying, $lifecycle)"
}
