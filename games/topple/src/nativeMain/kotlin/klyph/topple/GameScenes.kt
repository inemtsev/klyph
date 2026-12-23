package klyph.topple

import klyph.app.App
import klyph.app.Phase
import klyph.math.Vec2
import klyph.physics.PhysicsConfig
import klyph.physics.PhysicsWorld
import klyph.physics.addPhysics
import klyph.platform.GamepadButton
import klyph.render.lookAt
import klyph.scene.Scene
import klyph.scene.buildScene

/**
 * The six screens of the game and the ways between them:
 *
 * - [title]: the name and how to play, over the scenery. Space, Enter, a click, a tap or Start
 *   replaces it with [play] at level 1, or at the level reached while a campaign is under way, saved
 *   by an earlier run or left for this screen in this one. N then starts a new campaign instead;
 *   Escape quits.
 * - [play]: a try at the current level. Escape, P, Start, the window losing focus or, on a phone,
 *   the app not being the active one pushes [pause]; the last goblin down pushes [clear], the last
 *   stone settling with goblins left pushes [fail]. On a touch screen Start is a button at the top
 *   right, whose finger never takes hold of the sling.
 * - [pause]: over the frozen level, with the stone of an unfinished pull back in the sling. Escape,
 *   P, Start or a tap pops it once the app is active; it never pops by itself. The Start button
 *   stays on a touch screen.
 * - [clear]: over the frozen level, the stars and the score. After a moment, a press replaces
 *   everything with [play] at the next level, or with [finale] after the last; Escape goes to
 *   [title], which keeps the campaign.
 * - [fail]: over the frozen level. A press tries the level again; Escape goes to [title], which
 *   keeps the campaign.
 * - [finale]: every level's stars and score, and the total. A press starts again at level 1.
 *
 * The play scene owns the physics world, a fresh one for every try, and steps it in every fixed
 * step while it is on top. Every screen pushed over it freezes it, so the towers stand still under
 * the pause screen. The pieces, goblins and bolts are spawned by [play], so they belong to it and go
 * when it leaves the stack, and so does the world; the scenery belongs to no scene and stays for the
 * title screen, which has no physics.
 */
class GameScenes {
    val title: Scene = buildScene("title") {
        onEnter { app ->
            app.game.startMusic(app)
            app.audio.music.volume = Tuning.MUSIC_VOLUME
            showKnight(app, app.game.art.knight)
        }
        addSystem(Phase.INPUT) { app ->
            when {
                isEscapePressed(app.input) -> app.quit()
                // The autopilot presses through to the game on its first frame here.
                app.game.isAutopilot || isStartPressed(app.input) -> startPlaying(app)
                app.game.isCampaignUnderWay && isNewGamePressed(app.input) -> startOver(app)
            }
        }
        addSystem(Phase.LATE_UPDATE) { app -> lookAtSling(app) }
        addSystem(Phase.RENDER) { app -> drawTitle(app) }
    }

    val play: Scene = buildScene("play") {
        onEnter { app -> startRound(app) }
        // On a touch screen: pause with START. The sling is dragged by the finger itself.
        addTouchGamepad { button(GamepadButton.START) }

        addSystem(Phase.INPUT) { app -> if (isPauseRequested(app)) app.scenes.push(pause) }

        // A fresh physics world for every try, stepped here: the systems below run after the step
        // and read what it did.
        addPhysics { PhysicsWorld(PhysicsConfig(gravity = Vec2(0f, Tuning.GRAVITY), damping = Tuning.DAMPING)) }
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
            // The button that pulls may be let go while paused, which would throw on the way back.
            app.resources.getOrNull<Round>()?.sling?.putBack()
            // The music ducks instead of stopping, so resuming does not restart it.
            app.audio.music.volume = Tuning.QUIET_MUSIC_VOLUME
            println("Paused.")
        }
        onExit { app ->
            app.audio.music.volume = Tuning.MUSIC_VOLUME
            println("Resumed.")
        }
        // On a touch screen: the button stays where it was, and resumes as any tap does.
        addTouchGamepad { button(GamepadButton.START) }
        addSystem(Phase.INPUT) { app -> if (isResumeRequested(app)) app.scenes.pop() }
        addSystem(Phase.RENDER) { app -> drawPause(app) }
    }

    val clear: Scene = buildScene("clear") {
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
            game.lastCampaignScore = game.campaignScore
            app.audio.play(game.sounds.levelClear)
            println("Campaign finished: ${game.campaignScore} points, stars ${game.levelStars.joinToString()}.")
        }
        addSystem(Phase.INPUT) { app ->
            when (endScreenChoice(app)) {
                EndChoice.GO_ON -> startPlaying(app)
                EndChoice.TITLE -> app.scenes.replace(title)
                null -> {}
            }
        }
        addSystem(Phase.LATE_UPDATE) { app -> lookAtSling(app) }
        addSystem(Phase.RENDER) { app -> drawFinale(app) }
    }

    /**
     * Goes on with the campaign under way, or else starts one at level 1, as the autopilot always
     * does.
     */
    private fun startPlaying(app: App) {
        val game = app.game
        if (game.isCampaignUnderWay && !game.isAutopilot) game.continueCampaign() else game.startCampaign()
        app.audio.play(game.sounds.button)
        app.scenes.replace(play)
    }

    /** Gives up the campaign under way, its saved progress included, and starts a new one at level 1. */
    private fun startOver(app: App) {
        app.game.startCampaign()
        app.storage.writeProgress(app.game)
        startPlaying(app)
    }

    /**
     * Play scene `onEnter`: builds the current level in the play scene's new physics world and
     * shares the new [Round].
     */
    private fun startRound(app: App) {
        val game = app.game
        val round = buildRound(app, game, game.level)
        app.resources.insert(round)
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
