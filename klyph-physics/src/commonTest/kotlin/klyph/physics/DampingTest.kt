package klyph.physics

import klyph.math.Vec2
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration

class DampingTest {
    private val dt = TestBodies.DT

    /** A world with no gravity, no damping of its own unless given, and no sleep, so only the bodies' own damping slows them. */
    private fun space(damping: Float = 0f): PhysicsWorld =
        PhysicsWorld(PhysicsConfig(gravity = Vec2(0f, 0f), damping = damping, timeToSleep = Duration.INFINITE))

    @Test
    fun linearDampingSlowsOnlyItsBodyAndOnlyItsMove() {
        val world = space()
        val bodies = world.rigidBodies
        val damped = world.rigidBody(Shape.circle(8f), 100f, 100f)
        val free = world.rigidBody(Shape.circle(8f), 100f, 300f)
        for (body in listOf(damped, free)) {
            bodies.setVelocity(body, 100f, 0f)
            bodies.setAngularVelocity(body, 5f)
        }
        bodies.setLinearDamping(damped, 2f)
        repeat(60) { world.step(dt) }
        // a second at 2 per second keeps exp(-2) of the speed
        assertEquals(100f * exp(-2f), bodies.velocityXOf(damped), 0.5f)
        assertEquals(100f, bodies.velocityXOf(free), 1e-3f)
        assertEquals(5f, bodies.angularVelocityOf(damped), 1e-4f, "linear damping leaves the spin alone")
        assertEquals(2f, bodies.linearDampingOf(damped))
        assertEquals(0f, bodies.linearDampingOf(free))
    }

    @Test
    fun angularDampingSlowsOnlyItsBodyAndOnlyItsSpin() {
        val world = space()
        val bodies = world.rigidBodies
        val damped = world.rigidBody(Shape.circle(8f), 100f, 100f)
        val free = world.rigidBody(Shape.circle(8f), 100f, 300f)
        for (body in listOf(damped, free)) {
            bodies.setVelocity(body, 100f, 0f)
            bodies.setAngularVelocity(body, 5f)
        }
        bodies.setAngularDamping(damped, 2f)
        repeat(60) { world.step(dt) }
        assertEquals(5f * exp(-2f), bodies.angularVelocityOf(damped), 0.03f)
        assertEquals(5f, bodies.angularVelocityOf(free), 1e-4f)
        assertEquals(100f, bodies.velocityXOf(damped), 1e-3f, "angular damping leaves the move alone")
        assertEquals(2f, bodies.angularDampingOf(damped))
    }

    @Test
    fun aBodysOwnDampingAddsToTheWorlds() {
        val world = space(damping = 0.5f)
        val bodies = world.rigidBodies
        val body = world.rigidBody(Shape.circle(8f), 100f, 100f)
        bodies.setVelocity(body, 100f, 0f)
        bodies.setLinearDamping(body, 1f)
        repeat(60) { world.step(dt) }
        assertEquals(100f * exp(-1.5f), bodies.velocityXOf(body), 0.5f)
    }

    @Test
    fun invalidDampingThrows() {
        val world = space()
        val bodies = world.rigidBodies
        val body = world.rigidBody(Shape.circle(8f), 100f, 100f)
        for (bad in listOf(-1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { bodies.setLinearDamping(body, bad) }
            assertFailsWith<IllegalArgumentException> { bodies.setAngularDamping(body, bad) }
        }
        assertEquals(0f, bodies.linearDampingOf(body))
        bodies.remove(body)
        assertFailsWith<IllegalArgumentException> { bodies.setLinearDamping(body, 1f) }
        assertFailsWith<IllegalArgumentException> { bodies.linearDampingOf(body) }
    }

    @Test
    fun aReusedSlotHasNoDamping() {
        val world = space()
        val bodies = world.rigidBodies
        val old = world.rigidBody(Shape.circle(8f), 100f, 100f)
        bodies.setLinearDamping(old, 3f)
        bodies.setAngularDamping(old, 4f)
        bodies.remove(old)
        val body = world.rigidBody(Shape.circle(8f), 100f, 100f)
        assertEquals(old.index, body.index, "the new body takes the old one's slot")
        assertEquals(0f, bodies.linearDampingOf(body))
        assertEquals(0f, bodies.angularDampingOf(body))
        bodies.setVelocity(body, 100f, 0f)
        repeat(60) { world.step(dt) }
        assertEquals(100f, bodies.velocityXOf(body), 1e-3f)
    }
}
