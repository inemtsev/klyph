package klyph.topple

import klyph.app.App
import klyph.app.Phase
import klyph.physics.physics
import klyph.render.lookAt
import klyph.scene.Scene
import klyph.scene.buildScene

/**
 * The six screens of the game and the ways between them:
 *
 * - [title]: the name and how to play, over the scenery. Space, Enter, a click or Start replaces it
 *   with [play] at level 1; Escape quits.
 * - [play]: a try at the current level. Escape, P, Start or the window losing focus pushes [pause];
 *   the last goblin down pushes [clear], the last stone settling with goblins left pushes [fail].
 * - [pause]: over the frozen level. Escape, P or Start pops it.
 * - [clear]: over the frozen level, the stars and the score. After a moment, a press replaces
 *   everything with [play] at the next level, or with [finale] after the last; Escape goes to [title].
 * - [fail]: over the frozen level. A press tries the level again; Escape goes to [title].
 * - [finale]: every level's stars and score, and the total. A press starts again at level 1.
 *
 * The physics engine knows nothing of scenes: `addPhysics` steps the world in every fixed step,
 * whatever is on top. So the play scene unpauses it as it enters, and every screen pushed over it,
 * which freezes the play scene's own systems, pauses it too, so the towers stand still under the
 * pause screen. The pieces, goblins and bolts are spawned by [play], so they belong to it and go when
 * it leaves the stack; the scenery belongs to no scene and stays for the title screen.
 */
class GameScenes {
    val title: Scene = buildScene("title") {
        onEnter { app ->
            app.physics.isPaused = true
            app.game.startMusic(app)
            app.audio.music.volume = Tuning.MUSIC_VOLUME
            showKnight(app, app.game.art.knight)
        }
        addSystem(Phase.INPUT) { app ->
            when {
                isEscapePressed(app.input) -> app.quit()
                // The autopilot presses through to the game on its first frame here.
                app.game.isAutopilot || isStartPressed(app.input) -> startCampaign(app)
            }
        }
        addSystem(Phase.LATE_UPDATE) { app -> lookAtSling(app) }
        addSystem(Phase.RENDER) { app -> drawTitle(app) }
    }

