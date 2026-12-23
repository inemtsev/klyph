package samples.input

import klyph.app.Phase
import klyph.input.isJustPressed
import klyph.platform.GamepadButton
import klyph.scene.buildScene
import samples.Sample
import samples.assertPrints

class TouchGamepads {
    @Sample
    fun addTouchGamepad() {
        val play = buildScene("play") {
            // Shown while the player plays with a finger; klyph places every control.
            addTouchGamepad {
                leftStick()
                rightStick()
                button(GamepadButton.SOUTH, label = "JUMP")
                button(GamepadButton.START)
                assertPrints(this, "TouchGamepadBuilder(leftStick=true, rightStick=true, buttons=[SOUTH \"JUMP\", START])")
            }
            addSystem(Phase.FIXED_UPDATE) { app ->
                // The touch gamepad is one of the gamepads, so this reads it and a controller alike.
                if (app.input.gamepads.isJustPressed(GamepadButton.SOUTH)) println("Jump")
            }
        }
        assertPrints(play, "Scene(name=play, systems=1)")
    }
}
