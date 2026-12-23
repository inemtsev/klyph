// Snippets of docs/shipping.md. They compile with the samples but never run, because they open a
// window.
package samples.guide

import klyph.app.App
import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.Screenshot
import klyph.app.runApp
import klyph.input.isJustPressed
import klyph.platform.Color
import klyph.platform.CursorMode
import klyph.platform.GamepadButton
import klyph.platform.Image
import klyph.platform.Scancode
import klyph.platform.WindowMode
import klyph.scene.buildScene

class Shipping {
    // Needs a window: never called.
    fun main() {
        // snippet: from-environment
        val config = AppConfig.fromEnvironment(
            AppConfig(title = "My game", width = 1280, height = 720, cursor = CursorMode.HIDDEN),
        )
        runApp(config) {
            // The game itself.
        }
        // end snippet
    }

    // Needs a window: never called.
    fun screenshotFromCode() {
        // snippet: screenshot-config
        runApp(AppConfig(title = "My game", screenshot = Screenshot(frame = 60, path = "frame-60.png"), frameLimit = 61)) {
            // The game itself.
        }
        // end snippet
    }

    fun App.screenshotKey() {
        // snippet: capture
        addSystem(Phase.INPUT) { app ->
            if (app.input.keyboard.isJustPressed(Scancode.F12)) {
                // Written next to the executable once this frame is drawn.
                app.window.capture("screenshot-${app.time.frameCount}.png")
            }
        }
        // end snippet
    }

    fun bestScore(app: App) {
        // snippet: best-score
        var best = app.storage.readTextOrNull("best.txt")?.toIntOrNull() ?: 0

        fun record(score: Int) {
            if (score > best) {
                best = score
                app.storage.writeText("best.txt", score.toString())
            }
        }
        // end snippet
    }

    fun App.saveProgress() {
        // snippet: on-save
        // Systems move it on as the player gets further.
        var level = storage.readTextOrNull("level.txt")?.toIntOrNull() ?: 1
        onSave { app -> app.storage.writeText("level.txt", level.toString()) }
        // end snippet
    }

    fun pauseWhenInactive() {
        // snippet: pause-when-inactive
        val pause = buildScene("pause") {
            addSystem(Phase.INPUT) { app ->
                val input = app.input
                // A tap, Start or Escape. A mouse click does not resume, since in most games it fires.
                val resume = input.fingers.any { it.isJustPressed } ||
                    input.gamepads.isJustPressed(GamepadButton.START) || input.keyboard.isJustPressed(Scancode.ESCAPE)
                // The pop applies at the end of the frame, so the play scene's INPUT system does not see this press.
                if (app.isActive && resume) app.scenes.pop()
            }
        }
        val play = buildScene("play") {
            addSystem(Phase.INPUT) { app -> if (!app.isActive) app.scenes.push(pause) }
        }
        // end snippet
    }

    fun App.windowKeys() {
        // snippet: window
        addSystem(Phase.INPUT) { app ->
            val window = app.window
            if (app.input.keyboard.isJustPressed(Scancode.F11)) {
                window.mode = if (window.mode == WindowMode.FULLSCREEN) WindowMode.WINDOWED else WindowMode.FULLSCREEN
            }
            if (app.input.keyboard.isJustPressed(Scancode.C)) {
                window.cursor = if (window.cursor == CursorMode.VISIBLE) CursorMode.HIDDEN else CursorMode.VISIBLE
            }
        }
        // end snippet
    }

    fun App.crosshair() {
        // snippet: cursor-image
        val image = Image(15, 15)
        for (i in 0 until 15) {
            image[i, 7] = Color.WHITE
            image[7, i] = Color.WHITE
        }
        // The middle pixel is where clicks land.
        window.setCursor(image, hotspotX = 7, hotspotY = 7)
        // end snippet
    }
}
