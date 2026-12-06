package klyph.physics

import klyph.entity.Entity
import klyph.entity.Transform
import klyph.entity.World
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/** [Physics.entityOrNull]: the entity the last follow moved to a body, from a table the follow fills. */
class EntityOrNullTest {
    private val dt = (1.0 / 60).seconds
    private val entities = World()

    private fun linked(body: PhysicsBody): Entity {
        val entity = entities.create()
        entities.add(entity, Transform, Transform())
        entities.add(entity, PhysicsBody, body)
        return entity
    }

    @Test
    fun eachKindOfBodyFindsItsEntityAfterAStep() {
        val physics = Physics(PhysicsWorld())
        val world = physics.world
        val box = world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val blob = world.softBody(SoftBodyShape.circle(radius = 10f, segments = 12, coreMass = 2f), 200f, 50f)
        val drop = world.particles.add(300f, 50f)
        val crate = linked(PhysicsBody.of(box))
        val ball = linked(PhysicsBody.of(blob))
        val dot = linked(PhysicsBody.of(drop))
        physics.step(entities, dt)
        assertEquals(crate, physics.entityOrNull(box))
        assertEquals(ball, physics.entityOrNull(blob))
        assertEquals(dot, physics.entityOrNull(drop))
    }

    @Test
    fun aLinkAddedSinceTheLastFollowIsFoundByTheNext() {
        val physics = Physics(PhysicsWorld())
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        physics.step(entities, dt)
        val crate = linked(PhysicsBody.of(box))
        assertNull(physics.entityOrNull(box), "not followed yet")
        physics.follow(entities)
        assertEquals(crate, physics.entityOrNull(box))
    }

    @Test
    fun aBodyWithNoLinkHasNoEntity() {
        val physics = Physics(PhysicsWorld())
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val other = physics.world.rigidBody(Shape.box(10f, 10f), 200f, 50f)
        linked(PhysicsBody.of(other))
        physics.step(entities, dt)
        assertNull(physics.entityOrNull(box))
    }

    @Test
    fun aRemovedBodyHasNoEntityEvenOnceANewBodyTakesItsSlot() {
        val physics = Physics(PhysicsWorld())
        val bodies = physics.world.rigidBodies
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        linked(PhysicsBody.of(box))
        physics.step(entities, dt)
        bodies.remove(box)
        assertNull(physics.entityOrNull(box), "removed, before the next step")
        val next = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        assertEquals(box.index, next.index)
        val nextCrate = linked(PhysicsBody.of(next))
        physics.step(entities, dt)
        assertNull(physics.entityOrNull(box))
        assertEquals(nextCrate, physics.entityOrNull(next), "the old link, walked first or last, does not hide the new one")
    }

    @Test
    fun aDestroyedEntityIsNotReturned() {
        val physics = Physics(PhysicsWorld())
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val crate = linked(PhysicsBody.of(box))
        physics.step(entities, dt)
        entities.destroy(crate)
        assertNull(physics.entityOrNull(box))
    }

    @Test
    fun aRemovedLinkIsNotFoundAfterTheNextFollow() {
        val physics = Physics(PhysicsWorld())
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val crate = linked(PhysicsBody.of(box))
        physics.step(entities, dt)
        entities.remove(crate, PhysicsBody)
        physics.step(entities, dt)
        assertNull(physics.entityOrNull(box))
    }

    @Test
    fun anotherWorldsBodyHasNoEntity() {
        val first = Physics(PhysicsWorld())
        val second = Physics(PhysicsWorld())
        val a = first.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val b = second.world.rigidBody(Shape.box(10f, 10f), 300f, 50f)
        val inFirst = linked(PhysicsBody.of(a))
        val inSecond = linked(PhysicsBody.of(b))
        first.step(entities, dt)
        second.step(entities, dt)
        assertEquals(inFirst, first.entityOrNull(a))
        assertEquals(inSecond, second.entityOrNull(b))
        assertNull(first.entityOrNull(b))
        assertNull(second.entityOrNull(a))
    }

    @Test
    fun aSwappedWorldsBodiesAreFoundOnlyAfterItsFirstFollow() {
        val physics = Physics(PhysicsWorld())
        val old = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        linked(PhysicsBody.of(old))
        physics.step(entities, dt)
        val next = PhysicsWorld()
        val box = next.rigidBody(Shape.box(10f, 10f), 300f, 50f)
        val crate = linked(PhysicsBody.of(box))
        physics.world = next
        assertNull(physics.entityOrNull(box))
        assertNull(physics.entityOrNull(old), "the old world's body is another world's now")
        physics.step(entities, dt)
        assertEquals(crate, physics.entityOrNull(box))
    }

    @Test
    fun twoEntitiesLinkedToOneBodyGiveTheOneFollowedLast() {
        val physics = Physics(PhysicsWorld())
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        linked(PhysicsBody.of(box))
        val second = linked(PhysicsBody.of(box))
        physics.step(entities, dt)
        assertEquals(second, physics.entityOrNull(box))
    }
}
