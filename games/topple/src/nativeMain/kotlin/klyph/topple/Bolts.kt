package klyph.topple

import klyph.app.App
import klyph.entity.Transform
import klyph.physics.physics

// The iron bolts during play. Each bolt is a weld in the physics world, which holds two pieces
// together until it is pulled too hard and breaks, and an entity with a Bolt component that draws
// its marker where the weld holds.

/**
 * Snaps the bolts the last step broke: the physics removed their welds and listed them in
 * `events.brokenJointAt`, so each one's marker goes, with a crack and a few flecks of iron.
 */
fun Round.watchBolts(app: App) {
    val events = app.physics.world.events
    for (i in 0 until events.brokenJointCount) {
        val broken = events.brokenJointAt(i)
        app.world.forEach(Bolt, Transform) { entity, bolt, transform ->
            if (bolt.joint != broken) return@forEach
            app.commands.destroy(entity)
            app.commands.spawnFlecks(game.art, transform.x, transform.y)
            app.audio.play(game.sounds.boltSnap)
            println("Level ${level.number}: a bolt snapped at ${transform.x.toInt()}, ${transform.y.toInt()}.")
        }
    }
}

/**
 * Measures how hard the bolts pull: `joints.forceOf` is the force a weld held its pieces together
 * with over the last substep, in the same units as its `breakForce`. While the level settles at its
 * start, the strongest pull is what a standing tower asks of its bolts; after that, what a throw
 * asks. The lines [reportRestingBolts] and [reportThrownBolts] print are how [boltBreakForce] was
 * chosen: well above the first, below what a direct hit asks.
 */
fun Round.measureBolts(app: App) {
    val joints = app.physics.world.joints
    var strongest = 0f
    app.world.forEach(Bolt) { _, bolt ->
        if (joints.isAlive(bolt.joint)) strongest = maxOf(strongest, joints.forceOf(bolt.joint))
    }
    if (state == RoundState.INTRO) {
        restingBoltForce = maxOf(restingBoltForce, strongest)
    } else {
        peakBoltForce = maxOf(peakBoltForce, strongest)
    }
}

/** Prints how hard the bolts pulled while the level settled at its start, against what breaks them. */
fun Round.reportRestingBolts() {
    if (level.bolts.isEmpty()) return
    val breaks = boltBreakForce().toInt()
    println("Level ${level.number}: standing, the bolts pulled at most ${restingBoltForce.toInt()}; one breaks at $breaks.")
}

/** Prints the hardest any bolt was pulled since the last throw began, and starts measuring again for the next. */
fun Round.reportThrownBolts() {
    if (level.bolts.isEmpty()) return
    println("Level ${level.number}: the throw pulled a bolt at most ${peakBoltForce.toInt()}; one breaks at ${boltBreakForce().toInt()}.")
    peakBoltForce = 0f
}

/** Keeps every bolt's marker on its weld, which moves with the first of its two pieces. */
fun moveBoltMarkers(app: App) {
    val joints = app.physics.world.joints
    app.world.forEach(Bolt, Transform) { _, bolt, transform ->
        if (!joints.isAlive(bolt.joint)) return@forEach
        transform.x = joints.firstAnchorXOf(bolt.joint)
        transform.y = joints.firstAnchorYOf(bolt.joint)
    }
}
