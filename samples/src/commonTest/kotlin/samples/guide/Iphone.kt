// Snippets of docs/iphone.md. They compile with the samples but never run, because they open a
// window.
package samples.guide

import klyph.app.App
import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.addTouchGamepad
import klyph.app.runApp
import klyph.entity.Transform
import klyph.render.DesignSize
import klyph.render.Sprite

class Iphone {
    fun App.stick() {
        // snippet: touch-gamepad
        addTouchGamepad { leftStick() }
        // end snippet
    }

    // Needs a window: never called.
    fun designSize() {
        // snippet: design-size
        val config = AppConfig.fromEnvironment(
            AppConfig(title = "My game", width = 1280, height = 720, designSize = DesignSize(1280, 720)),
        )
        runApp(config) {
            // The middle of the design on every screen. window.width and window.height stay in points.
            val ship = world.create()
            world.add(ship, Transform, Transform(x = 640f, y = 360f))
            world.add(ship, Sprite, Sprite(assets.region("ship.png")))
        }
        // end snippet
    }

    // Needs a window: never called.
    fun endOfRun(config: AppConfig) {
        // snippet: shutdown
        runApp(config) {
            addSystem(Phase.SHUTDOWN) { app -> println("Played for ${app.time.elapsed}") }
        }
        // On a desktop this line is reached. On an iPhone it is not.
        // end snippet
    }
}
