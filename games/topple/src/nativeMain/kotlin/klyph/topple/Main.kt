package klyph.topple

import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.runApp
import klyph.math.Rect
import klyph.platform.Sdl
import klyph.render.DesignSize
import klyph.render.visibleWidth

/**
 * Topple, a slingshot game in old pixel-art style. A knight with a sling stands at the left of each
 * level; goblin guards stand on towers of stone blocks and wooden planks to the right. He has four
 * stones a level to knock every goblin down: a goblin is down when a stone hits it, when it tips
 * over, or when it falls to the ground below where it stood. Each goblin is worth 500 points and
 * each stone left over 1 000, and a level earns one to three stars by the stones left. Three levels:
 * simple towers, planks bolted together that hold until a hard hit snaps the bolts, and a goblin
 * behind a high wall that only a lob reaches.
 *
 * The mouse, or a finger, takes hold of the sling near its pouch, drags back to aim and set the
 * power, and lets go to throw; the arrows or a gamepad's stick aim, and holding Space or the south
 * button pulls back until it is let go. Escape, P or Start pauses, on a touch screen the button at
 * the top right, and so does the window going to the background or, on a phone, the app stopping
 * being the active one; a tap or one of those keys resumes. A click or a tap goes on from every
 * other screen. F11 switches to fullscreen and back, F3 shows the engine's debug overlay, and
 * Escape on the title screen quits. Escape on an end screen goes back to the title, which goes on
 * with an unfinished campaign at the level reached, or starts a new one with N.
 *
 * The best campaign score, which is the fewest stones over the three levels, is saved as soon as
 * the last level is cleared, and the level reached is saved as the app goes to the background and
 * as a run ends, so the next start goes on from it; clearing the last level or starting over drops
 * the saved level at once. `Saving.kt` has both files. The autopilot neither reads nor writes them.
 *
 * The towers stand, tumble and break by the physics engine of `klyph-physics`, in a world the play
 * scene owns and steps in every fixed step. The screens are the scenes of [GameScenes]. Only what
 * runs on every screen is added to the app here: loading, the scenery, the controls, the sky,
 * saving and the line printed at exit. The design size of 1280 by 720, with the camera's zoom of
 * 2, shows the world's height in a window or on a phone of any shape.
 *
 * Environment: the `KLYPH_*` variables `AppConfig.fromEnvironment` reads, among them
 * `KLYPH_FRAMES=<n>`, `KLYPH_SECONDS=<s>`, `KLYPH_FRAME_DELTA=<s>` and
 * `KLYPH_SCREENSHOT=<frame>:<path>`, and `KLYPH_AUTOPILOT=1`, which lets the game play itself from
 * the title screen on (for demos and smoke runs) and fails at exit if it knocked no goblin down.
 */
fun main() {
    val isAutopilot = Sdl.environmentVariable("KLYPH_AUTOPILOT") == "1"
    val config = AppConfig.fromEnvironment(
        AppConfig(
            title = "klyph topple",
            width = Tuning.WINDOW_WIDTH,
            height = Tuning.WINDOW_HEIGHT,
            clearColor = Tuning.SKY_BOTTOM,
            // Screen text is laid out in these units, and the engine scales them to the window and
            // keeps them inside a phone's safe area. A screen of another shape shows more of the level.
            designSize = DesignSize(Tuning.WINDOW_WIDTH, Tuning.WINDOW_HEIGHT),
        ),
    )
    val scenes = GameScenes()

    runApp(config) {
        addSystem(Phase.STARTUP) { app ->
            val game = Game(Art.load(app.assets), Sounds.load(app.assets), isAutopilot)
            // The autopilot runs as a test, so it neither reads nor writes what the player saved.
            if (!isAutopilot) {
                game.bestScore = app.storage.readBestScore()
                game.restoreCampaign(app.storage.readProgress())
            }
            app.resources.insert(game)
            app.camera.zoom = Tuning.CAMERA_ZOOM
            // The bounds reach far up, so a screen taller than the design shows more sky and keeps
            // the ground at its bottom edge.
            app.camera.bounds = Rect(0f, -Tuning.SKY_HEADROOM, Tuning.LEVEL_WIDTH, Tuning.WORLD_HEIGHT + Tuning.SKY_HEADROOM)
            // The bounds hold the camera half a view from the level's left edge at the sling.
            app.commands.spawnScenery(game.art, anchorX = app.camera.visibleWidth / 2)
            app.scenes.replace(scenes.title)
        }

        addSystem(Phase.INPUT) { app -> readControls(app) }
        addSystem(Phase.INPUT) { app -> toggleFullscreen(app) }

        addSystem(Phase.RENDER) { app -> drawSky(app) }

        onSave { app -> if (!isAutopilot) app.storage.writeProgress(app.game) }

        addSystem(Phase.SHUTDOWN) { app ->
            val game = app.game
            println(
                "Topple ran ${app.time.frameCount} frames: last finished campaign ${game.lastCampaignScore}, " +
                    "best ${game.bestScore}, unfinished campaign so far ${game.campaignScore}, " +
                    "${game.goblinsDefeated} goblins defeated, ${game.levelsCleared} levels cleared, " +
                    "${game.levelsFailed} levels failed, autopilot ${if (isAutopilot) "on" else "off"}, " +
                    "last frame ${app.stats.spriteCount} quads in ${app.stats.drawCallCount} draw calls.",
            )
            if (isAutopilot) {
                check(game.goblinsDefeated > 0) { "Autopilot knocked no goblin down in ${app.time.frameCount} frames." }
            }
        }
    }
}
