package klyph.flipper

import klyph.app.App
import klyph.app.Phase
import klyph.physics.physics
import klyph.scene.Scene
import klyph.scene.buildScene
import klyph.scene.elapsedSeconds

/**
 * The four screens of the game and the ways between them:
 *
 * - [title]: the table with its lamps chasing, the name and how to start. Space, Enter, a
 *   flipper button or Start replaces it with [play]; Escape quits.
 * - [play]: a game of three balls. Escape, P, Start or the window losing focus pushes [pause];
 *   the last ball's bonus counted pushes [gameOver].
 * - [pause]: over the frozen game. Escape, P or Start pops it.
 * - [gameOver]: over the finished game, the score. After a moment Space plays again and Escape
 *   goes back to [title].
 *
 * The physics world is not a scene's: `addPhysics` steps it whatever is on top. So each screen
 * says whether the table runs, with `app.physics.isPaused`: only [play] lets it move. The balls
 * are spawned by [play], so their sprites belong to it and vanish when it leaves the stack; their
 * bodies are removed by its exit action. The scenes refer to each other, so they are built together.
 */
class GameScenes {
    val title: Scene = buildScene("title") {
        onEnter { app ->
            app.physics.isPaused = true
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
        onEnter { app -> startMatch(app) }
        onExit { app ->
            app.match.removeBalls()
            app.physics.isPaused = true
        }

        addSystem(Phase.INPUT) { app -> if (isPauseRequested(app)) app.scenes.push(pause) }

        // Scene systems run after the app's own systems of the same phase, and so after the
        // physics step that addPhysics added: this one reads what the step just did.
        addSystem(Phase.FIXED_UPDATE) { app -> app.match.afterStep(app) }

        addSystem(Phase.UPDATE) { app -> if (app.match.phase == MatchPhase.OVER) app.scenes.push(gameOver) }
        addSystem(Phase.LATE_UPDATE) { app -> app.match.composeDisplay(app) }
    }

    val pause: Scene = buildScene("pause") {
        onEnter { app ->
            app.physics.isPaused = true
            // The music ducks instead of stopping, so playing on does not restart it.
            app.audio.music.volume = Tuning.PAUSED_MUSIC_VOLUME
        }
        onExit { app ->
            app.physics.isPaused = false
            app.audio.music.volume = Tuning.MUSIC_VOLUME
        }
        addSystem(Phase.INPUT) { app -> if (isPausePressed(app.input)) app.scenes.pop() }
        addSystem(Phase.LATE_UPDATE) { app -> composePaused(app) }
        addSystem(Phase.RENDER) { app -> drawPause(app) }
    }

    val gameOver: Scene = buildScene("gameOver") {
        onEnter { app ->
            app.physics.isPaused = true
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
