package klyph.flipper

import klyph.app.App
import klyph.app.deltaSeconds
import klyph.app.elapsedSeconds
import klyph.physics.physics
import klyph.platform.Color
import klyph.platform.withAlpha
import klyph.render.Sprite
import kotlin.math.sin

// The systems added to the app itself, which run on every screen: startup, the machine's moves
// before each physics step, and the lights of the table.

/** STARTUP system: loads the art and sounds, builds the table and keeps both as resources. */
fun startGame(app: App, isAutopilot: Boolean) {
    val game = Game(Art.load(app.assets), Sounds.load(app.assets), isAutopilot)
    app.resources.insert(game)
    app.commands.spawnPlayfieldArt(game.art.playfield)
    val table = Table.build(app.physics.world, app.commands, game.art)
    app.resources.insert(table)
    // Nothing moves until a game starts.
    app.physics.isPaused = true
}

/**
 * App-level FIXED_UPDATE system, added before the physics: moves the machine from the controls
 * for the step about to be taken. It does nothing while the physics is paused, on the title,
 * pause and game over screens.
 */
fun driveTable(app: App) {
    if (app.physics.isPaused) return
    app.resources.getOrNull<Match>()?.beforeStep(app)
}

/**
 * App-level LATE_UPDATE system: lights the table from the game's state. Bumpers and slingshots
 * flash when hit, lit lanes glow cyan, the skill shot's lane is amber, and the saucer glows while
 * it holds a ball. On the title screen the lane lamps chase each other instead.
 */
fun lightTable(app: App) {
    val table: Table = app.resources.get()
    val seconds = app.time.elapsedSeconds
    // Flashes fade only while the table runs, so a pause freezes them.
    val dt = if (app.physics.isPaused) 0f else app.time.deltaSeconds
    for (bumper in table.bumpers) {
        bumper.flash = maxOf(0f, bumper.flash - dt * FLASH_FADE)
        bumper.halo.color = Tuning.CYAN.withAlpha(0.9f * bumper.flash)
    }
    for (sling in table.slingshots) {
        sling.flash = maxOf(0f, sling.flash - dt * FLASH_FADE)
        sling.halo.color = Tuning.AMBER.withAlpha(0.7f * sling.flash)
    }
    // On the title screen the last game's state is not shown.
    val match = if (app.game.isAttract) null else app.resources.getOrNull<Match>()
    lightLanes(table, match, seconds)
    val isHolding = match != null && match.balls.any { it.holdSeconds > 0f }
    table.saucerHalo.color = Tuning.AMBER.withAlpha(if (isHolding) 0.55f + 0.35f * sin(seconds * 10f) else 0.12f)
    val isCombo = match != null && match.orbitCombo > 0
    table.orbitLamp.color = if (isCombo) Tuning.MAGENTA else Tuning.LAMP_OFF
}

/**
 * Lights the lamps under the top lanes: lit lanes cyan and the skill shot's lane amber, steady
 * while the ball waits on the plunger and blinking once it is launched. With no [match], on the
 * title screen, the lamps chase each other.
 */
private fun lightLanes(table: Table, match: Match?, seconds: Float) {
    val blinkOn = (seconds * 4f).toInt() % 2 == 0
    for (index in table.lanes.indices) {
        val lane = table.lanes[index]
        if (match == null) {
            light(lane.lamp, lane.halo, Tuning.CYAN, isLit = (seconds * 3f).toInt() % 3 == index)
        } else if (index == match.skillLane && (match.skillShotSeconds > 0f || !match.hasLaunched)) {
            light(lane.lamp, lane.halo, Tuning.AMBER, isLit = !match.hasLaunched || blinkOn)
        } else {
            light(lane.lamp, lane.halo, Tuning.CYAN, isLit = match.lanesLit[index])
        }
    }
}

/** Sets a playfield lamp and its halo to [color] when [isLit], or dark. */
private fun light(lamp: Sprite, halo: Sprite, color: Color, isLit: Boolean) {
    lamp.color = if (isLit) color else Tuning.LAMP_OFF
    halo.color = color.withAlpha(if (isLit) 0.6f else 0f)
}

/** How fast a flash fades: from full to nothing in a sixth of a second. */
private const val FLASH_FADE = 6f
