package klyph.input

import klyph.event.Events
import klyph.event.FingerMoved
import klyph.event.FingerPressed
import klyph.event.FingerReleased
import klyph.event.MouseButtonPressed
import klyph.math.Vec2
import klyph.platform.FingerId
import klyph.platform.GamepadAxis
import klyph.platform.GamepadButton
import klyph.platform.GamepadId
import klyph.platform.KeyCode
import klyph.platform.MouseButton
import klyph.platform.PlatformEvent
import klyph.platform.Scancode
import klyph.render.Camera
import klyph.render.ScreenMapping
import klyph.render.update
import klyph.render.lookAt
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * Fingers and the device the player used last, driven as the frame loop drives [Input];
 * [MouseEmulationTest] covers the mouse they drive.
 */
class FingerInputTest {
    private val events = Events()
    private val camera = Camera(zoom = 1f, viewportWidth = 800f, viewportHeight = 600f).apply { lookAt(400f, 300f) }
    /** The window, 800 by 600 points at density 1, mapped onto screen units that are points. */
    private val screen = ScreenMapping().apply { update(pixelWidth = 800, pixelHeight = 600, pixelDensity = 1f) }
    private var input = Input(events, screen = screen)

    /** The platform's clock for the events of the next [frame], which counts the clicks of the mouse a finger drives. */
    private var now = Duration.ZERO

    /** Runs one frame's input update with [platformEvents], dropping the last frame's events first, as `FrameIntake` does. */
    private fun frame(vararg platformEvents: PlatformEvent) = frameOf(platformEvents)

    /** Runs one frame as [frame] does, with an array made beforehand, so the call makes no object. */
    private fun frameOf(platformEvents: Array<out PlatformEvent>) {
        events.endFrame()
        input.beginFrame()
        for (event in platformEvents) input.handle(event, now)
        input.endFrame(camera)
    }

    /** Runs one fixed step and returns what [read] answers inside it. */
    private fun <T> step(read: () -> T): T {
        input.beginFixedStep()
        try {
            return read()
        } finally {
            input.endFixedStep()
        }
    }

    private fun down(id: Int, x: Float, y: Float) = PlatformEvent.FingerDown(FingerId(id.toULong()), x = x, y = y)

    private fun move(id: Int, x: Float, y: Float, dx: Float, dy: Float) =
        PlatformEvent.FingerMoved(FingerId(id.toULong()), x = x, y = y, dx = dx, dy = dy)

    private fun up(id: Int, x: Float, y: Float) = PlatformEvent.FingerUp(FingerId(id.toULong()), x = x, y = y)

    private fun cancel(id: Int, x: Float, y: Float) = PlatformEvent.FingerCancelled(FingerId(id.toULong()), x = x, y = y)

    private inline fun <reified T : Any> published(): List<T> {
        val list = mutableListOf<T>()
        events.forEach<T> { list += it }
        return list
    }

    @Test
    fun aTouchAddsAFingerThatMovesAndKeepsItsEdgesForOneFrame() {
        frame(down(1, 10f, 20f))
        val finger = input.fingers.single()
        assertTrue(finger.isDown)
        assertTrue(finger.isJustPressed)
        assertFalse(finger.isJustReleased)
        assertEquals(Vec2(10f, 20f), finger.position)
        // The camera shows world (0, 0) at the window's top-left corner.
        assertEquals(Vec2(10f, 20f), finger.worldPosition)
        assertEquals(listOf(FingerPressed(finger, x = 10f, y = 20f)), published<FingerPressed>())
        assertEquals("Finger(position=Vec2(10.0, 20.0), isDown=true, isCancelled=false)", finger.toString())

        frame()
        assertFalse(finger.isJustPressed)
        assertTrue(finger.isDown)

        frame(move(1, 15f, 18f, 5f, -2f), move(1, 20f, 18f, 5f, 0f))
        assertEquals(Vec2(20f, 18f), finger.position)
        assertEquals(Vec2(10f, -2f), finger.delta)
        assertEquals(
            listOf(FingerMoved(finger, x = 15f, y = 18f, dx = 5f, dy = -2f), FingerMoved(finger, x = 20f, y = 18f, dx = 5f, dy = 0f)),
            published<FingerMoved>(),
        )
        val position = finger.position
        frame()
        assertSame(position, finger.position)
        assertEquals(Vec2.ZERO, finger.delta)
    }

    @Test
    fun theWorldPositionFollowsTheCameraWhileTheFingerIsStill() {
        frame(down(1, 100f, 50f))
        camera.zoom = 2f
        camera.lookAt(200f, 150f)
        frame()
        assertEquals(Vec2(50f, 25f), input.fingers.single().worldPosition)
    }

