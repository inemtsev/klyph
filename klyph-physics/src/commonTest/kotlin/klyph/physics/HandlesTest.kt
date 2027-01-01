package klyph.physics

import klyph.entity.Transform
import klyph.math.Vec2
import klyph.entity.World
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Handles carry a generation and a world's number, so one kept after its thing is removed, or passed to another world, is caught. */
class HandlesTest {
    private val dt = (1.0 / 60).seconds

    @Test
    fun aRemovedBodysHandleIsDeadAndItsEntityStaysWhenANewBodyTakesTheSlot() {
        val physics = Physics(PhysicsWorld())
        val bodies = physics.world.rigidBodies
        val entities = World()
        val old = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val crate = entities.create()
        entities.add(crate, Transform, Transform(x = -1f, y = -1f))
        entities.add(crate, PhysicsBody, PhysicsBody.of(old))
        physics.step(entities, dt)
        val x = entities.get(crate, Transform).x
        val y = entities.get(crate, Transform).y

        bodies.remove(old)
        val next = physics.world.rigidBody(Shape.box(10f, 10f), 300f, 50f)
        assertEquals(old.index, next.index, "the new body took the slot")
        assertNotEquals(old, next)
        assertFalse(bodies.isAlive(old))
        assertTrue(bodies.isAlive(next))
        assertEquals("RigidBody(slot=0, generation=0) was removed.", assertFailsWith<IllegalArgumentException> { bodies.xOf(old) }.message)
        assertFailsWith<IllegalArgumentException> { bodies.setVelocity(old, 1f, 0f) }
        assertFailsWith<IllegalArgumentException> { bodies.remove(old) }
        assertFailsWith<IllegalArgumentException> { physics.world.joints.hinge(old, JointEnd.WORLD, 0f, 0f) }

        repeat(5) { physics.step(entities, dt) }
        assertEquals(x, entities.get(crate, Transform).x, "the entity stays where its body was")
        assertEquals(y, entities.get(crate, Transform).y)
        assertTrue(bodies.yOf(next) > 50f, "the new body fell on its own")
    }

    @Test
    fun aRemovedParticlesHandleIsDeadAndItsEntityStays() {
        val physics = Physics(PhysicsWorld())
        val particles = physics.world.particles
        val entities = World()
        val old = particles.add(10f, 10f)
        val dot = entities.create()
        entities.add(dot, Transform, Transform(x = -1f, y = -1f))
        entities.add(dot, PhysicsBody, PhysicsBody.of(old))
        physics.step(entities, dt)
        val y = entities.get(dot, Transform).y

        particles.remove(old)
        val next = particles.add(200f, 10f)
        assertEquals(old.index, next.index)
        assertFalse(particles.isAlive(old))
        assertEquals("$old was removed.", assertFailsWith<IllegalArgumentException> { particles.yOf(old) }.message)
        assertFailsWith<IllegalArgumentException> { physics.world.setVelocity(old, 0f, 1f) }
        assertFailsWith<IllegalArgumentException> { physics.world.constraints.pin(old) }
        assertFailsWith<IllegalArgumentException> { physics.world.events.isOnFloor(old) }

        repeat(5) { physics.step(entities, dt) }
        assertEquals(10f, entities.get(dot, Transform).x)
        assertEquals(y, entities.get(dot, Transform).y)
    }

    @Test
    fun aRemovedJointsHandleIsDeadWhenANewJointTakesTheSlot() {
        val world = PhysicsWorld()
        val joints = world.joints
        val wheel = world.rigidBody(Shape.circle(10f), 100f, 100f)
        val old = joints.hinge(wheel, JointEnd.WORLD, 100f, 100f)
        joints.remove(old)
        val next = joints.weld(wheel, JointEnd.WORLD, 100f, 100f)
        assertEquals(old.index, next.index)
        assertFalse(joints.isAlive(old))
        assertTrue(joints.isAlive(next))
        assertEquals("$old was removed.", assertFailsWith<IllegalArgumentException> { joints.forceOf(old) }.message)
        assertFailsWith<IllegalArgumentException> { joints.setMotor(old, 1f, 1f) }
        assertEquals(JointKind.WELD, joints.kindOf(next))
    }

