package klyph.topple

import klyph.app.App
import klyph.collision.CollisionLayers
import klyph.entity.ComponentType
import klyph.physics.Joint
import klyph.physics.RigidBody
import klyph.physics.physics

// The game's own components. Each says what an entity is in the game; the physics body that moves
// it is in its PhysicsBody link, and the handle is kept here too, so a system can ask the physics
// world about it.

/**
 * The collision layers of the game's bodies. The physics puts each body on the layers of the
 * collider it is built from; every body collides with every other, so the layers only say what a
 * body is.
 */
object Layers {
    val BLOCK: CollisionLayers = CollisionLayers.of(1)
    val GOBLIN: CollisionLayers = CollisionLayers.of(2)
    val SHOT: CollisionLayers = CollisionLayers.of(3)
}

/** A piece of a tower: what it is made of, and its body. */
class Block(val kind: PieceKind, val body: RigidBody) {
    override fun toString(): String = "Block($kind, $body)"

    companion object : ComponentType<Block>("Block")
}

/**
 * Returns the piece of the tower whose body is [body], or `null` if it is no piece. The physics
 * finds the entity it last moved to the body, and the entity's [Block] says what the piece is made of.
 */
fun blockOrNull(app: App, body: RigidBody): Block? =
    app.physics.entityOrNull(body)?.let { app.world.getOrNull(it, Block) }

/**
 * A goblin guard: its body, the y it stood at when the level started, and what the rules need to
 * know about it.
 */
class Goblin(val body: RigidBody, val startY: Float) {
    /** Set once the goblin is down, so it is counted once. */
    var isDown = false

    /** Whether it touches the level's solid ground or floors, kept up to date from the physics' contacts. */
    var isOnSolids = false

    override fun toString(): String = "Goblin($body, down=$isDown)"

    companion object : ComponentType<Goblin>("Goblin")
}

/** The marker of an iron bolt, drawn where its [joint], a weld, holds its two pieces together. */
class Bolt(val joint: Joint) {
    override fun toString(): String = "Bolt($joint)"

    companion object : ComponentType<Bolt>("Bolt")
}

/** The knight beside the sling, whose picture changes when a level is cleared. */
class Knight {
    override fun toString(): String = "Knight"

    companion object : ComponentType<Knight>("Knight")
}

/** A thrown stone: its body, and the clocks that tell when it has stopped. */
class Shot(val body: RigidBody) {
    /** Seconds since it left the sling. */
    var flightSeconds = 0f

    /** Seconds it has been slower than [Tuning.SHOT_STILL_SPEED] in a row. */
    var stillSeconds = 0f

    /** Whether it touches the ground or a wall, kept up to date from the physics' contacts. */
    var isOnSolids = false

    override fun toString(): String = "Shot($body, flight=$flightSeconds)"

    companion object : ComponentType<Shot>("Shot")
}