    @Test
    fun aLiftedFingerKeepsTheWorldPositionWhereItLifted() {
        frame(down(1, 100f, 50f))
        frame(up(1, 100f, 50f))
        val finger = input.fingers.single()
        assertEquals(Vec2(100f, 50f), finger.worldPosition)
        camera.lookAt(800f, 300f)
        // No step has seen the lift, so the finger is still listed.
        frame()
        assertEquals(listOf(finger), input.fingers)
        assertEquals(Vec2(100f, 50f), finger.worldPosition, "The camera's move does not carry the lifted finger along.")
    }

    @Test
    fun fingersAreListedOldestTouchFirst() {
        frame(down(5, 0f, 0f))
        frame(down(3, 10f, 0f), down(9, 20f, 0f))
        assertEquals(listOf(0f, 10f, 20f), input.fingers.map { it.position.x })
        frame(up(3, 10f, 0f))
        step { }
        frame(down(3, 30f, 0f))
        assertEquals(listOf(0f, 20f, 30f), input.fingers.map { it.position.x }, "A lifted finger's id may come back as a new touch.")
    }

    @Test
    fun aTapInsideOneFrameIsListedOnceWithBothEdges() {
        frame(down(1, 10f, 10f), up(1, 12f, 10f))
        val finger = input.fingers.single()
        assertFalse(finger.isDown)
        assertTrue(finger.isJustPressed)
        assertTrue(finger.isJustReleased)
        assertEquals(Vec2(12f, 10f), finger.position)
        assertEquals(listOf(FingerReleased(finger, x = 12f, y = 10f, isCancelled = false)), published<FingerReleased>())
        assertEquals(true to true, step { finger.isJustPressed to finger.isJustReleased })
        // A frame and a step have both seen the lift.
        frame()
        assertTrue(input.fingers.isEmpty())
    }

    @Test
    fun aTapInAFrameWithoutAStepIsSeenByTheNextFramesStep() {
        frame(down(1, 10f, 10f), up(1, 10f, 10f))
        // That frame ran no step, so the finger stays a frame longer, up and no longer just released.
        frame()
        val finger = input.fingers.single()
        assertFalse(finger.isDown)
        assertFalse(finger.isJustPressed)
        assertFalse(finger.isJustReleased)
        assertEquals(true to true, step { finger.isJustPressed to finger.isJustReleased })
        assertEquals(false to false, step { finger.isJustPressed to finger.isJustReleased })
        frame()
        assertTrue(input.fingers.isEmpty())
    }

    @Test
    fun edgesCountFixedStepsInsideFixedUpdate() {
        frame(down(1, 0f, 0f))
        val finger = input.fingers.single()
        assertEquals(true to false, step { finger.isJustPressed to finger.isJustReleased })
        assertEquals(false to false, step { finger.isJustPressed to finger.isJustReleased }, "A frame's second step does not see it again.")
        // Outside the step the frame's edge still reads.
        assertTrue(finger.isJustPressed)
        frame(up(1, 0f, 0f))
        frame()
        frame()
        assertEquals(1, input.fingers.size, "No step has seen the lift yet.")
        assertEquals(false to true, step { finger.isJustPressed to finger.isJustReleased })
        assertEquals(false to false, step { finger.isJustPressed to finger.isJustReleased })
        frame()
        assertTrue(input.fingers.isEmpty())
    }

    @Test
    fun tenFingersAreTrackedAndAnEleventhIsIgnored() {
        frame(*Array(11) { down(it + 1, it * 10f, 0f) })
        assertEquals(10, input.fingers.size)
        assertEquals(10, published<FingerPressed>().size)
        assertTrue(input.toString().endsWith("fingersDown=10)"), input.toString())
        // The eleventh stays ignored for as long as it is down.
        frame(move(11, 500f, 500f, 1f, 1f), up(11, 500f, 500f))
        assertTrue(published<FingerMoved>().isEmpty())
        assertTrue(published<FingerReleased>().isEmpty())
        frame(up(1, 0f, 0f), down(12, 300f, 0f))
        assertEquals(11, input.fingers.size, "The lifted finger is listed for the frame it lifted in.")
        assertEquals(Vec2(300f, 0f), input.fingers.last().position)
        assertEquals(10, input.fingers.count { it.isDown })
    }

    @Test
    fun losingFocusCancelsEveryFinger() {
        frame(down(1, 0f, 0f), down(2, 10f, 0f))
        frame(PlatformEvent.WindowFocusLost)
        assertTrue(input.fingers.all { !it.isDown && it.isCancelled && it.isJustReleased })
        assertEquals(2, published<FingerReleased>().count { it.isCancelled })
        assertFalse(input.mouse.isDown(MouseButton.LEFT))
        // The system's own cancel for the same touches finds no finger down.
        frame(cancel(1, 0f, 0f))
        assertTrue(published<FingerReleased>().isEmpty())
    }