    @Test
    fun aBrokenJointIsReportedAsTheHandleTheGameHolds() {
        val world = PhysicsWorld()
        val box = world.rigidBody(Shape.box(10f, 10f), 100f, 100f)
        val weld = world.joints.weld(box, JointEnd.WORLD, 100f, 95f, breakForce = 1f)
        world.step(1f / 60f)
        assertEquals(1, world.events.brokenJointCount)
        assertEquals(weld, world.events.brokenJointAt(0))
        assertFalse(world.joints.isAlive(weld))
        val next = world.joints.hinge(box, JointEnd.WORLD, 100f, 100f)
        assertEquals(weld.index, next.index, "the next joint takes the broken one's slot")
        assertNotEquals(next, world.events.brokenJointAt(0))
    }

    @Test
    fun aHandleOfOneWorldIsRefusedByAnother() {
        val a = PhysicsWorld()
        val b = PhysicsWorld()
        val box = a.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        b.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        val drop = a.particles.add(0f, 0f)
        b.particles.add(0f, 0f)
        assertFalse(b.rigidBodies.isAlive(box), "the same slot in the other world")
        assertEquals("$box belongs to another world.", assertFailsWith<IllegalArgumentException> { b.rigidBodies.xOf(box) }.message)
        assertEquals("$drop belongs to another world.", assertFailsWith<IllegalArgumentException> { b.particles.xOf(drop) }.message)
        assertFailsWith<IllegalArgumentException> { b.joints.hinge(box, JointEnd.WORLD, 0f, 0f) }
        assertFailsWith<IllegalArgumentException> { b.attach(drop, b.rigidBodies.add(0f, 0f)) }
        assertTrue(a.rigidBodies.isAlive(box))
    }

    @Test
    fun aClearedStoresHandlesAreAllDead() {
        val world = PhysicsWorld()
        val old = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        world.rigidBodies.clear()
        assertFalse(world.rigidBodies.isAlive(old))
        val next = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        assertEquals(old.index, next.index)
        assertFalse(world.rigidBodies.isAlive(old))
        assertFailsWith<IllegalArgumentException> { world.rigidBodies.xOf(old) }
    }

    @Test
    fun aSlotsGenerationWrapsToZero() {
        val bodies = PhysicsWorld().rigidBodies
        val first = bodies.add(0f, 0f)
        bodies.remove(first)
        bodies.generations.generation[first.index] = HandleBits.GENERATION_MASK
        val last = bodies.add(0f, 0f)
        assertEquals("RigidBody(slot=0, generation=${HandleBits.GENERATION_MASK})", last.toString())
        bodies.remove(last)
        val wrapped = bodies.add(0f, 0f)
        assertEquals("RigidBody(slot=0, generation=0)", wrapped.toString())
        assertFalse(bodies.isAlive(last))
        assertTrue(bodies.isAlive(wrapped))
    }

    @Test
    fun aTouchIsAnObjectTheListReusesAndItsSidesAreValues() {
        val world = PhysicsWorld()
        world.solids = TestBodies.grid().apply { for (c in 0 until columns) fill(c, 9) }
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        var touch: Touch? = null
        var side: TouchSide? = null
        repeat(120) {
            world.step(1f / 60f)
            val begun = world.events.contactsBegun
            if (begun.size > 0 && touch == null) {
                touch = begun[0]
                side = begun[0].a
                assertSame(begun[0], begun[0], "reading it twice gives the same object")
            }
        }
        val kept = checkNotNull(touch)
        assertEquals(TouchSide.of(box), side)
        assertTrue(kept.involves(TouchSide.of(box)) || kept.involves(TouchSide.SOLIDS))
        assertEquals(box, checkNotNull(side).toRigidBody(), "a side gives back the handle the game holds")

        val second = world.rigidBody(Shape.box(10f, 10f), 100f, 130f)
        var again = false
        repeat(120) {
            world.step(1f / 60f)
            if (!again && world.events.contactsBegun.size > 0) {
                again = true
                assertSame(kept, world.events.contactsBegun[0], "the list reuses the one object")
                assertTrue(kept.involves(TouchSide.of(second)), "it now holds the new contact")
                assertFalse(kept.involves(TouchSide.of(box)), "and no longer the old one")
                assertEquals(TouchSide.of(box), side, "a side saved earlier is a value and did not change")
            }
        }
        assertTrue(again, "a later step began another contact")

        world.rigidBodies.remove(box)
        val next = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        world.step(1f / 60f)
        assertTrue(world.events.contactsEnded.has(TouchSide.of(box), TouchSide.SOLIDS), "the removed box's touch ended")
        assertFalse(world.events.contactsEnded.involves(TouchSide.of(next)))
        assertNotEquals(TouchSide.of(box), TouchSide.of(next))
    }

