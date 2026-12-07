package samples.physics

import klyph.collision.CollisionLayers
import klyph.math.Vec2
import klyph.physics.BodyKind
import klyph.physics.ContactResponse
import klyph.physics.Motion
import klyph.physics.PhysicsConfig
import klyph.physics.PhysicsLayers
import klyph.physics.PhysicsWorld
import klyph.physics.Shape
import klyph.physics.SolidCollision
import klyph.physics.SolidGrid
import klyph.physics.rigidBody
import samples.Sample
import samples.assertPrints
import kotlin.math.PI
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class RigidBodySamples {
    @Sample
    fun rigidBody() {
        val world = PhysicsWorld()
        val ground = world.rigidBody(Shape.box(400f, 20f), x = 0f, y = 100f, kind = BodyKind.STATIC)
        val crate = world.rigidBody(Shape.box(20f, 20f), x = 0f, y = 0f)

        repeat(120) { world.step(1.seconds / 60) }

        // It fell and came to rest on the ground's top, at y = 90, with its middle 10 above that.
        assertTrue(world.rigidBodies.yOf(crate) in 79f..81f)
        assertPrints(world.rigidBodies.kindOf(ground), "STATIC")
    }

    @Sample
    fun add() {
        val world = PhysicsWorld()
        // A hammer: a long handle and a heavy head, as one body that turns about its centre of mass.
        val handle = Shape.box(width = 6f, height = 40f, y = 10f)
        val head = Shape.box(width = 24f, height = 10f, y = -15f)
        val hammer = world.rigidBodies.add(listOf(handle, head), x = 0f, y = 0f)
        assertPrints(world.rigidBodies.shapesOf(hammer).size, "2")
        // The centre of mass is nearer the head, above the shapes' origin.
        assertTrue(world.rigidBodies.yOf(hammer) < 0f)
    }

    @Sample
    fun originXOf() {
        val world = PhysicsWorld()
        // A hammer: the handle is made around (0, 0) and the head sits above it.
        val handle = Shape.box(width = 6f, height = 40f, y = 10f)
        val head = Shape.box(width = 24f, height = 10f, y = -15f)
        val hammer = world.rigidBodies.add(listOf(handle, head), x = 100f, y = 50f)
        // The body is put at (100, 50) by its origin, and its centre of mass lies off it.
        assertTrue(world.rigidBodies.originXOf(hammer) in 99.9f..100.1f)
        assertTrue(world.rigidBodies.originYOf(hammer) in 49.9f..50.1f)
        assertTrue(world.rigidBodies.yOf(hammer) < 50f)
    }

    @Sample
    fun remove() {
        val world = PhysicsWorld()
        val crate = world.rigidBody(Shape.box(20f, 20f), x = 0f, y = 0f)
        world.rigidBodies.remove(crate)
        // A new body takes the slot, but not the handle: the old one stays dead.
        val barrel = world.rigidBody(Shape.circle(10f), x = 50f, y = 0f)
        assertPrints(crate, "RigidBody(slot=0, generation=0)")
        assertPrints(barrel, "RigidBody(slot=0, generation=1)")
        assertPrints(world.rigidBodies.isAlive(crate), "false")
        assertFailsWith<IllegalArgumentException> { world.rigidBodies.xOf(crate) }
    }

    @Sample
    fun disable() {
        val world = PhysicsWorld()
        val crate = world.rigidBody(Shape.box(20f, 20f), x = 0f, y = 0f)
        // Out of the world: it hangs where it is, and its handle still works.
        world.rigidBodies.disable(crate)
        repeat(30) { world.step(1.seconds / 60) }
        assertPrints(world.rigidBodies.yOf(crate), "0.0")
        assertPrints(world.rigidBodies.isEnabled(crate), "false")
        // Back in, it falls from there.
        world.rigidBodies.enable(crate)
        repeat(30) { world.step(1.seconds / 60) }
        assertTrue(world.rigidBodies.yOf(crate) > 0f)
    }

    @Sample
    fun setKind() {
        val world = PhysicsWorld()
        val crate = world.rigidBody(Shape.box(20f, 20f), x = 0f, y = 0f)
        val inverseMass = world.rigidBodies.inverseMassOf(crate)
        // Held still in mid-air, as a kinematic body nothing pushes.
        world.rigidBodies.setKind(crate, BodyKind.KINEMATIC)
        repeat(30) { world.step(1.seconds / 60) }
        assertPrints(world.rigidBodies.yOf(crate), "0.0")
        // Let go, it has its mass back and falls from rest.
        world.rigidBodies.setKind(crate, BodyKind.DYNAMIC)
        assertTrue(world.rigidBodies.inverseMassOf(crate) == inverseMass)
        assertPrints(world.rigidBodies.velocityYOf(crate), "0.0")
    }

    @Sample
    fun shapes() {
        val ball = Shape.circle(radius = 8f)
        val crate = Shape.box(width = 20f, height = 20f)
        val pill = Shape.capsule(length = 30f, radius = 5f)
        val wedge = Shape.polygon(listOf(Vec2(0f, 0f), Vec2(30f, 0f), Vec2(0f, -20f)))
        assertPrints(crate, "Shape(POLYGON, vertices=4, radius=0.0)")
        assertPrints(ball.contains(0f, 7f), "true")
        assertPrints(pill.vertexCount, "2")
        assertPrints(wedge.area, "300.0")
    }

    @Sample
    fun forEach() {
        val world = PhysicsWorld()
        repeat(3) { world.rigidBody(Shape.circle(5f), x = it * 20f, y = 0f) }
        var count = 0
        world.rigidBodies.forEach { body -> if (world.rigidBodies.kindOf(body) == BodyKind.DYNAMIC) count++ }
        assertPrints(count, "3")
    }

    @Sample
    fun setVelocity() {
        val world = PhysicsWorld()
        val puck = world.rigidBody(Shape.circle(5f), x = 0f, y = 0f)
        world.rigidBodies.setVelocity(puck, vx = 300f, vy = 0f)
        world.rigidBodies.setAngularVelocity(puck, PI.toFloat())
        assertPrints(world.rigidBodies.velocityXOf(puck), "300.0")
    }

    @Sample
    fun setLinearDamping() {
        val world = PhysicsWorld(PhysicsConfig(gravity = Vec2(0f, 0f), damping = 0f))
        val puck = world.rigidBody(Shape.circle(5f), x = 0f, y = 0f)
        val balloon = world.rigidBody(Shape.circle(5f), x = 0f, y = 50f)
        // The balloon loses speed through the air; the puck, with none of its own, keeps all of it.
        world.rigidBodies.setLinearDamping(balloon, 3f)
        world.rigidBodies.setVelocity(puck, vx = 100f, vy = 0f)
        world.rigidBodies.setVelocity(balloon, vx = 100f, vy = 0f)

        repeat(60) { world.step(1.seconds / 60) }

        assertPrints(world.rigidBodies.velocityXOf(puck), "100.0")
        // exp(-3) of its speed is left after a second
        assertTrue(world.rigidBodies.velocityXOf(balloon) in 4f..6f)
        assertPrints(world.rigidBodies.linearDampingOf(balloon), "3.0")
    }

    @Sample
    fun setAngularDamping() {
        val world = PhysicsWorld(PhysicsConfig(gravity = Vec2(0f, 0f), damping = 0f))
        val wheel = world.rigidBody(Shape.circle(10f), x = 0f, y = 0f)
        world.rigidBodies.setAngularDamping(wheel, 1f)
        world.rigidBodies.setAngularVelocity(wheel, 10f)

        repeat(60) { world.step(1.seconds / 60) }

        // exp(-1) of its spin is left after a second
        assertTrue(world.rigidBodies.angularVelocityOf(wheel) in 3.5f..3.9f)
        assertPrints(world.rigidBodies.angularDampingOf(wheel), "1.0")
    }

    @Sample
    fun addVelocity() {
        val world = PhysicsWorld()
        val puck = world.rigidBody(Shape.circle(5f), x = 0f, y = 0f)
        world.rigidBodies.setVelocity(puck, vx = 100f, vy = 0f)
        world.rigidBodies.addVelocity(puck, vx = 50f, vy = -20f)
        assertPrints(world.rigidBodies.velocityXOf(puck), "150.0")
        assertPrints(world.rigidBodies.velocityYOf(puck), "-20.0")
    }

    @Sample
    fun applyImpulse() {
        val world = PhysicsWorld()
        val ball = world.rigidBody(Shape.circle(10f), x = 0f, y = 0f)
        val mass = 1f / world.rigidBodies.inverseMassOf(ball)
        // Through the centre of mass: it moves, it does not spin.
        world.rigidBodies.applyImpulse(ball, ix = 300f * mass, iy = 0f)
        assertTrue(world.rigidBodies.velocityXOf(ball) in 299.9f..300.1f)
        assertPrints(world.rigidBodies.angularVelocityOf(ball), "0.0")
        // At the top edge, above the centre, a push right also spins it, clockwise on screen.
        val crate = world.rigidBody(Shape.box(20f, 20f), x = 100f, y = 0f)
        world.rigidBodies.applyImpulse(crate, ix = 100f, iy = 0f, x = 100f, y = -10f)
        assertTrue(world.rigidBodies.angularVelocityOf(crate) > 0f)
    }

    @Sample
    fun applyAngularImpulse() {
        val world = PhysicsWorld()
        val wheel = world.rigidBody(Shape.circle(10f), x = 0f, y = 0f)
        world.rigidBodies.applyAngularImpulse(wheel, impulse = 200f)
        assertTrue(world.rigidBodies.angularVelocityOf(wheel) > 0f)
        assertPrints(world.rigidBodies.velocityXOf(wheel), "0.0")
    }

    @Sample
    fun moveKinematic() {
        val world = PhysicsWorld()
        val lift = world.rigidBody(Shape.box(60f, 10f), x = 0f, y = 200f, kind = BodyKind.KINEMATIC)
        // Moved where it is told over the next step, pushing what stands on it on the way.
        world.rigidBodies.moveKinematic(lift, x = 0f, y = 190f)
        world.step(1.seconds / 60)
        assertPrints(world.rigidBodies.yOf(lift), "190.0")
    }

    @Sample
    fun setMotion() {
        val world = PhysicsWorld()
        val shot = world.rigidBody(Shape.circle(2f), x = 0f, y = 0f)
        // Swept each substep, so it can go as fast as it likes and never passes through a wall.
        world.rigidBodies.setMotion(shot, Motion.BULLET)
        world.rigidBodies.setVelocity(shot, 8_000f, 0f)
        assertPrints(world.rigidBodies.motionOf(shot), "BULLET")
    }

    @Sample
    fun setResponse() {
        val world = PhysicsWorld()
        val zone = world.rigidBody(Shape.box(100f, 100f), x = 0f, y = 0f, kind = BodyKind.STATIC)
        world.rigidBodies.setResponse(zone, ContactResponse.SENSE)
        val crate = world.rigidBody(Shape.box(10f, 10f), x = 0f, y = -20f)
        world.step(1.seconds / 60)
        // A sensor pushes nothing: the crate is inside it, and it reports that.
        assertPrints(world.events.sensorsEntered.size, "1")
        assertTrue(world.rigidBodies.yOf(crate) > -20f)
    }

    @Sample
    fun setLayers() {
        val world = PhysicsWorld()
        val ghosts = CollisionLayers.of(3)
        val ghost = world.rigidBody(Shape.circle(8f), x = 0f, y = 0f)
        // On its own layer, and colliding with no other body. The level still holds it up.
        world.rigidBodies.setLayers(ghost, layers = ghosts, mask = CollisionLayers.NONE)
        assertPrints(world.rigidBodies.layersOf(ghost) == ghosts, "true")
    }

    @Sample
    fun setSolidCollision() {
        val world = PhysicsWorld()
        // A floor of 16-unit tiles along row 9, its top at y = 144.
        val grid = SolidGrid(columns = 20, rows = 10, tileSize = 16f)
        for (column in 0 until 20) grid.fill(column, 9)
        world.solids = grid
        val ghost = world.rigidBody(Shape.box(20f, 20f), x = 160f, y = 100f)
        world.rigidBodies.setSolidCollision(ghost, SolidCollision.PASS)
        assertPrints(world.rigidBodies.solidCollisionOf(ghost), "PASS")

        repeat(60) { world.step(1.seconds / 60) }

        // It fell through the floor.
        assertTrue(world.rigidBodies.yOf(ghost) > 160f)
    }

    @Sample
    fun wake() {
        val world = PhysicsWorld()
        world.rigidBody(Shape.box(400f, 20f), x = 0f, y = 20f, kind = BodyKind.STATIC)
        val crate = world.rigidBody(Shape.box(20f, 20f), x = 0f, y = 0f)
        repeat(120) { world.step(1.seconds / 60) }
        assertPrints(world.rigidBodies.isAsleep(crate), "true")
        world.rigidBodies.wake(crate)
        assertPrints(world.rigidBodies.isAsleep(crate), "false")
    }

    @Sample
    fun worldXOf() {
        val world = PhysicsWorld()
        val bar = world.rigidBody(Shape.box(40f, 4f), x = 100f, y = 50f, angle = (PI / 2).toFloat())
        // The bar's right end, in its own frame, after a quarter turn clockwise: straight below.
        assertTrue(world.rigidBodies.worldXOf(bar, 20f, 0f) in 99.9f..100.1f)
        assertTrue(world.rigidBodies.worldYOf(bar, 20f, 0f) in 69.9f..70.1f)
    }

    @Sample
    fun contains() {
        val world = PhysicsWorld()
        val ball = world.rigidBody(Shape.circle(10f), x = 0f, y = 0f)
        assertPrints(world.rigidBodies.contains(ball, 5f, 5f), "true")
        assertPrints(world.rigidBodies.contains(ball, 9f, 9f), "false")
    }
}

class LayerSamples {
    @Sample
    fun layers() {
        val world = PhysicsWorld()
        val player = CollisionLayers.of(0)
        val coins = CollisionLayers.of(1)
        val coin = world.rigidBody(Shape.circle(4f), x = 0f, y = 0f)
        // Coins collide with the player, not with each other. The level holds them whatever the mask.
        world.rigidBodies.setLayers(coin, layers = coins, mask = player)
        assertPrints(PhysicsLayers.collide(coins, player, coins, player), "false")
        assertPrints(PhysicsLayers.collide(coins, player, player, CollisionLayers.ALL), "true")
    }
}