    @Test
    fun aKeptFingerReadsAsLiftedForever() {
        frame(down(1, 10f, 10f))
        val finger = input.fingers.single()
        frame(move(1, 30f, 40f, 20f, 30f), up(1, 30f, 40f))
        step { }
        frame()
        assertTrue(input.fingers.isEmpty())
        repeat(3) {
            frame(down(2, 200f, 200f), up(2, 200f, 200f))
            step { }
        }
        assertFalse(finger.isDown)
        assertFalse(finger.isCancelled)
        assertFalse(finger.isJustPressed)
        assertFalse(finger.isJustReleased)
        assertEquals(false to false, step { finger.isJustPressed to finger.isJustReleased })
        assertEquals(Vec2(30f, 40f), finger.position)
        assertEquals(Vec2(30f, 40f), finger.worldPosition)
        assertEquals(Vec2.ZERO, finger.delta)
    }

    @Test
    fun aSecondTouchWithAnIdAlreadyDownIsIgnored() {
        frame(down(1, 10f, 10f))
        val finger = input.fingers.single()
        frame(down(1, 50f, 50f))
        assertEquals(listOf(finger), input.fingers)
        assertEquals(Vec2(10f, 10f), finger.position)
        assertTrue(published<FingerPressed>().isEmpty())
        assertTrue(published<MouseButtonPressed>().isEmpty())
        assertEquals(Vec2(10f, 10f), input.mouse.position)
    }

    @Test
    fun aFingerWithNoPositionIsIgnoredAndALiftWithNoneStaysPut() {
        frame(down(1, 10f, 20f))
        val finger = input.fingers.single()
        frame(move(1, Float.NaN, Float.NaN, 0f, 0f), up(1, Float.NaN, Float.NaN))
        assertTrue(published<FingerMoved>().isEmpty())
        assertEquals(Vec2(10f, 20f), finger.position)
        assertEquals(listOf(FingerReleased(finger, x = 10f, y = 20f, isCancelled = false)), published<FingerReleased>())
        step { }
        frame(down(2, Float.NaN, Float.NaN))
        assertTrue(input.fingers.isEmpty())
        assertTrue(published<FingerPressed>().isEmpty())
    }

    @OptIn(ExperimentalNativeApi::class)
    @Test
    fun theLastUsedDeviceStartsWithThePlatform() {
        val phone = Platform.osFamily == OsFamily.IOS
        assertEquals(if (phone) InputDevice.TOUCH else InputDevice.KEYBOARD_MOUSE, Input().lastUsedDevice)
        assertEquals(InputDevice.TOUCH, Input(touchSimulation = TouchSimulation.MOUSE).lastUsedDevice)
    }