    @Test
    fun aTouchedParticleThatWasRemovedIsNotAliveEvenOnceANewParticleTakesItsSlot() {
        val world = PhysicsWorld(PhysicsConfig(gravity = Vec2.ZERO))
        val particles = world.particles
        val p = particles.add(0f, 0f, radius = 5f, bodyCollision = BodyCollision.COLLIDE)
        val q = particles.add(3f, 0f, radius = 5f, bodyCollision = BodyCollision.COLLIDE)
        world.step(1f / 60f)
        val events = world.events
        val touched = events.touchedParticleOrNull(p) ?: events.touchedParticleOrNull(q)
        assertNotNull(touched, "the two overlapping particles touched")
        val toucher = if (touched == q) p else q
        assertEquals(touched, events.touchedParticleOrNull(toucher))

        particles.remove(touched)
        val after = events.touchedParticleOrNull(toucher)
        assertEquals(touched, after, "the handle kept is the one touched")
        assertFalse(particles.isAlive(touched))
        assertFailsWith<IllegalArgumentException> { particles.xOf(touched) }
        assertFailsWith<IllegalArgumentException> { particles.remove(touched) }

        val next = particles.add(50f, 0f)
        assertEquals(touched.index, next.index, "the new particle took the slot")
        val still = events.touchedParticleOrNull(toucher)
        assertNotEquals(next, still)
        assertFalse(particles.isAlive(checkNotNull(still)))
        assertTrue(particles.isAlive(next))
        assertNull(events.touchedParticleOrNull(next), "a new particle has touched nothing")
        assertFailsWith<IllegalArgumentException> { particles.xOf(still) }
    }

    @Test
    fun aSoftBodysEdgeAndSpokeHandlesStayDeadOnceRemovedAndNeverAliasANewLink() {
        val world = PhysicsWorld(PhysicsConfig(gravity = Vec2.ZERO))
        val cs = world.constraints
        val body = world.softBody(TestBodies.dome(), 0f, 0f)
        val edge = world.softBodies.edgeOf(body, 1)
        val spoke = world.softBodies.spokeOf(body, 1)
        assertTrue(cs.isAlive(edge))
        assertTrue(cs.isAlive(spoke))

        cs.remove(edge)
        assertFalse(cs.isAlive(world.softBodies.edgeOf(body, 1)), "a removed edge reads dead")
        val a = world.particles.add(0f, 0f)
        val b = world.particles.add(10f, 0f)
        val fresh = cs.distance(a, b)
        assertEquals(edge.index, fresh.index, "the new link took the slot")
        assertNotEquals(fresh, world.softBodies.edgeOf(body, 1))
        assertFalse(cs.isAlive(world.softBodies.edgeOf(body, 1)))
        assertTrue(cs.isAlive(fresh))
        assertEquals(spoke, world.softBodies.spokeOf(body, 1), "an untouched spoke is the link made")
        assertTrue(cs.isAlive(world.softBodies.spokeOf(body, 1)))
    }

    @Test
    fun aDeadSlotIsNotAliveEvenWithItsCurrentGenerationInTheHandle() {
        val world = PhysicsWorld()
        val bodies = world.rigidBodies
        val body = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        bodies.remove(body)
        val rebuilt = RigidBody(bodies.generations.bits(body.index))
        assertFalse(bodies.isAlive(rebuilt))
        assertFailsWith<IllegalArgumentException> { bodies.remove(rebuilt) }
        assertFailsWith<IllegalArgumentException> { bodies.xOf(rebuilt) }

        val particles = world.particles
        val p = particles.add(0f, 0f)
        particles.remove(p)
        val rebuiltParticle = Particle(particles.generations.bits(p.index))
        assertFalse(particles.isAlive(rebuiltParticle))
        assertFailsWith<IllegalArgumentException> { particles.remove(rebuiltParticle) }

        val cs = world.constraints
        val link = cs.distance(particles.add(0f, 0f), particles.add(5f, 0f))
        cs.remove(link)
        val rebuiltLink = cs.linkHandle(link.index)
        assertFalse(cs.isAlive(rebuiltLink))
        assertFailsWith<IllegalArgumentException> { cs.remove(rebuiltLink) }
    }
}
