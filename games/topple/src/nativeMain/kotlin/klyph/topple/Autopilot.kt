package klyph.topple

import klyph.app.App
import kotlin.math.min

// The autopilot (KLYPH_AUTOPILOT=1) plays for demos and smoke runs: it leaves the title and end
// screens by itself (GameScenes does that), and in play it makes the level's planned throws in
// turn, each pulled back over a moment so the dotted arc shows, like a player's. Its first try at a
// level throws exactly as planned; a retry strays a little from the plan, by the game's seeded
// random source, so it does not fail the same way again, and two runs stray alike.

/** Play scene UPDATE system, run before the sling's own: aims, pulls and throws for the player. */
fun Round.steerAutopilot(app: App) {
    if (state != RoundState.AIMING) return
    val wait = Tuning.AUTOPILOT_WAIT_SECONDS
    if (stateSeconds < wait) return
    val plan = level.plan[autopilotThrow % level.plan.size]
    if (!sling.isPulling) {
        startPull(app)
        sling.angle = plan.angle + stray(Tuning.AUTOPILOT_ANGLE_JITTER)
        targetPower = (plan.power + stray(Tuning.AUTOPILOT_POWER_JITTER)).coerceIn(Tuning.MIN_POWER, 1f)
    }
    val pulled = (stateSeconds - wait) / Tuning.AUTOPILOT_PULL_SECONDS
    sling.power = min(1f, pulled) * targetPower
    if (pulled >= 1f) {
        autopilotThrow++
        letGo(app)
    }
}

/** Returns a random amount up to [most] either way, or 0 on the first try at a level. */
private fun Round.stray(most: Float): Float =
    if (game.autopilotTries == 0) 0f else (game.random.nextFloat() * 2f - 1f) * most
