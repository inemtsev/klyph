package klyph.topple

import klyph.app.AppConfig
import klyph.app.Phase
import klyph.app.runApp
import klyph.math.Rect
import klyph.physics.PhysicsWorld
import klyph.physics.addPhysics
import klyph.platform.Sdl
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
 * The mouse takes hold of the sling near its pouch, drags back to aim and set the power, and lets
 * go to throw; the arrows or a gamepad's stick aim, and holding Space or the south button pulls
 * back until it is let go. Escape, P or Start pauses, and so does the window going to the
 * background. F11 switches to fullscreen and back, F3 shows the engine's debug overlay, and Escape
 * on the title screen quits.
 *
 * The towers stand, tumble and break by the physics engine of `klyph-physics`, which [addPhysics]
 * steps in every fixed step. The screens are the scenes of [GameScenes]. Only what runs on every
 * screen is added to the app here: loading, the scenery, the physics, the controls, the camera's
 * zoom, the sky and the line printed at exit.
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
        ),
    )
    val scenes = GameScenes()

    runApp(config) {
        // The physics world the levels replace as they start; nothing in it, and still, until then.
        addPhysics(PhysicsWorld()).isPaused = true

        addSystem(Phase.STARTUP) { app ->
            val game = Game(Art.load(app.assets), Sounds.load(app.assets), isAutopilot)
            app.resources.insert(game)
            app.camera.bounds = Rect(0f, 0f, Tuning.LEVEL_WIDTH, Tuning.WORLD_HEIGHT)
            fitCamera(app)
            // The bounds hold the camera half a view from the level's left edge at the sling.
            app.commands.spawnScenery(game.art, anchorX = app.camera.visibleWidth / 2)
            app.scenes.replace(scenes.title)
        }

        addSystem(Phase.INPUT) { app -> readControls(app) }
        addSystem(Phase.INPUT) { app -> toggleFullscreen(app) }

        addSystem(Phase.LATE_UPDATE) { app -> fitCamera(app) }

        addSystem(Phase.RENDER) { app -> drawSky(app) }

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
