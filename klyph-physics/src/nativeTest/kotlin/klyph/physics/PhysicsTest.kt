package klyph.physics

import klyph.entity.Entity
import klyph.entity.Transform
import klyph.entity.World
import klyph.physics.PhysicsConfig
import klyph.physics.PhysicsWorld
import klyph.physics.Shape
import klyph.physics.SoftBodyShape
import klyph.math.Vec2
import klyph.physics.Physics
import klyph.physics.PhysicsBody
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The bridge's [Physics], here because a test that links klyph needs the demo's SDL. Entities follow their bodies: a [Physics] step moves every linked [Transform] to where its body went. */
class PhysicsTest {
    private val dt = (1.0 / 60).seconds
    private val entities = World()

    private fun linked(body: PhysicsBody, transform: Transform = Transform()): Entity {
        val entity = entities.create()
        entities.add(entity, Transform, transform)
        entities.add(entity, PhysicsBody, body)
        return entity
    }

    private fun transform(entity: Entity) = entities.get(entity, Transform)

    @Test
    fun aFallingSpinningBoxCarriesItsEntityWithIt() {
        val physics = Physics(PhysicsWorld())
        val bodies = physics.world.rigidBodies
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        bodies.setAngularVelocity(box, 2f)
        val crate = linked(PhysicsBody.of(box))
        repeat(30) { physics.step(entities, dt) }
        val t = transform(crate)
        assertTrue(t.y > 60f, "it fell: ${t.y}")
        assertEquals(bodies.xOf(box), t.x)
        assertEquals(bodies.yOf(box), t.y)
        assertEquals(bodies.angleOf(box), t.rotation)
        assertEquals(30L, physics.stepCount)
    }

    @Test
    fun aParticleCarriesItsEntityButDoesNotTurnIt() {
        val physics = Physics(PhysicsWorld())
        val p = physics.world.particles.add(10f, 10f)
        val dot = linked(PhysicsBody.of(p), Transform(rotation = 0.5f))
        repeat(10) { physics.step(entities, dt) }
        assertEquals(physics.world.particles.yOf(p), transform(dot).y)
        assertEquals(0.5f, transform(dot).rotation)
    }

    @Test
    fun aSoftBodyCarriesItsEntityByItsMiddleAndTurnsItAsItRolls() {
        val physics = Physics(PhysicsWorld(PhysicsConfig(gravity = Vec2(0f, 0f))))
        val world = physics.world
        val blob = world.softBody(SoftBodyShape.circle(radius = 10f, segments = 12, coreMass = 2f), 100f, 100f)
        val ball = linked(PhysicsBody.of(blob))
        physics.step(entities, dt)
        assertEquals(world.softBodies.centerXOf(blob), transform(ball).x)
        assertEquals(world.softBodies.centerYOf(blob), transform(ball).y)
        assertTrue(abs(transform(ball).rotation) < 0.01f, "not turned yet: ${transform(ball).rotation}")
        // turned a quarter round, all at once
        world.softBodies.rotate(blob, (PI / 2).toFloat())
        physics.step(entities, dt)
        assertTrue(abs(transform(ball).rotation - (PI / 2).toFloat()) < 0.05f, "a quarter turn: ${transform(ball).rotation}")
    }

    @Test
    fun aRemovedBodyLeavesItsEntityWhereItWas() {
        val physics = Physics(PhysicsWorld())
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val crate = linked(PhysicsBody.of(box))
        repeat(5) { physics.step(entities, dt) }
        val y = transform(crate).y
        physics.world.rigidBodies.remove(box)
        repeat(5) { physics.step(entities, dt) }
        assertEquals(y, transform(crate).y)
    }

    @Test
    fun entitiesWithoutABodyAreLeftAlone() {
        val physics = Physics(PhysicsWorld())
        physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val still = entities.create()
        entities.add(still, Transform, Transform(x = 7f, y = 8f))
        repeat(5) { physics.step(entities, dt) }
        assertEquals(7f, transform(still).x)
        assertEquals(8f, transform(still).y)
    }

    @Test
    fun aLinkMadeWithAWorldIsMovedOnlyByThatWorld() {
        val first = Physics(PhysicsWorld())
        val second = Physics(PhysicsWorld())
        // Box 0 of each world: the same slot, so a link without a world could follow either.
        val a = first.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val b = second.world.rigidBody(Shape.box(10f, 10f), 300f, 50f)
        val inFirst = linked(PhysicsBody.of(a, first.world))
        val inSecond = linked(PhysicsBody.of(b, second.world))
        repeat(3) { second.step(entities, dt) }
        repeat(3) { first.step(entities, dt) }
        assertEquals(100f, transform(inFirst).x)
        assertEquals(first.world.rigidBodies.yOf(a), transform(inFirst).y)
        assertEquals(300f, transform(inSecond).x)
        assertEquals(second.world.rigidBodies.yOf(b), transform(inSecond).y)
    }

    @Test
    fun aLinkMadeWithoutAWorldIsLeftAloneByASceneWorld() {
        val app = Physics(PhysicsWorld())
        val scene = Physics(PhysicsWorld()).apply { unboundLinks = UnboundLinks.SKIP }
        val a = app.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        scene.world.rigidBody(Shape.box(10f, 10f), 300f, 50f)
        val crate = linked(PhysicsBody.of(a))
        // The scene's world steps first; it must not take the link from the app's world.
        repeat(3) { scene.step(entities, dt) }
        app.step(entities, dt)
        assertEquals(100f, transform(crate).x, "the scene's world leaves it alone")
        assertEquals(app.world.rigidBodies.yOf(a), transform(crate).y)
    }

    @Test
    fun theOldWorldsLinksStayWhenThePhysicsSwapsItsWorld() {
        val physics = Physics(PhysicsWorld())
        val old = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val bound = linked(PhysicsBody.of(old, physics.world))
        val unbound = linked(PhysicsBody.of(old))
        physics.step(entities, dt)
        val y = transform(bound).y
        physics.world = PhysicsWorld().also { it.rigidBody(Shape.box(10f, 10f), 300f, 50f) }
        repeat(3) { physics.step(entities, dt) }
        assertEquals(100f, transform(bound).x)
        assertEquals(y, transform(bound).y)
        assertEquals(100f, transform(unbound).x, "the handle is the old world's, so the new body in its slot is not followed")
        assertEquals(y, transform(unbound).y)
    }

    @Test
    fun aSwappedWorldIsTheOneThatSteps() {
        val physics = Physics(PhysicsWorld())
        val first = physics.world
        val next = PhysicsWorld()
        val box = next.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        physics.world = next
        physics.step(entities, dt)
        assertTrue(next.rigidBodies.yOf(box) > 50f, "the new world's box fell")
        assertEquals(0, first.rigidBodies.size)
    }
}