    @Test
    fun theLastUsedDeviceFollowsPressesAndNotMouseMovement() {
        val pad = GamepadId(4u)
        frame(PlatformEvent.GamepadConnected(pad, "Pad"), PlatformEvent.GamepadButtonDown(pad, GamepadButton.SOUTH))
        assertEquals(InputDevice.GAMEPAD, input.lastUsedDevice)
        frame(PlatformEvent.MouseMoved(10f, 10f, 10f, 10f))
        assertEquals(InputDevice.GAMEPAD, input.lastUsedDevice, "Moving the mouse alone changes nothing.")
        frame(PlatformEvent.KeyDown(KeyCode(0u), isRepeat = false, scancode = Scancode.A))
        assertEquals(InputDevice.KEYBOARD_MOUSE, input.lastUsedDevice)

        frame(
            PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.LEFT_X, 0.1f),
            PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.RIGHT_TRIGGER, 1f),
        )
        assertEquals(InputDevice.KEYBOARD_MOUSE, input.lastUsedDevice, "A stick inside the dead zone and a trigger change nothing.")
        frame(PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.LEFT_X, 0.6f))
        assertEquals(InputDevice.GAMEPAD, input.lastUsedDevice, "A stick pushed past the dead zone counts.")

        frame(PlatformEvent.MouseWheelScrolled(0f, 1f))
        assertEquals(InputDevice.KEYBOARD_MOUSE, input.lastUsedDevice)
        frame(PlatformEvent.GamepadButtonDown(pad, GamepadButton.EAST))
        frame(PlatformEvent.KeyDown(KeyCode(0u), isRepeat = true, scancode = Scancode.A))
        assertEquals(InputDevice.GAMEPAD, input.lastUsedDevice, "Key repeat is no new press.")
        frame(PlatformEvent.MouseButtonDown(MouseButton.RIGHT, 5f, 5f, clicks = 1))
        assertEquals(InputDevice.KEYBOARD_MOUSE, input.lastUsedDevice)

        frame(down(1, 50f, 50f))
        assertEquals(InputDevice.TOUCH, input.lastUsedDevice)
        assertTrue(input.mouse.isJustPressed(MouseButton.LEFT), "The finger clicked the emulated mouse, which counts as touch.")
        frame(PlatformEvent.MouseMoved(60f, 60f, 10f, 10f))
        assertEquals(InputDevice.TOUCH, input.lastUsedDevice)
    }

    @Test
    fun eitherStickCountsOnceAsItLeavesTheDeadZone() {
        val pad = GamepadId(4u)
        frame(PlatformEvent.GamepadConnected(pad, "Pad"))
        frame(PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.RIGHT_Y, 0.8f))
        assertEquals(InputDevice.GAMEPAD, input.lastUsedDevice, "The right stick counts too.")
        frame(PlatformEvent.KeyDown(KeyCode(0u), isRepeat = false, scancode = Scancode.A))
        frame(PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.RIGHT_X, 0.5f), PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.RIGHT_Y, 1f))
        assertEquals(InputDevice.KEYBOARD_MOUSE, input.lastUsedDevice, "A stick already past the dead zone does not count again.")
        frame(PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.RIGHT_X, 0f), PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.RIGHT_Y, 0f))
        frame(PlatformEvent.GamepadAxisMoved(pad, GamepadAxis.RIGHT_X, -0.7f))
        assertEquals(InputDevice.GAMEPAD, input.lastUsedDevice, "Back inside and out again counts.")
    }

    /**
     * Frames with fingers held, read every frame, and frames with fingers moving make no object in
     * [Input] beyond the [FingerMoved] events, whose cost the same publishing alone gives. The count
     * is the garbage collector's, as in klyph-physics' `AllocationTest`. The mouse emulation is off,
     * since the mouse makes its own vectors when it moves, as a real mouse does.
     */
    @Test
    fun heldAndMovingFingersAllocateNothing() {
        input = Input(events, mouseEmulation = MouseEmulation.NONE, screen = screen)
        frame(down(1, 10f, 10f), down(2, 20f, 20f), down(3, 30f, 30f))
        val frames = 2_000
        val none = emptyArray<PlatformEvent>()
        var pressedInStep = 0
        fun held() {
            repeat(frames) {
                frameOf(none)
                input.beginFixedStep()
                if (input.fingers[0].isJustPressed) pressedInStep++
                input.endFixedStep()
                for (i in 0 until input.fingers.size) {
                    val finger = input.fingers[i]
                    finger.position
                    finger.worldPosition
                    finger.delta
                }
            }
        }
        held()
        val heldCount = allocationsOf { held() }
        assertTrue(heldCount < frames / 10, "$frames frames with fingers held made $heldCount objects.")

        val there = Array(3) { move(it + 1, 100f, 100f, 1f, 1f) }
        val back = Array(3) { move(it + 1, 10f, 10f, -1f, -1f) }
        fun moving() {
            repeat(frames) { index ->
                frameOf(if (index % 2 == 0) there else back)
                input.beginFixedStep()
                if (input.fingers[0].isJustPressed) pressedInStep++
                input.endFixedStep()
            }
        }
        val finger = input.fingers[0]
        fun publishing() {
            repeat(frames) {
                events.endFrame()
                repeat(3) { events.publish(FingerMoved(finger, x = 1f, y = 1f, dx = 1f, dy = 1f)) }
            }
        }
        moving()
        publishing()
        val events = allocationsOf { publishing() }
        val movingCount = allocationsOf { moving() } - events
        assertTrue(movingCount < frames / 10, "$frames frames with three fingers moving made $movingCount objects beyond their events.")
        // The touches of the first frame, which ran no step, reached the first step and no other.
        assertEquals(1, pressedInStep)
    }

    @OptIn(NativeRuntimeApi::class, ExperimentalStdlibApi::class)
    private fun allocationsOf(block: () -> Unit): Long {
        val interval = GC.regularGCInterval
        val target = GC.targetHeapBytes
        val autotune = GC.autotune
        GC.autotune = false
        GC.regularGCInterval = 24.hours
        GC.targetHeapBytes = 1L shl 34
        try {
            GC.collect()
            val before = checkNotNull(GC.lastGCInfo)
            val keptBefore = before.sweepStatistics.values.sumOf { it.keptCount }
            block()
            GC.collect()
            val after = checkNotNull(GC.lastGCInfo)
            assertTrue(after.epoch == before.epoch + 1, "A collection ran while the block did, so it allocated.")
            val swept = after.sweepStatistics.values.sumOf { it.sweptCount }
            val keptAfter = after.sweepStatistics.values.sumOf { it.keptCount }
            return swept + (keptAfter - keptBefore)
        } finally {
            GC.regularGCInterval = interval
            GC.targetHeapBytes = target
            GC.autotune = autotune
        }
    }
}
