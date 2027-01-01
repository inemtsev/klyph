package klyph.platform

import klyph.platform.sdl.SDL_EVENT_FINGER_CANCELED
import klyph.platform.sdl.SDL_EVENT_FINGER_DOWN
import klyph.platform.sdl.SDL_EVENT_FINGER_MOTION
import klyph.platform.sdl.SDL_EVENT_FINGER_UP
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_ADDED
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_AXIS_MOTION
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_BUTTON_DOWN
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_BUTTON_UP
import klyph.platform.sdl.SDL_EVENT_GAMEPAD_REMOVED
import klyph.platform.sdl.SDL_EVENT_KEY_DOWN
import klyph.platform.sdl.SDL_EVENT_KEY_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_DOWN
import klyph.platform.sdl.SDL_EVENT_MOUSE_BUTTON_UP
import klyph.platform.sdl.SDL_EVENT_MOUSE_MOTION
import klyph.platform.sdl.SDL_EVENT_MOUSE_WHEEL
import klyph.platform.sdl.SDL_EVENT_QUIT
import klyph.platform.sdl.SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED
import klyph.platform.sdl.SDL_EVENT_WINDOW_FOCUS_GAINED
import klyph.platform.sdl.SDL_EVENT_WINDOW_FOCUS_LOST
import klyph.platform.sdl.SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED
import klyph.platform.sdl.SDL_EVENT_WINDOW_SAFE_AREA_CHANGED
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Drives the pump's translation with records filled by hand over a [FakeEventSource], so it runs
 * on the JVM as it does natively. The tests of what SDL itself does are in `nativeTest`.
 */
class EventPumpTest {
    private val source = FakeEventSource()
    private val screens = FakeScreens()

    /** Device [SCREEN] is a screen, every other one a trackpad, and window [WINDOW] alone has a size, 800 by 600. */
    private class FakeScreens : TouchScreens, AutoCloseable {
        var questions = 0
        var closes = 0

        override var width = 0f
            private set

        override var height = 0f
            private set

        override fun isScreen(touchId: ULong): Boolean {
            questions++
            return touchId == SCREEN.toULong()
        }

        override fun readSizeOf(windowId: UInt): Boolean {
            if (windowId != WINDOW.toUInt()) return false
            width = 800f
            height = 600f
            return true
        }

        override fun close() {
            closes++
        }

        override fun toString(): String = "FakeScreens"
    }

    private fun pump(listener: ((LifecycleSignal) -> Unit)? = null, watchesLifecycle: Boolean = false): EventPump =
        EventPump(listener, watchesLifecycle = watchesLifecycle, touchScreens = screens, source = source)

    private fun sendKey(type: Int, key: KeyCode, scancode: Scancode, isRepeat: Boolean = false) = source.send(type) {
        a = key.code.toInt()
        b = scancode.code.toInt()
        flag = isRepeat
    }

    private fun sendMotion(x: Float, y: Float, dx: Float, dy: Float, mouse: UInt = MOUSE) = source.send(SDL_EVENT_MOUSE_MOTION) {
        which = mouse.toInt()
        this.x = x
        this.y = y
        this.dx = dx
        this.dy = dy
    }

    private fun sendButton(type: Int, number: Int, x: Float = 0f, y: Float = 0f, clicks: Int = 1, mouse: UInt = MOUSE) =
        source.send(type) {
            which = mouse.toInt()
            a = number
            b = clicks
            this.x = x
            this.y = y
        }

    private fun sendWheel(x: Float, y: Float, isFlipped: Boolean = false, mouse: UInt = MOUSE) = source.send(SDL_EVENT_MOUSE_WHEEL) {
        which = mouse.toInt()
        flag = isFlipped
        this.x = x
        this.y = y
    }

