package klyph.app

import klyph.entity.Commands
import klyph.entity.World
import klyph.event.Events
import klyph.input.Input
import klyph.input.TouchSimulation
import klyph.input.touchGamepadSpecOf
import klyph.math.Rect
import klyph.platform.FingerId
import klyph.platform.GamepadButton
import klyph.platform.PlatformEvent
import klyph.render.Camera
import klyph.render.ScreenMapping
import klyph.scene.Scene
import klyph.scene.SceneHost
import klyph.scene.SceneStack
import klyph.scene.buildScene
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * The touch gamepad the frame intake hands the input: the top scene's declaration, else the app's,
 * across pushes and pops of real scenes, as `FrameLoop.frame` opens its frames.
 */
class TouchGamepadSceneTest {
    private val events = Events()
    private val screen = ScreenMapping().apply {
        update(pixelWidth = 800, pixelHeight = 400, pixelDensity = 1f, area = Rect(0f, 0f, 800f, 400f))
    }
    private val input = Input(events, touchSimulation = TouchSimulation.MOUSE, screen = screen)
    private val scenes = SceneStack()
    private val time = Time(fixedRate = 60)
    private val intake = FrameIntake(time, events, input, scenes, AppLifecycle(save = {}, suspend = {}, audio = SilentSwitch))
    private val camera = Camera(viewportWidth = 800f, viewportHeight = 400f)
    private val host = object : SceneHost {
        override val world = World()
        override val commands = Commands(world)
        override fun enter(scene: Scene) = Unit
        override fun exit(scene: Scene) = Unit
    }

    private fun frame(vararg platformEvents: PlatformEvent) {
        intake.begin(16.milliseconds, camera) { for (event in platformEvents) input.handle(event) }
        time.endFrame()
        scenes.applyTransitions(host)
    }

    @Test
    fun theTopScenesPadWinsOverTheAppsAndAPushedSceneWithoutOneShowsTheApps() {
        val play = buildScene("play") {
            addTouchGamepad {
                leftStick()
                button(GamepadButton.SOUTH, label = "JUMP")
                button(GamepadButton.START)
            }
        }
        val pause = buildScene("pause") {}
        input.touchGamepad.appSpec = touchGamepadSpecOf { button(GamepadButton.START) }
        val app = input.touchGamepad.appSpec

        frame()
        assertSame(app, input.touchGamepad.spec, "With no scene the app's pad shows.")
        scenes.push(play)
        frame()
        frame()
        assertSame(play.touchGamepad, input.touchGamepad.spec)
        val gamepad = input.gamepads.single()

        // START pressed in play pushes the pause scene, which has no pad of its own.
        frame(PlatformEvent.FingerDown(FingerId(1u), x = 756f, y = 44f))
        assertTrue(gamepad.isJustPressed(GamepadButton.START))
        scenes.push(pause)
        // The push applies at the end of the next frame, so the frame after it is pause's.
        frame()
        assertTrue(gamepad.isDown(GamepadButton.START))
        frame()
        assertSame(app, input.touchGamepad.spec)
        assertTrue(gamepad.isJustReleased(GamepadButton.START), "The change releases what play's pad held.")
        assertFalse(gamepad.isJustPressed(GamepadButton.START), "So pause does not see a press to leave by.")
        frame(PlatformEvent.FingerUp(FingerId(1u), x = 756f, y = 44f), PlatformEvent.FingerDown(FingerId(2u), x = 756f, y = 44f))
        assertTrue(gamepad.isJustPressed(GamepadButton.START), "The app's START works in pause.")

        scenes.pop()
        frame()
        frame()
        assertSame(play.touchGamepad, input.touchGamepad.spec)
        assertSame(gamepad, input.gamepads.single())
    }

    @Test
    fun aThumbInTheFirstFrameOfANewSceneMeetsThatScenesControls() {
        val walk = buildScene("walk") { addTouchGamepad { leftStick() } }
        val menu = buildScene("menu") { addTouchGamepad { button(GamepadButton.SOUTH, label = "OK") } }
        scenes.push(walk)
        frame()
        frame()
        val gamepad = input.gamepads.single()
        scenes.replace(menu)
        // This frame's transitions put the menu on top.
        frame()
        assertSame(menu, scenes.current)

        // Where the menu's SOUTH sits the walk scene had nothing, and the thumb would have been the mouse.
        frame(PlatformEvent.FingerDown(FingerId(1u), x = 696f, y = 346f))
        assertSame(menu.touchGamepad, input.touchGamepad.spec)
        assertTrue(gamepad.isJustPressed(GamepadButton.SOUTH), "The first frame's thumb presses the menu's button.")
        assertNull(input.mouse.fingerOrNull)
    }

    @Test
    fun aSceneAndAnAppHaveOnePadEach() {
        assertFailsWith<IllegalArgumentException> {
            buildScene("play") {
                addTouchGamepad { leftStick() }
                addTouchGamepad { rightStick() }
            }
        }
        assertNull(buildScene("plain") {}.touchGamepad)
        assertEquals(1, buildScene("pad") { addTouchGamepad { rightStick() } }.touchGamepad?.let { if (it.hasRightStick) 1 else 0 })
    }

    private object SilentSwitch : AudioSwitch {
        override fun pause() = Unit
        override fun resume() = Unit
    }
}
