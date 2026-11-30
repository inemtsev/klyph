package klyph.topple

import klyph.app.App
import klyph.collision.Collider
import klyph.collision.CollisionLayers
import klyph.collision.Shape
import klyph.entity.Commands
import klyph.entity.Interpolated
import klyph.entity.Transform
import klyph.math.Vec2
import klyph.physics.Material
import klyph.physics.Motion
import klyph.physics.PhysicsBody
import klyph.physics.PhysicsConfig
import klyph.physics.PhysicsWorld
import klyph.physics.RigidBody
import klyph.physics.SolidGrid
import klyph.physics.physics
import klyph.physics.rigidBody
import klyph.render.Sprite
import kotlin.math.cos
import kotlin.math.sin

// Building a level: a new physics world with the ground and the level's stone walls in its solid
// grid, and an entity for every piece, goblin and bolt, each linked to the body or joint that the
// physics moves. The play scene calls buildRound as it enters, so everything spawned here belongs
// to it and goes when it leaves the stack.

/** How blocks and goblins grip each other: a little more than the default, so towers stand steady. */
private val BLOCK_MATERIAL = Material(friction = 0.6f, staticFriction = 0.8f)

/** The thrown stone bounces a little off what it hits. */
private val SHOT_MATERIAL = Material(friction = 0.5f, staticFriction = 0.6f, restitution = 0.2f)

/**
 * Starts a try at [level]: gives the app's physics a new world holding the level, spawns what it
 * shows, and returns the [Round] that keeps its state. Changing `physics.world` is how a game
 * changes levels; the old world's bodies go with it, and the old level's entities went with the
 * play scene that spawned them.
 */
fun buildRound(app: App, game: Game, level: Level): Round {
    val round = Round(game, level)
    val world = PhysicsWorld(PhysicsConfig(gravity = Vec2(0f, Tuning.GRAVITY), damping = Tuning.DAMPING))
    world.solids = buildSolids(level)
    app.physics.world = world
    val commands = app.commands
    for (wall in level.walls) commands.spawnWall(game.art, wall)
    for (banner in level.banners) commands.spawnProp(game.art.banner, banner.x, banner.bottom + 1f, Tuning.LAYER_BANNERS)
    val bodies = level.pieces.map { piece -> commands.spawnPiece(game.art, world, piece).also { round.pieceKinds[it] = piece.kind } }
    for (spot in level.bolts) commands.spawnBolt(game.art, world, bodies[spot.first], bodies[spot.second], spot)
    for (spot in level.goblins) commands.spawnGoblin(game.art, world, spot)
    return round
}

/**
 * Returns the level's solid grid: the ground along the bottom and the level's walls. Bodies collide
 * with the grid's tiles whatever their layers, and the tiles never move, so this is the cheapest way
 * to give a physics world a floor.
 */
private fun buildSolids(level: Level): SolidGrid {
    val grid = SolidGrid(Tuning.GRID_COLUMNS, Tuning.GRID_ROWS, Tuning.TILE)
    val groundRow = (Tuning.GROUND_Y / Tuning.TILE).toInt()
    for (column in 0 until grid.columns) {
        for (row in groundRow until grid.rows) grid.fill(column, row)
    }
    for (wall in level.walls) {
        for (column in wall.column until wall.column + wall.columns) {
            for (row in wall.row until wall.row + wall.rows) grid.fill(column, row)
        }
    }
    return grid
}

/** Spawns the picture of [wall]: the stone block repeated across it, a little darker than the loose blocks. */
private fun Commands.spawnWall(art: Art, wall: Wall) {
    spawn {
        add(Transform, Transform(wall.left, wall.top))
        val sprite = Sprite.tiled(art.wallTile, wall.width, wall.height, scale = 1f)
        add(Sprite, sprite.apply { layer = Tuning.LAYER_WALLS; color = Tuning.WALL_TINT; originX = 0f; originY = 0f })
    }
}

/**
 * Spawns [piece] and returns its body. The body is built from a klyph [Collider] with
 * `rigidBody(collider, transform)`, so the box is described once, for the physics and for
 * `app.collisions` alike, and the body starts where the [Transform] is, turned as it is turned. The
 * collider stays upright when the body turns, so the game never asks `app.collisions` about pieces;
 * the physics world knows where they really are.
 */