    private fun sendFinger(
        type: Int,
        finger: Long,
        x: Float = 0.5f,
        y: Float = 0.5f,
        dx: Float = 0f,
        dy: Float = 0f,
        touch: Long = SCREEN,
        window: Int = WINDOW,
    ) = source.send(type) {
        touchId = touch
        fingerId = finger
        windowId = window
        this.x = x
        this.y = y
        this.dx = dx
        this.dy = dy
    }

    private fun sendGamepad(type: Int, id: UInt, control: Int = 0, value: Int = 0) = source.send(type) {
        which = id.toInt()
        a = control
        b = value
    }

    private fun sendWindow(type: Int, window: Int = WINDOW, first: Int = 0, second: Int = 0) = source.send(type) {
        windowId = window
        a = first
        b = second
    }

    /** Takes the next event of [pump] and checks that it is of [kind]. */
    private fun next(pump: EventPump, kind: PlatformEventKind) {
        assertTrue(pump.pollNext(), "Expected $kind.")
        assertEquals(kind, pump.eventKind)
    }

    /** Takes every queued event off [pump]'s source. */
    private fun drain(pump: EventPump) {
        var hasMore = true
        while (hasMore) hasMore = pump.pollNext()
    }

    @Test
    fun quitAndFocusKinds() {
        fun send() {
            source.send(SDL_EVENT_QUIT)
            sendWindow(SDL_EVENT_WINDOW_FOCUS_GAINED)
            sendWindow(SDL_EVENT_WINDOW_FOCUS_LOST)
        }
        pump().use { pump ->
            send()
            next(pump, PlatformEventKind.QUIT)
            next(pump, PlatformEventKind.WINDOW_FOCUS_GAINED)
            next(pump, PlatformEventKind.WINDOW_FOCUS_LOST)
            assertFalse(pump.pollNext())

            send()
            assertEquals(PlatformEvent.Quit, pump.pollOrNull())
            assertEquals(PlatformEvent.WindowFocusGained, pump.pollOrNull())
            assertEquals(PlatformEvent.WindowFocusLost, pump.pollOrNull())
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun keyEvents() {
        fun send() {
            sendKey(SDL_EVENT_KEY_DOWN, KeyCode.LEFT, Scancode.LEFT, isRepeat = true)
            sendKey(SDL_EVENT_KEY_UP, KeyCode.A, Scancode.A)
        }
        pump().use { pump ->
            send()
            next(pump, PlatformEventKind.KEY_DOWN)
            assertEquals(KeyCode.LEFT, pump.keyCode)
            assertEquals(Scancode.LEFT, pump.scancode)
            assertTrue(pump.isRepeat)
            next(pump, PlatformEventKind.KEY_UP)
            assertEquals(KeyCode.A, pump.keyCode)
            assertEquals(Scancode.A, pump.scancode)
            // A release leaves the repeat flag of the last press.
            assertTrue(pump.isRepeat)

            send()
            assertEquals(PlatformEvent.KeyDown(KeyCode.LEFT, isRepeat = true, scancode = Scancode.LEFT), pump.pollOrNull())
            assertEquals(PlatformEvent.KeyUp(KeyCode.A, scancode = Scancode.A), pump.pollOrNull())
        }
    }

    @Test
    fun mouseEvents() {
        fun send() {
            sendMotion(x = 1f, y = 2f, dx = 3f, dy = -4f)
            sendButton(SDL_EVENT_MOUSE_BUTTON_DOWN, number = 1, x = 5f, y = 6f, clicks = 2)
            sendButton(SDL_EVENT_MOUSE_BUTTON_UP, number = 5, x = 7f, y = 8f)
            sendWheel(x = 0.5f, y = -1f)
        }
        pump().use { pump ->
            send()
            next(pump, PlatformEventKind.MOUSE_MOVED)
            assertEquals(listOf(1f, 2f, 3f, -4f), listOf(pump.mouseX, pump.mouseY, pump.mouseDx, pump.mouseDy))
            next(pump, PlatformEventKind.MOUSE_BUTTON_DOWN)
            assertEquals(MouseButton.LEFT, pump.mouseButton)
            assertEquals(listOf(5f, 6f), listOf(pump.mouseX, pump.mouseY))
            assertEquals(2, pump.mouseClicks)
            next(pump, PlatformEventKind.MOUSE_BUTTON_UP)
            assertEquals(MouseButton.X2, pump.mouseButton)
            assertEquals(listOf(7f, 8f), listOf(pump.mouseX, pump.mouseY))
            // A release leaves the click count of the last press.
            assertEquals(2, pump.mouseClicks)
            next(pump, PlatformEventKind.MOUSE_WHEEL)
            assertEquals(listOf(0.5f, -1f), listOf(pump.mouseDx, pump.mouseDy))
            // The wheel carries no position.
            assertEquals(listOf(7f, 8f), listOf(pump.mouseX, pump.mouseY))

            send()
            assertEquals(PlatformEvent.MouseMoved(x = 1f, y = 2f, dx = 3f, dy = -4f), pump.pollOrNull())
            assertEquals(PlatformEvent.MouseButtonDown(MouseButton.LEFT, x = 5f, y = 6f, clicks = 2), pump.pollOrNull())
            assertEquals(PlatformEvent.MouseButtonUp(MouseButton.X2, x = 7f, y = 8f), pump.pollOrNull())
            assertEquals(PlatformEvent.MouseWheelScrolled(dx = 0.5f, dy = -1f), pump.pollOrNull())
        }
    }

    @Test
    fun aFlippedWheelIsFlippedBackWithoutMakingNegativeZero() {
        pump().use { pump ->
            sendWheel(x = 0f, y = 2f, isFlipped = true)
            next(pump, PlatformEventKind.MOUSE_WHEEL)
            assertEquals(0f.toBits(), pump.mouseDx.toBits())
            assertEquals(-2f, pump.mouseDy)

            sendWheel(x = -3f, y = 0f, isFlipped = true)
            // The events compare their floats with equals, which tells -0 from 0.
            assertEquals(PlatformEvent.MouseWheelScrolled(dx = 3f, dy = 0f), pump.pollOrNull())
        }
    }

    @Test
    fun unknownMouseButtonsAreSkipped() {
        fun send() {
            sendButton(SDL_EVENT_MOUSE_BUTTON_DOWN, number = 0)
            sendButton(SDL_EVENT_MOUSE_BUTTON_DOWN, number = 6)
            sendButton(SDL_EVENT_MOUSE_BUTTON_UP, number = 255)
            sendButton(SDL_EVENT_MOUSE_BUTTON_UP, number = 3, x = 1f, y = 1f)
        }
        pump().use { pump ->
            send()
            next(pump, PlatformEventKind.MOUSE_BUTTON_UP)
            assertEquals(MouseButton.RIGHT, pump.mouseButton)
            assertFalse(pump.pollNext())

            send()
            assertEquals(PlatformEvent.MouseButtonUp(MouseButton.RIGHT, x = 1f, y = 1f), pump.pollOrNull())
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun mouseEventsSdlMakesFromTouchesAreSkipped() {
        fun send() {
            sendMotion(x = 1f, y = 1f, dx = 0f, dy = 0f, mouse = TOUCH_MOUSE_ID)
            sendButton(SDL_EVENT_MOUSE_BUTTON_DOWN, number = 1, mouse = TOUCH_MOUSE_ID)
            sendButton(SDL_EVENT_MOUSE_BUTTON_UP, number = 1, mouse = TOUCH_MOUSE_ID)
            sendWheel(x = 1f, y = 1f, mouse = TOUCH_MOUSE_ID)
        }
        pump().use { pump ->
            send()
            assertFalse(pump.pollNext())
            send()
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun fingerEvents() {
        fun send() {
            sendFinger(SDL_EVENT_FINGER_DOWN, finger = -1L, x = 0.5f, y = 0.25f, dx = 0.5f, dy = 0.5f)
            sendFinger(SDL_EVENT_FINGER_MOTION, finger = 7, x = 0.75f, y = 0.5f, dx = 0.25f, dy = 0.25f)
            sendFinger(SDL_EVENT_FINGER_UP, finger = 7, x = 1f, y = 1f, dx = 0.5f, dy = 0.5f)
            sendFinger(SDL_EVENT_FINGER_CANCELED, finger = 8, x = 0f, y = 1f)
        }
        pump().use { pump ->
            send()
            next(pump, PlatformEventKind.FINGER_DOWN)
            // SDL's ids are unsigned.
            assertEquals(FingerId(ULong.MAX_VALUE), pump.fingerId)
            assertEquals(listOf(400f, 150f, 0f, 0f), listOf(pump.fingerX, pump.fingerY, pump.fingerDx, pump.fingerDy))
            next(pump, PlatformEventKind.FINGER_MOVED)
            assertEquals(FingerId(7u), pump.fingerId)
            assertEquals(listOf(600f, 300f, 200f, 150f), listOf(pump.fingerX, pump.fingerY, pump.fingerDx, pump.fingerDy))
            next(pump, PlatformEventKind.FINGER_UP)
            assertEquals(listOf(800f, 600f, 0f, 0f), listOf(pump.fingerX, pump.fingerY, pump.fingerDx, pump.fingerDy))
            next(pump, PlatformEventKind.FINGER_CANCELLED)
            assertEquals(FingerId(8u), pump.fingerId)
            assertEquals(listOf(0f, 600f), listOf(pump.fingerX, pump.fingerY))

            send()
            assertEquals(PlatformEvent.FingerDown(FingerId(ULong.MAX_VALUE), x = 400f, y = 150f), pump.pollOrNull())
            assertEquals(PlatformEvent.FingerMoved(FingerId(7u), x = 600f, y = 300f, dx = 200f, dy = 150f), pump.pollOrNull())
            assertEquals(PlatformEvent.FingerUp(FingerId(7u), x = 800f, y = 600f), pump.pollOrNull())
            assertEquals(PlatformEvent.FingerCancelled(FingerId(8u), x = 0f, y = 600f), pump.pollOrNull())
            assertEquals(1, screens.questions, "One device is asked about once.")
        }
    }

    @Test
    fun fingersOnNoScreenAreSkipped() {
        pump().use { pump ->
            sendFinger(SDL_EVENT_FINGER_DOWN, finger = 1, touch = TRACKPAD)
            sendFinger(SDL_EVENT_FINGER_UP, finger = 1, touch = TRACKPAD)
            assertFalse(pump.pollNext())
            sendFinger(SDL_EVENT_FINGER_DOWN, finger = 1, touch = TRACKPAD)
            assertNull(pump.pollOrNull())
            assertEquals(1, screens.questions)

            sendFinger(SDL_EVENT_FINGER_DOWN, finger = 1, touch = MOUSE_TOUCH_ID.toLong())
            sendFinger(SDL_EVENT_FINGER_DOWN, finger = 1, touch = PEN_TOUCH_ID.toLong())
            assertNull(pump.pollOrNull())
            assertEquals(1, screens.questions, "The touches SDL makes are not asked about.")
        }
    }

    @Test
    fun aPressOrMoveWithoutAWindowSizeIsSkippedAndALiftReadsNaN() {
        fun send() {
            sendFinger(SDL_EVENT_FINGER_DOWN, finger = 1, window = 0)
            sendFinger(SDL_EVENT_FINGER_MOTION, finger = 2, dx = 0.1f, dy = 0.1f, window = 9)
            sendFinger(SDL_EVENT_FINGER_UP, finger = 3, window = 9)
            sendFinger(SDL_EVENT_FINGER_CANCELED, finger = 4, window = 0)
        }
        pump().use { pump ->
            send()
            next(pump, PlatformEventKind.FINGER_UP)
            assertEquals(FingerId(3u), pump.fingerId)
            assertTrue(pump.fingerX.isNaN() && pump.fingerY.isNaN())
            next(pump, PlatformEventKind.FINGER_CANCELLED)
            assertTrue(pump.fingerX.isNaN() && pump.fingerY.isNaN())
            assertFalse(pump.pollNext())

            send()
            assertEquals(PlatformEvent.FingerUp(FingerId(3u), x = Float.NaN, y = Float.NaN), pump.pollOrNull())
            assertEquals(PlatformEvent.FingerCancelled(FingerId(4u), x = Float.NaN, y = Float.NaN), pump.pollOrNull())
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun gamepadEvents() {
        // SDL's ids are unsigned, so one past Int's range must come through as it is.
        val id = UInt.MAX_VALUE - 1u
        source.gamepadNames[id] = "Pad"
        fun send() {
            sendGamepad(SDL_EVENT_GAMEPAD_ADDED, id)
            sendGamepad(SDL_EVENT_GAMEPAD_BUTTON_DOWN, id, control = GamepadButton.EAST.index)
            sendGamepad(SDL_EVENT_GAMEPAD_BUTTON_UP, id, control = GamepadButton.START.index)
            sendGamepad(SDL_EVENT_GAMEPAD_AXIS_MOTION, id, control = GamepadAxis.LEFT_Y.index, value = -32768)
            sendGamepad(SDL_EVENT_GAMEPAD_AXIS_MOTION, id, control = GamepadAxis.RIGHT_X.index, value = 32767)
            sendGamepad(SDL_EVENT_GAMEPAD_REMOVED, id)
        }
        pump().use { pump ->
            send()
            next(pump, PlatformEventKind.GAMEPAD_CONNECTED)
            assertEquals(GamepadId(id), pump.gamepadId)
            assertEquals("Pad", pump.gamepadName)
            assertEquals("EventPump(gamepads=1)", pump.toString())
            next(pump, PlatformEventKind.GAMEPAD_BUTTON_DOWN)
            assertEquals(GamepadId(id), pump.gamepadId)
            assertEquals(GamepadButton.EAST, pump.gamepadButton)
            next(pump, PlatformEventKind.GAMEPAD_BUTTON_UP)
            assertEquals(GamepadButton.START, pump.gamepadButton)
            next(pump, PlatformEventKind.GAMEPAD_AXIS_MOVED)
            assertEquals(GamepadAxis.LEFT_Y, pump.gamepadAxis)
            assertEquals(-1f, pump.gamepadAxisValue)
            next(pump, PlatformEventKind.GAMEPAD_AXIS_MOVED)
            assertEquals(GamepadAxis.RIGHT_X, pump.gamepadAxis)
            assertEquals(1f, pump.gamepadAxisValue)
            next(pump, PlatformEventKind.GAMEPAD_DISCONNECTED)
            assertEquals(GamepadId(id), pump.gamepadId)
            assertEquals("EventPump(gamepads=0)", pump.toString())

            send()
            assertEquals(PlatformEvent.GamepadConnected(GamepadId(id), "Pad"), pump.pollOrNull())
            assertEquals(PlatformEvent.GamepadButtonDown(GamepadId(id), GamepadButton.EAST), pump.pollOrNull())
            assertEquals(PlatformEvent.GamepadButtonUp(GamepadId(id), GamepadButton.START), pump.pollOrNull())
            assertEquals(PlatformEvent.GamepadAxisMoved(GamepadId(id), GamepadAxis.LEFT_Y, -1f), pump.pollOrNull())
            assertEquals(PlatformEvent.GamepadAxisMoved(GamepadId(id), GamepadAxis.RIGHT_X, 1f), pump.pollOrNull())
            assertEquals(PlatformEvent.GamepadDisconnected(GamepadId(id)), pump.pollOrNull())
        }
    }

    @Test
    fun aGamepadIsOpenedOnceAndClosedOnlyWhenOpen() {
        source.gamepadNames[1u] = "Pad"
        pump().use { pump ->
            sendGamepad(SDL_EVENT_GAMEPAD_ADDED, 1u)
            sendGamepad(SDL_EVENT_GAMEPAD_ADDED, 1u)
            // One that cannot be opened reports nothing, and neither does its removal.
            sendGamepad(SDL_EVENT_GAMEPAD_ADDED, 2u)
            sendGamepad(SDL_EVENT_GAMEPAD_REMOVED, 2u)
            next(pump, PlatformEventKind.GAMEPAD_CONNECTED)
            assertFalse(pump.pollNext())

            sendGamepad(SDL_EVENT_GAMEPAD_ADDED, 1u)
            sendGamepad(SDL_EVENT_GAMEPAD_REMOVED, 3u)
            assertNull(pump.pollOrNull())
            assertEquals(listOf("turnOffTouchEmulation", "openGamepad 1"), source.calls)
        }
    }

    @Test
    fun windowEvents() {
        source.densities[WINDOW.toUInt()] = 2f
        source.safeAreas[WINDOW.toUInt()] = listOf(1, 2, 3, 4)
        fun send() {
            sendWindow(SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED, first = 640, second = 480)
            sendWindow(SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED)
            sendWindow(SDL_EVENT_WINDOW_SAFE_AREA_CHANGED)
            // A window that is gone.
            sendWindow(SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED, window = 9)
            sendWindow(SDL_EVENT_WINDOW_SAFE_AREA_CHANGED, window = 9)
        }
        pump().use { pump ->
            send()
            next(pump, PlatformEventKind.WINDOW_RESIZED)
            assertEquals(listOf(640, 480), listOf(pump.pixelWidth, pump.pixelHeight))
            next(pump, PlatformEventKind.WINDOW_DENSITY_CHANGED)
            assertEquals(2f, pump.pixelDensity)
            next(pump, PlatformEventKind.WINDOW_SAFE_AREA_CHANGED)
            assertEquals(listOf(1, 2, 3, 4), listOf(pump.safeAreaX, pump.safeAreaY, pump.safeAreaWidth, pump.safeAreaHeight))
            assertFalse(pump.pollNext())
            // The skipped events leave the values as they were.
            assertEquals(2f, pump.pixelDensity)
            assertEquals(listOf(1, 2, 3, 4), listOf(pump.safeAreaX, pump.safeAreaY, pump.safeAreaWidth, pump.safeAreaHeight))

            send()
            assertEquals(PlatformEvent.WindowResized(pixelWidth = 640, pixelHeight = 480), pump.pollOrNull())
            assertEquals(PlatformEvent.WindowDensityChanged(2f), pump.pollOrNull())
            assertEquals(PlatformEvent.WindowSafeAreaChanged(x = 1, y = 2, width = 3, height = 4), pump.pollOrNull())
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun eventsNoPollModelsAreSkipped() {
        pump().use { pump ->
            source.send(FakeEventSource.WAKE_UP)
            assertFalse(pump.pollNext())
            source.send(FakeEventSource.WAKE_UP)
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun theTimestampIsTheOneOfTheEventReturned() {
        pump().use { pump ->
            source.send(SDL_EVENT_QUIT, timestamp = 1_700_000_001L)
            source.send(FakeEventSource.WAKE_UP, timestamp = 1_800_000_000L)
            next(pump, PlatformEventKind.QUIT)
            assertEquals(1_700_000_001.nanoseconds, pump.timestamp)
            assertFalse(pump.pollNext())
            assertEquals(1_700_000_001.nanoseconds, pump.timestamp)
        }
    }

    @Test
    fun aNewPumpTurnsTouchEmulationOffAndWatchesOnlyWithAListener() {
        pump(watchesLifecycle = true).close()
        pump(listener = {}, watchesLifecycle = false).close()
        assertEquals(listOf("turnOffTouchEmulation", "close", "turnOffTouchEmulation", "close"), source.calls)
        source.calls.clear()
        pump(listener = {}, watchesLifecycle = true).use {
            assertEquals(listOf("addLifecycleWatch", "turnOffTouchEmulation"), source.calls)
        }
    }

    @Test
    fun theListenerGetsEachSignal() {
        val signals = mutableListOf<LifecycleSignal>()
        pump({ signals += it }, watchesLifecycle = true).use {
            for (signal in LifecycleSignal.entries) source.relay?.deliver(signal)
            assertEquals<List<LifecycleSignal>>(LifecycleSignal.entries.toList(), signals)
        }
    }

    @Test
    fun theListenersExceptionIsThrownFromThePollThatWasRunning() {
        val failure = IllegalStateException("The save folder is full.")
        fun signalDuringThePoll() {
            source.duringNextPump = { source.relay?.deliver(LifecycleSignal.LOW_MEMORY) }
        }
        pump({ throw failure }, watchesLifecycle = true).use { pump ->
            signalDuringThePoll()
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.pollNext() })
            // Thrown once, and the wake-up event is skipped.
            assertFalse(pump.pollNext())

            signalDuringThePoll()
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.pollOrNull() })
            assertNull(pump.pollOrNull())

            signalDuringThePoll()
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.waitOrNull(1.seconds) })
            assertTrue(source.waits.isEmpty(), "A failure kept before the wait is thrown without waiting.")
        }
    }

    @Test
    fun aFailureInTheMiddleOfAWaitIsThrownOnceTheWaitReturns() {
        val failure = IllegalStateException("The save folder is full.")
        var signals = 0
        pump({ signals++; throw failure }, watchesLifecycle = true).use { pump ->
            // The poll that waitOrNull starts with finds nothing; the signals come during the wait.
            source.duringNextPump = {
                source.duringNextPump = {
                    source.relay?.deliver(LifecycleSignal.WILL_ENTER_BACKGROUND)
                    source.relay?.deliver(LifecycleSignal.DID_ENTER_BACKGROUND)
                }
            }
            assertSame(failure, assertFailsWith<IllegalStateException> { pump.waitOrNull(Duration.INFINITE) })
            assertEquals(listOf(-1), source.waits)
            assertEquals(2, signals)
            // The first failure alone is kept, and it queued one wake-up event.
            assertEquals(1, source.calls.count { it == "queueWakeUp" })
            assertNull(pump.pollOrNull())
        }
    }

    @Test
    fun waitRejectsANegativeTimeout() {
        pump().use { pump ->
            val failure = assertFailsWith<IllegalArgumentException> { pump.waitOrNull((-1).milliseconds) }
            assertEquals("Timeout -1ms is negative.", failure.message)
        }
    }

    @Test
    fun aQueuedEventIsReturnedWithoutWaiting() {
        pump().use { pump ->
            source.send(SDL_EVENT_QUIT)
            assertEquals(PlatformEvent.Quit, pump.waitOrNull(Duration.ZERO))
            assertNull(pump.waitOrNull(Duration.ZERO))
            assertTrue(source.waits.isEmpty())
        }
    }

    @Test
    fun anInfiniteWaitGoesOnPastEventsNoPollModels() {
        pump().use { pump ->
            source.duringNextPump = {
                source.duringNextPump = {
                    source.send(FakeEventSource.WAKE_UP)
                    source.send(SDL_EVENT_QUIT)
                }
            }
            assertEquals(PlatformEvent.Quit, pump.waitOrNull(Duration.INFINITE))
            assertEquals(listOf(-1, -1), source.waits)
        }
    }

    @Test
    fun aFiniteWaitAsksForTheTimeLeftAndAtLeastAMillisecond() {
        pump().use { pump ->
            // The source finds nothing, so the wait ends at once, as when SDL's runs out.
            assertNull(pump.waitOrNull(60.seconds))
            assertEquals(1, source.waits.size)
            assertTrue(source.waits.single() in 1..60_000, "Waited ${source.waits.single()} ms.")

            source.waits.clear()
            // The time can be up before the wait starts, so try until one does.
            repeat(1_000) { if (source.waits.isEmpty()) assertNull(pump.waitOrNull(900.microseconds)) }
            assertEquals(listOf(1), source.waits)
        }
    }

    @Test
    fun rumbleReachesOnlyTheGamepadsWithMotors() {
        source.gamepadNames[1u] = "Rumbles"
        source.gamepadNames[2u] = "Does not"
        source.gamepadNames[3u] = "Rumbles too"
        source.rumblingIds += 1u
        source.rumblingIds += 3u
        pump().use { pump ->
            for (id in 1u..3u) sendGamepad(SDL_EVENT_GAMEPAD_ADDED, id)
            drain(pump)
            source.calls.clear()

            pump.rumbleGamepads(0f)
            pump.rumbleGamepads(0.000001f)
            assertTrue(source.calls.isEmpty())
            pump.rumbleGamepads(1f)
            assertEquals(listOf("rumbleGamepad 1 65535 100", "rumbleGamepad 3 65535 100"), source.calls)
            assertFailsWith<IllegalArgumentException> { pump.rumbleGamepads(2f) }

            sendGamepad(SDL_EVENT_GAMEPAD_REMOVED, 1u)
            drain(pump)
            source.calls.clear()
            pump.rumbleGamepads(1f)
            assertEquals(listOf("rumbleGamepad 3 65535 100"), source.calls)

            pump.close()
            source.calls.clear()
            pump.rumbleGamepads(1f)
            assertTrue(source.calls.isEmpty())
        }
    }

    @Test
    fun manyGamepadsKeepTheirOrderAsOthersGo() {
        val ids = (1u..9u).toList()
        for (id in ids) source.gamepadNames[id] = "Pad $id"
        source.rumblingIds += listOf(2u, 5u, 9u)
        pump().use { pump ->
            for (id in ids) sendGamepad(SDL_EVENT_GAMEPAD_ADDED, id)
            sendGamepad(SDL_EVENT_GAMEPAD_REMOVED, 1u)
            sendGamepad(SDL_EVENT_GAMEPAD_REMOVED, 5u)
            sendGamepad(SDL_EVENT_GAMEPAD_ADDED, 5u)
            drain(pump)
            assertEquals("EventPump(gamepads=8)", pump.toString())
            source.calls.clear()
            pump.rumbleGamepads(1f)
            assertEquals(listOf("rumbleGamepad 2 65535 100", "rumbleGamepad 9 65535 100", "rumbleGamepad 5 65535 100"), source.calls)
            source.calls.clear()
        }
        assertEquals(listOf(2u, 3u, 4u, 6u, 7u, 8u, 9u, 5u).map { "closeGamepad $it" } + "close", source.calls)
    }

    @Test
    fun closingTwiceClosesEverythingOnce() {
        source.gamepadNames[5u] = "Pad"
        val pump = pump(listener = {}, watchesLifecycle = true)
        sendGamepad(SDL_EVENT_GAMEPAD_ADDED, 5u)
        assertTrue(pump.pollNext())
        source.calls.clear()
        pump.close()
        pump.close()
        assertEquals(listOf("removeLifecycleWatch", "closeGamepad 5", "close"), source.calls)
        assertEquals(1, screens.closes)
        assertEquals("EventPump(gamepads=0)", pump.toString())
    }

    private companion object {
        const val SCREEN: Long = 42L
        const val TRACKPAD: Long = 43L
        const val WINDOW: Int = 1
        const val MOUSE: UInt = 1u
    }
}
