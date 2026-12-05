package samples.physics

import klyph.app.Phase
import klyph.entity.Transform
import klyph.entity.World
import klyph.physics.Physics
import klyph.physics.PhysicsBody
import klyph.physics.PhysicsConfig
import klyph.physics.PhysicsWorld
import klyph.physics.RigidBody
import klyph.physics.Shape
import klyph.physics.addPhysics
import klyph.physics.physics
import klyph.physics.rigidBody
import klyph.platform.Scancode
import klyph.scene.buildScene
import samples.Sample
import samples.assertPrints
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class AppSamples {
    @Sample
    fun physics() {
        // In an app, App.addPhysics makes the Physics and steps it every fixed step.
        val physics = Physics(PhysicsWorld())
        val entities = World()
        val crate = physics.world.rigidBody(Shape.box(20f, 20f), x = 100f, y = 0f)
        val entity = entities.create()
        entities.add(entity, Transform, Transform())
        entities.add(entity, PhysicsBody, PhysicsBody.of(crate))

        repeat(30) { physics.step(entities, 1.seconds / 60) }

        // The entity's Transform is where the crate fell to.
        val transform = entities.get(entity, Transform)
        assertPrints(transform.x, "100.0")
        assertTrue(transform.y > 50f)
        assertPrints(physics.stepCount, "30")
    }

    @Sample
    fun physicsBody() {
        val world = PhysicsWorld()
        val crate = world.rigidBody(Shape.box(20f, 20f), x = 0f, y = 0f)
        val drop = world.particles.add(x = 0f, y = 0f)
        // One link type for rigid bodies, soft bodies and particles. The handle knows its world, so
        // only the world that steps the body moves the entity, and it stays put while another steps.
        assertPrints(PhysicsBody.of(crate), "PhysicsBody(RigidBody(slot=0, generation=0))")
        assertPrints(PhysicsBody.of(drop), "PhysicsBody(Particle(slot=0, generation=0))")
    }

    @Sample
    fun entityOrNull() {
        val physics = Physics(PhysicsWorld())
        val entities = World()
        val crate = physics.world.rigidBody(Shape.box(20f, 20f), x = 100f, y = 0f)
        val entity = entities.create()
        entities.add(entity, Transform, Transform())
        entities.add(entity, PhysicsBody, PhysicsBody.of(crate))

        // Found once a step has moved the entity to its crate.
        assertTrue(physics.entityOrNull(crate) == null)
        physics.step(entities, 1.seconds / 60)
        assertTrue(physics.entityOrNull(crate) == entity)

        // A removed crate has no entity, even before the next step.
        physics.world.rigidBodies.remove(crate)
        assertTrue(physics.entityOrNull(crate) == null)
    }

    @Sample
    fun addPhysics() {
        val table = buildScene("table") {
            addSystem(Phase.FIXED_UPDATE) { app ->
                // Before the step: Space kicks the ball up.
                val ball = app.resources.get<Ball>().body
                if (app.input.keyboard.isJustPressed(Scancode.SPACE)) app.physics.world.rigidBodies.setVelocity(ball, vx = 0f, vy = -400f)
            }
            // A new world each time the table enters, stepped here while the table is on top.
            addPhysics { PhysicsWorld(PhysicsConfig(substeps = 8)) }
            addSystem(Phase.FIXED_UPDATE) { app ->
                // After the step: read what it did.
                if (app.physics.world.events.contactsBegun.size > 0) println("Bump!")
            }
            // Builds the level in the new world: addPhysics makes it before every onEnter action runs.
            onEnter { app ->
                val world = app.physics.world
                val ball = world.rigidBody(Shape.circle(8f), x = 200f, y = 100f)
                app.resources.insert(Ball(ball))
                app.commands.spawn {
                    add(Transform, Transform())
                    add(PhysicsBody, PhysicsBody.of(ball))
                }
            }
        }
        assertPrints(table, "Scene(name=table, systems=3)")
    }
}

/** The ball of the table in [AppSamples.addPhysics]. */
class Ball(val body: RigidBody) {
    override fun toString(): String = "Ball($body)"
}
