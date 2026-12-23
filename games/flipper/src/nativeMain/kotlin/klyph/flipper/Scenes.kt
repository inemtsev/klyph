package klyph.flipper

import klyph.app.App
import klyph.app.Phase
import klyph.physics.addPhysics
import klyph.physics.physics
import klyph.platform.GamepadButton
import klyph.scene.Scene
import klyph.scene.buildScene
import klyph.scene.elapsedSeconds

/**
 * The four screens of the game and the ways between them:
 *
 * - [title]: the table with its lamps chasing, the name and how to start. Space, Enter, a
 *   flipper button, Start or a tap replaces it with [play]; Escape quits.
 * - [play]: a game of three balls. Escape, P, Start, the window losing focus or, on a phone, the
 *   app not being the active one pushes [pause]; the last ball's bonus counted pushes [gameOver].
 *   On a touch screen Start is a button at the top right.
 * - [pause]: over the frozen game. Escape, P, Start or a tap pops it once the app is active. It
 *   never pops by itself, so a phone game the player comes back to waits for them. The Start
 *   button stays on a touch screen.
 * - [gameOver]: over the finished game, the score. After a moment Space or a tap plays again and
 *   Escape goes back to [title].
 *
 * [title] and [play] each own a physics world, made when the scene enters, and build their own
 * table in it. The title's world steps too, but with no ball and nothing driving the flippers, its
 * table stands still. [pause] and [gameOver] are pushed over [play], which freezes its world. The
 * world, the table's sprites and the balls go when their scene leaves the stack. The scenes refer
 * to each other, so they are built together.
 */
class GameScenes {
    val title: Scene = buildScene("title") {
        addPhysics { tableWorld() }
        onEnter { app ->
            buildTable(app)
            app.game.isAttract = true
            app.game.startMusic(app)
        }
        onExit { app -> app.game.isAttract = false }
        addSystem(Phase.INPUT) { app ->
            when {
                isEscapePressed(app.input) -> app.quit()
                // The autopilot presses start on its first frame here.
                app.game.isAutopilot || isStartPressed(app.input) -> {
                    app.audio.play(app.game.sounds.button)
                    app.scenes.replace(play)
                }
            }
        }
        addSystem(Phase.LATE_UPDATE) { app -> composeAttract(app) }
        addSystem(Phase.RENDER) { app -> drawTitle(app) }
    }

    val play: Scene = buildScene("play") {
        onEnter { app ->
            buildTable(app)
            startMatch(app)
        }
        // On a touch screen: pause with START. The screen's halves are still the flippers.
        addTouchGamepad { button(GamepadButton.START) }

        addSystem(Phase.INPUT) { app -> if (isPauseRequested(app)) app.scenes.push(pause) }
        addSystem(Phase.INPUT) { app -> if (!app.game.isAutopilot) app.match.touch.read(app, app.game.controls) }

        // Systems run in the order they are added. These two set up the step: the autopilot
        // presses its buttons, then the flippers and the plunger move. addPhysics then adds the
        // system that steps the world, and the rules that follow it run after the step.
        addSystem(Phase.FIXED_UPDATE) { app -> steerAutopilot(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> driveTable(app) }
        addPhysics { tableWorld() }
        addSystem(Phase.FIXED_UPDATE) { app -> app.match.afterStep(app) }

        addSystem(Phase.UPDATE) { app -> fadeFlashes(app) }
        addSystem(Phase.UPDATE) { app -> if (app.match.phase == MatchPhase.OVER) app.scenes.push(gameOver) }
        addSystem(Phase.LATE_UPDATE) { app -> app.match.composeDisplay(app) }
    }

    val pause: Scene = buildScene("pause") {
        onEnter { app ->
            // The music ducks instead of stopping, so playing on does not restart it.
            app.audio.music.volume = Tuning.PAUSED_MUSIC_VOLUME
            // A finger's pull does not outlast the pause, so the tap that resumes never launches.
            app.match.touch.dropPlunger(app)
        }
        onExit { app -> app.audio.music.volume = Tuning.MUSIC_VOLUME }
        // On a touch screen: the button stays where it was, and resumes.
        addTouchGamepad { button(GamepadButton.START) }
        addSystem(Phase.INPUT) { app ->
            // While inactive the game would only pause again in its next frame.
            if (app.isActive && (isPausePressed(app.input) || isTapped(app.input))) app.scenes.pop()
        }
        addSystem(Phase.LATE_UPDATE) { app -> composePaused(app) }
        addSystem(Phase.RENDER) { app -> drawPause(app) }
    }

    val gameOver: Scene = buildScene("gameOver") {
        onEnter { app ->
            app.audio.play(app.game.sounds.gameOver)
            val match = app.match
            println("Game over: score ${match.score}, high score ${app.game.highScore}.")
        }
        addSystem(Phase.INPUT) { app -> leaveGameOver(app) }
        addSystem(Phase.LATE_UPDATE) { app -> composeGameOver(app) }
        addSystem(Phase.RENDER) { app -> drawGameOver(app) }
    }

    /**
     * Game over INPUT: after a moment, which the screen's own clock counts from its entry, Space
     * plays again and Escape goes back to the title. The autopilot plays again by itself.
     */
    private fun leaveGameOver(app: App) {
        val waited = app.scenes.current.elapsedSeconds
        when {
            waited < Tuning.END_INPUT_DELAY -> {}
            isEscapePressed(app.input) -> app.scenes.replace(title)
            isStartPressed(app.input) -> app.scenes.replace(play)
            app.game.isAutopilot && waited >= Tuning.AUTOPILOT_RETRY_DELAY -> app.scenes.replace(play)
        }
    }

    override fun toString(): String = "GameScenes(title=$title, play=$play, pause=$pause, gameOver=$gameOver)"
}