    val play: Scene = buildScene("play") {
        onEnter { app -> startRound(app) }

        addSystem(Phase.INPUT) { app -> if (isPauseRequested(app)) app.scenes.push(pause) }

        // After the app's physics step: what did the step do?
        addSystem(Phase.FIXED_UPDATE) { app -> app.round.followShot(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> app.round.checkGoblins(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> app.round.watchBolts(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> app.round.measureBolts(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> app.round.listenForThuds(app) }
        addSystem(Phase.FIXED_UPDATE) { app -> app.round.clearFallen(app) }

        addSystem(Phase.UPDATE) { app -> if (app.game.isAutopilot) app.round.steerAutopilot(app) }
        addSystem(Phase.UPDATE) { app -> app.round.aimSling(app) }
        addSystem(Phase.UPDATE) { app -> app.round.advance(app) }
        addSystem(Phase.UPDATE) { app -> app.round.animateKnight(app) }
        addSystem(Phase.UPDATE) { app -> showEndScreen(app) }

        addSystem(Phase.LATE_UPDATE) { app -> moveBoltMarkers(app) }
        addSystem(Phase.LATE_UPDATE) { app -> app.round.moveCamera(app) }

        addSystem(Phase.RENDER) { app -> app.round.drawSling(app) }
        addSystem(Phase.RENDER) { app -> app.round.drawHud(app) }
    }

    val pause: Scene = buildScene("pause") {
        onEnter { app ->
            app.physics.isPaused = true
            // The music ducks instead of stopping, so resuming does not restart it.
            app.audio.music.volume = Tuning.QUIET_MUSIC_VOLUME
            println("Paused.")
        }
        onExit { app ->
            app.physics.isPaused = false
            app.audio.music.volume = Tuning.MUSIC_VOLUME
            println("Resumed.")
        }
        addSystem(Phase.INPUT) { app -> if (isPausePressed(app.input)) app.scenes.pop() }
        addSystem(Phase.RENDER) { app -> drawPause(app) }
    }

    val clear: Scene = buildScene("clear") {
        onEnter { app -> app.physics.isPaused = true }
        addSystem(Phase.INPUT) { app ->
            val game = app.game
            when (endScreenChoice(app)) {
                EndChoice.GO_ON -> {
                    game.autopilotTries = 0
                    if (game.levelIndex == Levels.all.lastIndex) {
                        app.scenes.replace(finale)
                    } else {
                        game.levelIndex++
                        app.scenes.replace(play)
                    }
                }
                EndChoice.TITLE -> app.scenes.replace(title)
                null -> {}
            }
        }
        addSystem(Phase.RENDER) { app -> drawClear(app) }
    }

    val fail: Scene = buildScene("fail") {
        onEnter { app -> app.physics.isPaused = true }
        addSystem(Phase.INPUT) { app ->
            when (endScreenChoice(app)) {
                EndChoice.GO_ON -> {
                    app.game.autopilotTries++
                    app.scenes.replace(play)
                }
                EndChoice.TITLE -> app.scenes.replace(title)
                null -> {}
            }
        }
        addSystem(Phase.RENDER) { app -> drawFail(app) }
    }

    val finale: Scene = buildScene("finale") {
        onEnter { app ->
            val game = app.game
            app.physics.isPaused = true
            game.lastCampaignScore = game.campaignScore
            game.bestScore = maxOf(game.bestScore, game.campaignScore)
            app.audio.play(game.sounds.levelClear)
            println("Campaign finished: ${game.campaignScore} points, stars ${game.levelStars.joinToString()}.")
        }
        addSystem(Phase.INPUT) { app ->
            when (endScreenChoice(app)) {
                EndChoice.GO_ON -> startCampaign(app)
                EndChoice.TITLE -> app.scenes.replace(title)
                null -> {}
            }
        }
        addSystem(Phase.LATE_UPDATE) { app -> lookAtSling(app) }
        addSystem(Phase.RENDER) { app -> drawFinale(app) }
    }

    /** Starts the levels again from the first, and plays it. */
    private fun startCampaign(app: App) {
        app.game.startCampaign()
        app.audio.play(app.game.sounds.button)
        app.scenes.replace(play)
    }

    /**
     * Play scene `onEnter`: builds the current level in a new physics world, unpauses the physics
     * and shares the new [Round].
     */
    private fun startRound(app: App) {
        val game = app.game
        val round = buildRound(app, game, game.level)
        app.resources.insert(round)
        app.physics.isPaused = false
        game.startMusic(app)
        app.audio.music.volume = Tuning.MUSIC_VOLUME
        round.lookAtCastle(app)
        println("Level ${game.level.number}: ${game.level.name}, ${game.level.goblins.size} goblins.")
    }

    /** Play scene UPDATE: a moment after the level is cleared or failed, shows its end screen over it. */
    private fun showEndScreen(app: App) {
        val round = app.round
        when {
            round.state == RoundState.CLEARED && round.stateSeconds >= Tuning.CLEAR_DELAY_SECONDS -> app.scenes.push(clear)
            round.state == RoundState.FAILED && round.stateSeconds >= Tuning.FAIL_DELAY_SECONDS -> app.scenes.push(fail)
        }
    }

    override fun toString(): String = "GameScenes(title=$title, play=$play)"
}

/** The two ways on from an end screen. */
private enum class EndChoice { GO_ON, TITLE }

/**
 * End screen INPUT: after a moment, which the screen's own clock counts from its entry, returns
 * [EndChoice.GO_ON] for a press and [EndChoice.TITLE] for Escape, or `null` while there is neither.
 * The autopilot goes on by itself after a longer moment.
 */
private fun endScreenChoice(app: App): EndChoice? {
    val waited = app.scenes.current.elapsed
    return when {
        waited < Tuning.END_INPUT_DELAY -> null
        isEscapePressed(app.input) -> EndChoice.TITLE
        isStartPressed(app.input) -> EndChoice.GO_ON
        app.game.isAutopilot && waited >= Tuning.AUTOPILOT_END_DELAY -> EndChoice.GO_ON
        else -> null
    }
}

/** Title and finale LATE_UPDATE system: keeps the camera on the sling, at the level's left end. */
private fun lookAtSling(app: App) {
    app.camera.lookAt(0f, Tuning.WORLD_HEIGHT / 2)
}
