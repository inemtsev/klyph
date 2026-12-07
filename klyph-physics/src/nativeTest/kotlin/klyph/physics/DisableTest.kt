package klyph.physics

import klyph.entity.Transform
import klyph.entity.World
import klyph.math.Vec2
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Taking a rigid body out of the world and putting it back, and changing its kind, keeping its handle. */
class DisableTest {
    private val step = TestBodies.STEP

    /** A floor of tiles along the grid's bottom row, its top at y = 144. */
    private fun floor() = PhysicsWorld().apply {
        solids = TestBodies.grid().apply { for (c in 0 until columns) fill(c, 9) }
    }

    /** No gravity and no damping: a body keeps the velocity it is given. */
    private fun space() = PhysicsWorld(PhysicsConfig(gravity = Vec2.ZERO, damping = 0f))

    private fun touches(touches: Touches, body: RigidBody): Boolean {
        val side = TouchSide.of(body)
        for (i in 0 until touches.size) if (touches[i].a == side || touches[i].b == side) return true
        return false
    }

    @Test
    fun aDisabledBodyKeepsItsHandleAndSaysSo() {
        val world = space()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 40f)
        assertTrue(bodies.isEnabled(box))
        bodies.disable(box)
        bodies.disable(box)
        assertFalse(bodies.isEnabled(box))
        assertTrue(bodies.isAlive(box))
        assertEquals(40f, bodies.xOf(box))
        var seen = 0
        bodies.forEach { seen++ }
        assertEquals(1, seen, "forEach still lists it")
        bodies.enable(box)
        bodies.enable(box)
        assertTrue(bodies.isEnabled(box))
    }

    @Test
    fun aDisabledBodyAboveAFloorStaysPutAndTouchesNothing() {
        val world = floor()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 100f)
        world.step(step)
        val y = bodies.yOf(box)
        val vy = bodies.velocityYOf(box)
        bodies.disable(box)
        repeat(60) {
            world.step(step)
            assertFalse(world.events.isTouching(box))
            assertFalse(touches(world.events.contactsBegun, box))
        }
        assertEquals(y, bodies.yOf(box), "it did not fall")
        assertEquals(vy, bodies.velocityYOf(box), "it kept its velocity")
    }

    @Test
    fun theTouchesOfABodyEndInTheStepAfterItIsDisabled() {
        val world = floor()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        repeat(60) { world.step(step) }
        assertTrue(world.events.isTouching(box))
        bodies.disable(box)
        world.step(step)
        assertTrue(touches(world.events.contactsEnded, box), "its touch with the floor ended")
        assertFalse(world.events.isTouching(box))
    }

    @Test
    fun aBodyDisabledAsleepEndsItsTouchesToo() {
        val world = floor()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        repeat(300) { world.step(step) }
        assertTrue(bodies.isAsleep(box))
        bodies.disable(box)
        assertFalse(bodies.isAsleep(box))
        world.step(step)
        assertTrue(touches(world.events.contactsEnded, box))
        assertFalse(world.events.isTouching(box))
    }

    @Test
    fun aDisabledBodyUnderAFallingBoxLetsItPass() {
        val world = floor()
        val bodies = world.rigidBodies
        val shelf = world.rigidBody(Shape.box(60f, 10f), 40f, 90f, kind = BodyKind.STATIC)
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 60f)
        bodies.disable(shelf)
        repeat(120) {
            world.step(step)
            assertFalse(touches(world.events.contactsBegun, shelf))
        }
        assertTrue(bodies.yOf(box) > 130f, "it fell past the shelf to the floor")
        assertEquals(90f, bodies.yOf(shelf))
    }

    @Test
    fun whatSleptOnABodyFallsWhenItIsDisabled() {
        val world = PhysicsWorld()
        val bodies = world.rigidBodies
        val shelf = world.rigidBody(Shape.box(60f, 10f), 40f, 90f, kind = BodyKind.STATIC)
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 80f)
        repeat(300) { world.step(step) }
        assertTrue(bodies.isAsleep(box))
        bodies.disable(shelf)
        assertFalse(bodies.isAsleep(box))
        repeat(30) { world.step(step) }
        assertTrue(bodies.yOf(box) > 100f, "it fell")
    }

    @Test
    fun aBodyEnabledAgainCarriesOnFromWhereItWas() {
        val world = space()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        bodies.setVelocity(box, 60f, 0f)
        repeat(30) { world.step(step) }
        val x = bodies.xOf(box)
        bodies.disable(box)
        repeat(30) { world.step(step) }
        assertEquals(x, bodies.xOf(box))
        bodies.enable(box)
        repeat(30) { world.step(step) }
        assertEquals(x + 30f, bodies.xOf(box), 0.01f, "half a second more at 60 a second")
        assertEquals(60f, bodies.velocityXOf(box), 1e-3f)
    }

    @Test
    fun aDisabledBodyFallsOnWhenEnabled() {
        val world = PhysicsWorld(PhysicsConfig(damping = 0f))
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        repeat(10) { world.step(step) }
        val vy = bodies.velocityYOf(box)
        bodies.disable(box)
        repeat(10) { world.step(step) }
        bodies.enable(box)
        world.step(step)
        assertTrue(bodies.velocityYOf(box) > vy, "it falls faster from the speed it had")
    }

    @Test
    fun aDisabledBodysJointHoldsNothingAndHoldsAgainWhenEnabled() {
        val world = PhysicsWorld()
        val bodies = world.rigidBodies
        val beam = world.rigidBody(Shape.box(40f, 10f), 320f, 100f, kind = BodyKind.STATIC)
        val bob = world.rigidBody(Shape.box(10f, 10f), 320f, 140f)
        val hinge = world.joints.hinge(beam, bob, 320f, 100f)
        repeat(30) { world.step(step) }
        assertEquals(40f, distance(bodies, bob, 320f, 100f), 0.5f, "hanging from the hinge")
        bodies.disable(beam)
        repeat(10) { world.step(step) }
        assertTrue(distance(bodies, bob, 320f, 100f) > 50f, "it fell away")
        assertTrue(world.joints.isAlive(hinge), "the joint is skipped, not broken")
        assertEquals(0f, world.joints.forceOf(hinge))
        bodies.enable(beam)
        repeat(60) { world.step(step) }
        assertEquals(40f, distance(bodies, bob, 320f, 100f), 0.5f, "hanging from the hinge again")
    }

    private fun distance(bodies: RigidBodies, body: RigidBody, x: Float, y: Float): Float {
        val dx = bodies.xOf(body) - x
        val dy = bodies.yOf(body) - y
        return sqrt(dx * dx + dy * dy)
    }

    @Test
    fun queriesMissADisabledBody() {
        val world = space()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(20f, 20f), 100f, 50f, kind = BodyKind.STATIC)
        val hit = RayHit()
        val found = Overlaps()
        bodies.disable(box)
        assertFalse(world.raycast(0f, 50f, 200f, 50f, hit))
        assertEquals(0, world.queryPoint(100f, 50f, found))
        assertEquals(0, world.queryBox(90f, 40f, 110f, 60f, found))
        bodies.enable(box)
        assertTrue(world.raycast(0f, 50f, 200f, 50f, hit))
        assertEquals(1, world.queryPoint(100f, 50f, found))
        assertEquals(1, world.queryBox(90f, 40f, 110f, 60f, found))
    }

    @Test
    fun aDisabledBodyLeavesASensorAndCannotBeGrabbed() {
        val world = space()
        val bodies = world.rigidBodies
        val zone = world.rigidBody(Shape.box(100f, 100f), 0f, 0f, kind = BodyKind.STATIC)
        bodies.setResponse(zone, ContactResponse.SENSE)
        val box = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        world.step(step)
        assertEquals(1, world.events.sensorsEntered.size)
        bodies.disable(box)
        world.step(step)
        assertEquals(1, world.events.sensorsExited.size)
        world.grab(0f, 0f)
        assertNull(world.hand.bodyOrNull)
    }

    @Test
    fun aKindChangedAndBackKeepsItsMassAndStartsAtRest() {
        for (held in listOf(BodyKind.KINEMATIC, BodyKind.STATIC)) {
            val world = PhysicsWorld()
            val bodies = world.rigidBodies
            val box = world.rigidBody(Shape.box(10f, 20f), 0f, 0f)
            val inverseMass = bodies.inverseMassOf(box)
            val inverseInertia = bodies.inverseInertiaOf(box)
            repeat(10) { world.step(step) }
            bodies.setKind(box, held)
            assertEquals(held, bodies.kindOf(box))
            assertEquals(0f, bodies.inverseMassOf(box))
            assertEquals(0f, bodies.velocityYOf(box), "held still")
            val y = bodies.yOf(box)
            repeat(10) { world.step(step) }
            assertEquals(y, bodies.yOf(box), "it no longer falls")
            bodies.setKind(box, BodyKind.DYNAMIC)
            assertEquals(inverseMass, bodies.inverseMassOf(box))
            assertEquals(inverseInertia, bodies.inverseInertiaOf(box))
            assertEquals(0f, bodies.velocityYOf(box), "let go from rest")
            world.step(step)
            assertTrue(bodies.yOf(box) > y, "it falls again")
        }
    }

    @Test
    fun aBodyAddedStaticGetsItsMassWhenMadeDynamic() {
        val world = PhysicsWorld()
        val bodies = world.rigidBodies
        val box = bodies.add(0f, 0f, mass = 4f, inertia = 8f, kind = BodyKind.STATIC)
        bodies.setKind(box, BodyKind.DYNAMIC)
        assertEquals(0.25f, bodies.inverseMassOf(box))
        assertEquals(0.125f, bodies.inverseInertiaOf(box))
    }

    @Test
    fun aKindChangeKeepsABulletABullet() {
        val world = PhysicsWorld()
        val bodies = world.rigidBodies
        val shot = world.rigidBody(Shape.circle(2f), 0f, 0f)
        bodies.setMotion(shot, Motion.BULLET)
        bodies.setKind(shot, BodyKind.KINEMATIC)
        bodies.setKind(shot, BodyKind.DYNAMIC)
        assertEquals(Motion.BULLET, bodies.motionOf(shot))
    }

    @Test
    fun whatSleptOnABodyWakesWhenItsKindChanges() {
        val world = PhysicsWorld()
        val bodies = world.rigidBodies
        val shelf = world.rigidBody(Shape.box(60f, 10f), 40f, 90f, kind = BodyKind.STATIC)
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 80f)
        repeat(300) { world.step(step) }
        assertTrue(bodies.isAsleep(box))
        bodies.setKind(shelf, BodyKind.DYNAMIC)
        assertFalse(bodies.isAsleep(box))
        repeat(30) { world.step(step) }
        assertTrue(bodies.yOf(box) > 100f, "the shelf and the box fall together")
    }

    @Test
    fun aSleepingBodyMadeKinematicWakesAndHoldsWhatIsOnIt() {
        val world = floor()
        val bodies = world.rigidBodies
        val bottom = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        val top = world.rigidBody(Shape.box(10f, 10f), 40f, 115f)
        repeat(300) { world.step(step) }
        assertTrue(bodies.isAsleep(bottom))
        bodies.setKind(bottom, BodyKind.KINEMATIC)
        assertFalse(bodies.isAsleep(top))
        bodies.setVelocity(bottom, 0f, -30f)
        repeat(30) { world.step(step) }
        assertTrue(bodies.yOf(top) < bodies.yOf(bottom) - 9f, "the lift carried it up, on top")
        assertTrue(bodies.yOf(bottom) < 125f, "the lift went up")
    }

    @Test
    fun setKindToTheKindItHasDoesNothing() {
        val world = space()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        bodies.setVelocity(box, 5f, 0f)
        bodies.setKind(box, BodyKind.DYNAMIC)
        assertEquals(5f, bodies.velocityXOf(box))
    }

    @Test
    fun removedHandlesAndOtherWorldsAreRejected() {
        val world = space()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        val other = space().rigidBody(Shape.box(10f, 10f), 0f, 0f)
        bodies.disable(box)
        bodies.remove(box)
        for (body in listOf(box, other)) {
            assertFailsWith<IllegalArgumentException> { bodies.disable(body) }
            assertFailsWith<IllegalArgumentException> { bodies.enable(body) }
            assertFailsWith<IllegalArgumentException> { bodies.isEnabled(body) }
            assertFailsWith<IllegalArgumentException> { bodies.setKind(body, BodyKind.STATIC) }
        }
    }

    @Test
    fun aBodyInADisabledBodysSlotStartsEnabled() {
        val world = space()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        bodies.disable(box)
        bodies.remove(box)
        val next = world.rigidBody(Shape.box(10f, 10f), 0f, 0f)
        assertTrue(bodies.isEnabled(next))
    }

    @Test
    fun aBodyMadeStaticWhileMovingHasNoPreviousPoseToDragThingsBy() {
        val world = space()
        val bodies = world.rigidBodies
        val plate = world.rigidBody(Shape.box(60f, 10f), 100f, 100f)
        bodies.setVelocity(plate, 200f, 30f)
        repeat(10) { world.step(step) }
        bodies.setKind(plate, BodyKind.STATIC)
        val slot = world.rigidBodies.slotOf(plate)
        assertEquals(bodies.x[slot], bodies.prevX[slot], "a still body was not moved by the last substep")
        assertEquals(bodies.y[slot], bodies.prevY[slot])
        repeat(10) { world.step(step) }
        assertEquals(bodies.x[slot], bodies.prevX[slot])
    }

    @Test
    fun enablingABodyWakesTheSleepingBodyJoinedToIt() {
        val world = floor()
        val bodies = world.rigidBodies
        val a = world.rigidBody(Shape.box(10f, 10f), 40f, 60f)
        val b = world.rigidBody(Shape.box(10f, 10f), 70f, 130f)
        world.joints.distance(a, b, 40f, 60f, 70f, 130f)
        bodies.disable(a)
        repeat(300) { world.step(step) }
        assertTrue(bodies.isAsleep(b), "it fell asleep alone")
        bodies.enable(a)
        assertFalse(bodies.isAsleep(b), "the joint holds it to a body that moves again")
    }

    @Test
    fun disablingAGrabbedBodyLetsGoAtOnce() {
        val world = space()
        val bodies = world.rigidBodies
        val box = world.rigidBody(Shape.box(20f, 20f), 100f, 100f)
        world.grab(100f, 100f)
        assertEquals(box, world.hand.bodyOrNull)
        bodies.disable(box)
        assertNull(world.hand.bodyOrNull)
        assertFalse(world.hand.isHolding)
        bodies.enable(box)
        world.hand.moveTo(300f, 100f)
        repeat(30) { world.step(step) }
        assertEquals(100f, bodies.xOf(box), 0.01f, "the hand did not keep it")
    }

    @Test
    fun aParticleFallsThroughADisabledBody() {
        val world = floor()
        val bodies = world.rigidBodies
        val shelf = world.rigidBody(Shape.box(60f, 10f), 40f, 90f, kind = BodyKind.STATIC)
        val grain = world.particles.add(40f, 60f, radius = 2f, bodyCollision = BodyCollision.COLLIDE)
        bodies.disable(shelf)
        repeat(120) { world.step(step) }
        assertTrue(world.particles.yOf(grain) > 130f, "it fell to the floor")
    }

    @Test
    fun aKinematicBodyToldToMoveWhileDisabledStaysPut() {
        val world = space()
        val bodies = world.rigidBodies
        val lift = world.rigidBody(Shape.box(20f, 20f), 0f, 0f, kind = BodyKind.KINEMATIC)
        bodies.disable(lift)
        bodies.moveKinematic(lift, 100f, 0f)
        repeat(5) { world.step(step) }
        bodies.enable(lift)
        repeat(5) { world.step(step) }
        assertEquals(0f, bodies.xOf(lift))
    }

    @Test
    fun movingOrChangingTheKindOfADisabledBodyWakesNothing() {
        val world = PhysicsWorld()
        val bodies = world.rigidBodies
        val shelf = world.rigidBody(Shape.box(60f, 10f), 40f, 90f, kind = BodyKind.STATIC)
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 80f)
        val other = world.rigidBody(Shape.box(10f, 10f), 400f, 80f, kind = BodyKind.STATIC)
        bodies.disable(other)
        repeat(300) { world.step(step) }
        assertTrue(bodies.isAsleep(box))
        bodies.moveTo(other, 410f, 80f)
        bodies.setKind(other, BodyKind.KINEMATIC)
        assertTrue(bodies.isAsleep(box))
        assertEquals(BodyKind.KINEMATIC, bodies.kindOf(other))
        assertEquals(90f, bodies.yOf(shelf))
    }

    @Test
    fun aDisabledBodysLinkedEntityStaysWhereItWas() {
        val physics = Physics(PhysicsWorld())
        val bodies = physics.world.rigidBodies
        val box = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f)
        val entities = World()
        val entity = entities.create()
        entities.add(entity, Transform, Transform())
        entities.add(entity, PhysicsBody, PhysicsBody.of(box))
        val dt = (1.0 / 60).seconds
        physics.step(entities, dt)
        bodies.disable(box)
        val y = entities.get(entity, Transform).y
        repeat(30) { physics.step(entities, dt) }
        assertEquals(y, entities.get(entity, Transform).y, "it did not fall")
        assertEquals(y, bodies.yOf(box))
    }
}
