package klyph.input

import klyph.event.Events
import klyph.platform.FingerId
import klyph.platform.PlatformEvent
import klyph.render.Camera
import klyph.render.ScreenMapping
import klyph.render.lookAt
import klyph.render.update
import kotlin.time.Duration

/** What [FingerInputTest] and `FingerInputAllocationTest` share: the input they feed and the calls that feed it. */
open class FingerInputHarness {
    internal val events = Events()
    internal val camera = Camera(zoom = 1f, viewportWidth = 800f, viewportHeight = 600f).apply { lookAt(400f, 300f) }
    /** The window, 800 by 600 points at density 1, mapped onto screen units that are points. */
    internal val screen = ScreenMapping().apply { update(pixelWidth = 800, pixelHeight = 600, pixelDensity = 1f) }
    internal var input = Input(events, screen = screen)

    /** The platform's clock for the events of the next [frame], which counts the clicks of the mouse a finger drives. */
    internal var now = Duration.ZERO

    /** Runs one frame's input update with [platformEvents], dropping the last frame's events first, as `FrameIntake` does. */
    internal fun frame(vararg platformEvents: PlatformEvent) = frameOf(platformEvents)

    /** Runs one frame as [frame] does, with an array made beforehand, so the call makes no object. */
    internal fun frameOf(platformEvents: Array<out PlatformEvent>) {
        events.endFrame()
        input.beginFrame()
        for (event in platformEvents) input.handle(event, now)
        input.endFrame(camera)
    }

    internal fun down(id: Int, x: Float, y: Float) = PlatformEvent.FingerDown(FingerId(id.toULong()), x = x, y = y)

    internal fun move(id: Int, x: Float, y: Float, dx: Float, dy: Float) =
        PlatformEvent.FingerMoved(FingerId(id.toULong()), x = x, y = y, dx = dx, dy = dy)
}
