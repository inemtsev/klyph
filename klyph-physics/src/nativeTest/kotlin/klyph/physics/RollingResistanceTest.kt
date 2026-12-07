package klyph.physics

import klyph.math.Vec2
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RollingResistanceTest {
    private val dt = TestBodies.DT
    private val tile = TestBodies.TILE
    private val g = TestBodies.GRAVITY
    private val radius = 8f

    /**
     * A world with a long floor along row 11, tilted [degrees] by leaning gravity that far, and no
     * damping, so nothing but the contact slows a ball.
     */
    private fun floor(degrees: Float = 0f): PhysicsWorld {
        val angle = degrees * PI.toFloat() / 180f
        val world = PhysicsWorld(PhysicsConfig(gravity = Vec2(g * sin(angle), g * cos(angle)), damping = 0f))
        world.solids = SolidGrid(200, 12, tile).apply { for (c in 0 until columns) fill(c, 11) }
        return world
    }

    /** Rolls a disc of [material] along a flat floor at 200 units per second and returns where it is after [steps] and how fast it goes. */
    private fun roll(material: Material, steps: Int): Pair<Float, Float> {
        val world = floor()
        val bodies = world.rigidBodies
        val ball = world.rigidBody(Shape.circle(radius), 100f, 11 * tile - radius, material = material)
        bodies.setVelocity(ball, 200f, 0f)
        bodies.setAngularVelocity(ball, 200f / radius)
        repeat(steps) { world.step(dt) }
        return bodies.xOf(ball) - 100f to bodies.velocityXOf(ball)
    }

    @Test
    fun aDiscRollingOnAFlatFloorStopsWithRollingResistanceAndRollsOnWithout() {
        val (freeDistance, freeSpeed) = roll(Material.DEFAULT, 180)
        assertTrue(freeSpeed > 170f, "without resistance it still rolls at $freeSpeed after 3 s")
        assertTrue(freeDistance > 540f, "without resistance it rolled $freeDistance")
        // 0.1 against a disc's rolling slows it by 2/3 · 0.1 · g, 100 units per second squared: it
        // stops after 2 s and 200 units
        val (distance, speed) = roll(Material(rollingResistance = 0.1f), 180)
        assertEquals(0f, speed, 1f, "it stopped")
        assertTrue(distance in 160f..240f, "it rolled $distance, about 200")
    }

    @Test
    fun aBallComesToRestOnASlopeGentlerThanItsRollingResistance() {
        // tan 10° is 0.18
        fun rolled(material: Material): Float {
            val world = floor(degrees = 10f)
            val ball = world.rigidBody(Shape.circle(radius), 100f, 11 * tile - radius, material = material)
            repeat(30) { world.step(dt) }
            val start = world.rigidBodies.xOf(ball)
            repeat(120) { world.step(dt) }
            return world.rigidBodies.xOf(ball) - start
        }
        val free = rolled(Material.DEFAULT)
        val resisted = rolled(Material(rollingResistance = 0.3f))
        assertTrue(free > 100f, "without resistance it rolls down: $free")
        assertTrue(abs(resisted) < 1f, "with 0.3 it stays: $resisted")
    }

    @Test
    fun aFloorsRollingResistanceSlowsABallToo() {
        val world = PhysicsWorld(PhysicsConfig(damping = 0f))
        world.solids = SolidGrid(200, 12, tile).apply {
            for (c in 0 until columns) fill(c, 11, material = Material(rollingResistance = 0.1f))
        }
        val bodies = world.rigidBodies
        val ball = world.rigidBody(Shape.circle(radius), 100f, 11 * tile - radius)
        bodies.setVelocity(ball, 200f, 0f)
        bodies.setAngularVelocity(ball, 200f / radius)
        repeat(180) { world.step(dt) }
        assertEquals(0f, bodies.velocityXOf(ball), 1f)
    }

    /**
     * Rolls a disc of [material] at 200 units per second along the top of a floor made by [build] on a world with
     * the solids' floor in row 11, for [steps], and returns how far it went and its speed then.
     */
    private fun rollOn(material: Material, steps: Int, build: PhysicsWorld.() -> Unit): Pair<Float, Float> {
        val world = floor()
        world.build()
        val bodies = world.rigidBodies
        val ball = world.rigidBody(Shape.circle(radius), 100f, 11 * tile - 40f - radius, material = material)
        bodies.setVelocity(ball, 200f, 0f)
        bodies.setAngularVelocity(ball, 200f / radius)
        repeat(steps) { world.step(dt) }
        return bodies.xOf(ball) - 100f to bodies.velocityXOf(ball)
    }

    @Test
    fun aStaticBodyHasNoRollingRadiusSoABallStopsAsOnTheSolids() {
        val material = Material(rollingResistance = 0.1f)
        val (onSolids, _) = roll(material, 180)
        // a box 400 units thick has a rolling radius of 50, which would be a lever six times the ball's
        val (onBody, speed) = rollOn(material, 180) {
            rigidBody(Shape.box(2000f, 400f), 1000f, 11 * tile - 40f + 200f, kind = BodyKind.STATIC)
        }
        assertEquals(0f, speed, 1f, "it stopped")
        assertEquals(onSolids, onBody, 25f, "it rolled $onBody on the body and $onSolids on the solids")
    }

    @Test
    fun aBallRollingOnAHeavyDynamicBodyStopsWithResistanceAndRollsOnWithout() {
        fun plank(world: PhysicsWorld) {
            // a plank resting on the solids, 1000 times as dense as the ball is
            world.rigidBody(Shape.box(2000f, 40f), 1000f, 11 * tile - 20f, density = 1000f)
        }
        val (freeDistance, freeSpeed) = rollOn(Material.DEFAULT, 180) { plank(this) }
        assertTrue(freeSpeed > 170f, "without resistance it still rolls at $freeSpeed")
        assertTrue(freeDistance > 540f, "without resistance it rolled $freeDistance")
        val (distance, speed) = rollOn(Material(rollingResistance = 0.1f), 180) { plank(this) }
        assertEquals(0f, speed, 1f, "it stopped")
        assertTrue(distance in 160f..240f, "it rolled $distance, about 200")
    }

    @Test
    fun aDampedBodyInFreeFallIsUnaffectedByRollingResistance() {
        // the same throw in two worlds, so that only the material differs, to the last digit
        fun thrown(material: Material): RigidBodies {
            val world = PhysicsWorld()
            val bodies = world.rigidBodies
            val body = world.rigidBody(Shape.circle(radius), 100f, 100f, material = material)
            bodies.setLinearDamping(body, 1f)
            bodies.setAngularDamping(body, 1f)
            bodies.setVelocity(body, 50f, 0f)
            bodies.setAngularVelocity(body, 3f)
            repeat(30) { world.step(dt) }
            return bodies
        }
        val smooth = thrown(Material.DEFAULT)
        val rough = thrown(Material(rollingResistance = 1f))
        assertEquals(smooth.x[0], rough.x[0])
        assertEquals(smooth.y[0], rough.y[0])
        assertEquals(smooth.vx[0], rough.vx[0])
        assertEquals(smooth.vy[0], rough.vy[0])
        assertEquals(smooth.omega[0], rough.omega[0])
        assertTrue(smooth.vx[0] < 50f * 0.7f, "the damping slowed it: ${smooth.vx[0]}")
    }

    @Test
    fun aBoxHasARollingRadiusOfAQuarterOfItsInnerRadius() {
        assertEquals(radius, Shape.circle(radius).rollingRadius)
        assertEquals(5f, Shape.capsule(20f, 5f).rollingRadius)
        assertEquals(2.5f, Shape.box(20f, 40f).rollingRadius, 1e-5f)
    }

    @Test
    fun invalidRollingResistanceThrows() {
        for (bad in listOf(-0.1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { Material(rollingResistance = bad) }
        }
    }

    @Test
    fun rollingResistanceTakesPartInEqualityAndToString() {
        val rough = Material(rollingResistance = 0.2f)
        assertTrue(rough != Material.DEFAULT)
        assertEquals(Material(rollingResistance = 0.2f), rough)
        assertEquals(Material(rollingResistance = 0.2f).hashCode(), rough.hashCode())
        assertEquals("Material(friction=0.4, staticFriction=0.6, restitution=0.0, rollingResistance=0.2)", rough.toString())
    }
}
