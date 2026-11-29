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

/** Keeps every bolt's marker on its weld, which moves with the first of its two pieces. */
fun moveBoltMarkers(app: App) {
    val joints = app.physics.world.joints
    app.world.forEach(Bolt, Transform) { _, bolt, transform ->
        if (!joints.isAlive(bolt.joint)) return@forEach
        transform.x = joints.firstAnchorXOf(bolt.joint)
        transform.y = joints.firstAnchorYOf(bolt.joint)
    }
}
