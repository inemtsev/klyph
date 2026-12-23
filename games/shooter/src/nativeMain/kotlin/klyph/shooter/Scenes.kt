package klyph.shooter

import klyph.app.Phase
import klyph.input.Input
import klyph.platform.GamepadButton
import klyph.scene.Scene
import klyph.scene.buildScene

/**
 * The four screens of the game and the ways between them:
 *
 * - [title]: the name, how to start and the best score. Space, a click, Start or South replaces
 *   it with [play]; Escape quits.
 * - [play]: the game. Escape, Start, the window losing focus or, on a phone, the app not being
 *   the active one pushes [pause]; the last life lost replaces it with [gameOver]. On a touch
 *   screen it shows a touch gamepad of two sticks and Start, in place of the app's, which has only
 *   Start for the other screens.
 * - [pause]: over the frozen game. Escape, Start or a tap pops it once the app is active. It never
 *   pops by itself, so a phone game the player comes back to waits for them.
 * - [gameOver]: the final and best scores. After a moment, Space, a click or Start replaces it
 *   with [play]; Escape replaces it with [title] at once.
 *
 * Only the top scene's systems run, and the engine freezes the exhaust, animations and colliders
 * of the entities [play] owns while [pause] is over it, so the game stands still with no paused
 * flag. The ship, its exhaust, enemies, the boss, bullets and explosions are spawned by [play] and its
 * systems, so they belong to it and vanish when it leaves the stack. The scenes refer to each other, so they are built together.
 */
class GameScenes {
    val title: Scene = buildScene("title") {
        onEnter { app ->
            showArena(app)
            app.game.startMusic(app)
        }
        addSystem(Phase.INPUT) { app ->
            when {
                isEscapePressed(app.input) -> app.quit()
                // The autopilot presses through to the game on its first frame here.
                app.game.isAutopilot || isStartPressed(app.input) -> app.scenes.replace(play)
            }
        }
        addSystem(Phase.RENDER) { app -> drawTitle(app) }
    }

    val play: Scene = buildScene("play") {
        onEnter { app -> startRound(app) }
        // On a touch screen: move with the left stick, aim and fire with the right, pause with START.
        addTouchGamepad {
            leftStick()
            rightStick()
            button(GamepadButton.START)
        }

        addSystem(Phase.INPUT) { app ->
            if (isPauseRequested(app)) app.scenes.push(pause)
            app.round.readControls(app)
        }

        addSystem(Phase.FIXED_UPDATE) { app -> app.round.updatePlayer(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> app.round.spawnEnemies(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> steerDivers(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> swayDrifters(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> app.round.removeStrays(app) }

        addSystem(Phase.UPDATE) { app -> app.round.resolveOverlaps(app) }
        addSystem(Phase.UPDATE) { app -> app.round.updateBoss(app) }
        addSystem(Phase.UPDATE) { app -> app.round.blinkPlayer(app) }
        addSystem(Phase.UPDATE) { app -> app.round.runThruster(app) }
        addSystem(Phase.UPDATE) { app -> app.wave.runBanner(app) }
        addSystem(Phase.UPDATE) { app -> if (app.round.isOver) app.scenes.replace(gameOver) }

        addSystem(Phase.LATE_UPDATE) { app -> app.round.followCamera(app) }

        addSystem(Phase.RENDER) { app -> drawBossBar(app) }
        addSystem(Phase.RENDER) { app -> app.round.drawHud(app) }
    }

    val pause: Scene = buildScene("pause") {
        onEnter { app ->
            // The music ducks instead of stopping, so resuming does not restart it.
            app.audio.music.volume = Tuning.PAUSED_MUSIC_VOLUME
            println("Paused.")
        }
        onExit { app ->
            app.audio.music.volume = 1f
            println("Resumed.")
        }
        addSystem(Phase.INPUT) { app ->
            // A tap resumes and a click does not, so this reads the fingers, not the mouse. While
            // inactive the game would only pause again in its next frame.
            if (app.isActive && (isPausePressed(app.input) || isTapped(app.input))) app.scenes.pop()
        }
        addSystem(Phase.RENDER) { app -> drawPause(app) }
    }

    val gameOver: Scene = buildScene("gameOver") {
        onEnter { app -> app.game.gameOverAt = app.time.elapsed }
        addSystem(Phase.INPUT) { app ->
            val game = app.game
            when {
                isEscapePressed(app.input) -> app.scenes.replace(title)
                // A press meant for the game, such as a thumb back on the screen as the ship is lost, starts nothing.
                app.time.elapsed - game.gameOverAt >= Tuning.RETRY_INPUT_DELAY && isRetryPressed(app.input) -> app.scenes.replace(play)
                game.isAutopilot && app.time.elapsed - game.gameOverAt >= Tuning.AUTOPILOT_RETRY_DELAY -> app.scenes.replace(play)
            }
        }
        addSystem(Phase.RENDER) { app -> drawGameOver(app) }
    }

    override fun toString(): String = "GameScenes(title=$title, play=$play, pause=$pause, gameOver=$gameOver)"
}

/** Returns `true` if a finger touched the screen this frame. The loop is by index, so asking in every frame allocates nothing. */
private fun isTapped(input: Input): Boolean {
    val fingers = input.fingers
    for (index in fingers.indices) {
        if (fingers[index].isJustPressed) return true
    }
    return false
}