private fun Commands.spawnPiece(art: Art, world: PhysicsWorld, piece: Piece): RigidBody {
    val kind = piece.kind
    val transform = Transform(piece.x, piece.y, rotation = piece.rotation)
    // The collider looks for nothing (mask NONE): the physics does the colliding.
    val collider = Collider(Shape.Box(kind.width, kind.height), layers = Layers.BLOCK, mask = CollisionLayers.NONE)
    val body = world.rigidBody(collider, transform, density = kind.density, material = BLOCK_MATERIAL)
    spawn {
        add(Transform, transform)
        add(Collider, collider)
        add(Sprite, Sprite(art.pieceOf(kind), kind.width, kind.height, layer = Tuning.LAYER_BLOCKS))
        // After every physics step the entity's Transform is put where the body is, turned with it,
        // and Interpolated draws it between the last two steps, so it moves smoothly at any frame rate.
        add(PhysicsBody, PhysicsBody.of(body))
        add(Interpolated, Interpolated)
        add(Block, Block(kind, body))
    }
    return body
}

/**
 * Bolts [first] and [second] together where [spot] says, and spawns the bolt's marker. A weld holds
 * two bodies as if they were one, at the angle they have now, until it is pulled harder than its
 * `breakForce`; then the physics removes it and reports it in `world.events`. The force is a raw
 * force, mass times acceleration, so it is worked out from a weight: a long plank's mass, from its
 * area and density, times gravity.
 */
private fun Commands.spawnBolt(art: Art, world: PhysicsWorld, first: RigidBody, second: RigidBody, spot: BoltSpot) {
    val weld = world.joints.weld(first, second, spot.x, spot.y, breakForce = boltBreakForce())
    spawn {
        add(Transform, Transform(spot.x, spot.y))
        add(Sprite, Sprite(art.bolt, layer = Tuning.LAYER_BOLTS))
        add(Bolt, Bolt(weld))
    }
}

/**
 * Returns the force that snaps a bolt: [Tuning.BOLT_STRENGTH] times a long plank's weight, its mass
 * (from its area and density, as the physics works it out) times gravity. The physics has no mass
 * or weight to ask a body for, so it is worked out here.
 */
fun boltBreakForce(): Float {
    val plank = PieceKind.LONG_PLANK
    return plank.width * plank.height * plank.density * Tuning.GRAVITY * Tuning.BOLT_STRENGTH
}

/**
 * Spawns a goblin guard standing at [spot]. Its body is a box a little narrower than its picture,
 * whose bottom is the goblin's feet; it tips and falls like any block.
 */
private fun Commands.spawnGoblin(art: Art, world: PhysicsWorld, spot: GoblinSpot) {
    val transform = Transform(spot.x, spot.bottom - Tuning.GOBLIN_HEIGHT / 2)
    val offsetY = (Tuning.GOBLIN_HEIGHT - Tuning.GOBLIN_BODY_HEIGHT) / 2
    val collider = Collider(
        Shape.Box(Tuning.GOBLIN_BODY_WIDTH, Tuning.GOBLIN_BODY_HEIGHT),
        offsetY = offsetY,
        layers = Layers.GOBLIN,
        mask = CollisionLayers.NONE,
    )
    val body = world.rigidBody(collider, transform, density = Tuning.GOBLIN_DENSITY, material = BLOCK_MATERIAL)
    spawn {
        add(Transform, transform)
        add(Collider, collider)
        add(Sprite, Sprite(art.goblin, Tuning.GOBLIN_WIDTH, Tuning.GOBLIN_HEIGHT, layer = Tuning.LAYER_GOBLINS))
        add(PhysicsBody, PhysicsBody.of(body))
        add(Interpolated, Interpolated)
        add(Goblin, Goblin(body, transform.y))
    }
}

/**
 * Throws a stone from the sling's pouch at [angle] above the horizon and [speed], and returns its
 * entity. A fast stone could cross a thin plank between two substeps and come out the other side,
 * so it is a [Motion.BULLET]: the physics sweeps it along its whole move every substep and stops it
 * where it first touches something.
 */
fun Commands.spawnShot(art: Art, world: PhysicsWorld, angle: Float, speed: Float): klyph.entity.Entity {
    val transform = Transform(Tuning.POUCH_X, Tuning.POUCH_Y)
    val collider = Collider(Shape.Circle(Tuning.SHOT_RADIUS), layers = Layers.SHOT, mask = CollisionLayers.NONE)
    val body = world.rigidBody(collider, transform, density = Tuning.SHOT_DENSITY, material = SHOT_MATERIAL)
    world.rigidBodies.setMotion(body, Motion.BULLET)
    // There is no impulse to apply: a throw sets the velocity outright. y grows down, so up is negative.
    world.rigidBodies.setVelocity(body, vx = cos(angle) * speed, vy = -sin(angle) * speed)
    return spawn {
        add(Transform, transform)
        add(Collider, collider)
        add(Sprite, Sprite(art.shot, Tuning.SHOT_SIZE, Tuning.SHOT_SIZE, layer = Tuning.LAYER_SHOT))
        add(PhysicsBody, PhysicsBody.of(body))
        add(Interpolated, Interpolated)
        add(Shot, Shot(body))
    }
}
