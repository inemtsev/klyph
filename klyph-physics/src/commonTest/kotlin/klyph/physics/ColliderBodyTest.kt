package klyph.physics

import klyph.collision.CollisionLayers
import klyph.collision.Collider
import klyph.collision.Collisions
import klyph.entity.Entity
import klyph.entity.Transform
import klyph.entity.World
import klyph.event.Events
import klyph.math.Vec2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import klyph.collision.Shape as ColliderShape

/** [PhysicsWorld.rigidBody] from a [Collider] and a [Transform]: the body is the box or circle `app.collisions` tests. */
class ColliderBodyTest {
    private fun space() = PhysicsWorld(PhysicsConfig(gravity = Vec2.ZERO, damping = 0f))

    private fun box(width: Float, height: Float, offsetX: Float = 0f, offsetY: Float = 0f) =
        Collider(ColliderShape.Box(width, height), offsetX = offsetX, offsetY = offsetY)

    private fun circle(radius: Float, offsetX: Float = 0f, offsetY: Float = 0f) =
        Collider(ColliderShape.Circle(radius), offsetX = offsetX, offsetY = offsetY)

    private fun hit(world: PhysicsWorld, body: RigidBody, x: Float, y: Float): Boolean {
        val found = Overlaps()
        world.queryBox(x - PROBE / 2, y - PROBE / 2, x + PROBE / 2, y + PROBE / 2, found, QueryTargets.RIGID_BODIES)
        return found.contains(body)
    }

    /** Checks that probes 0.01 inside each edge of the box hit [body] and probes 0.02 outside do not. */
    private fun assertBounds(world: PhysicsWorld, body: RigidBody, minX: Float, minY: Float, maxX: Float, maxY: Float) {
        val midX = (minX + maxX) / 2
        val midY = (minY + maxY) / 2
        assertTrue(hit(world, body, minX + IN, midY), "just inside the left edge $minX")
        assertFalse(hit(world, body, minX - OUT, midY), "just outside the left edge $minX")
        assertTrue(hit(world, body, maxX - IN, midY), "just inside the right edge $maxX")
        assertFalse(hit(world, body, maxX + OUT, midY), "just outside the right edge $maxX")
        assertTrue(hit(world, body, midX, minY + IN), "just inside the top edge $minY")
        assertFalse(hit(world, body, midX, minY - OUT), "just outside the top edge $minY")
        assertTrue(hit(world, body, midX, maxY - IN), "just inside the bottom edge $maxY")
        assertFalse(hit(world, body, midX, maxY + OUT), "just outside the bottom edge $maxY")
    }

    private fun World.spawn(collider: Collider, transform: Transform): Entity {
        val entity = create()
        add(entity, Transform, transform)
        add(entity, Collider, collider)
        return entity
    }

    private fun Collisions.isAt(entity: Entity, x: Float, y: Float): Boolean =
        firstOverlappingOrNull(ColliderShape.Box(PROBE, PROBE), x, y) == entity

    /** The same probes as [assertBounds], through the real [Collisions]. */
    private fun Collisions.assertBounds(entity: Entity, minX: Float, minY: Float, maxX: Float, maxY: Float) {
        val midX = (minX + maxX) / 2
        val midY = (minY + maxY) / 2
        assertTrue(isAt(entity, minX + IN, midY), "collisions: just inside the left edge $minX")
        assertFalse(isAt(entity, minX - OUT, midY), "collisions: just outside the left edge $minX")
        assertTrue(isAt(entity, maxX - IN, midY), "collisions: just inside the right edge $maxX")
        assertFalse(isAt(entity, maxX + OUT, midY), "collisions: just outside the right edge $maxX")
        assertTrue(isAt(entity, midX, minY + IN), "collisions: just inside the top edge $minY")
        assertFalse(isAt(entity, midX, minY - OUT), "collisions: just outside the top edge $minY")
        assertTrue(isAt(entity, midX, maxY - IN), "collisions: just inside the bottom edge $maxY")
        assertFalse(isAt(entity, midX, maxY + OUT), "collisions: just outside the bottom edge $maxY")
    }

    @Test
    fun aBoxColliderAtScaleOneGivesABodyOfThatSize() {
        val world = space()
        val body = world.rigidBody(box(20f, 10f), Transform(x = 100f, y = 50f))
        assertBounds(world, body, 90f, 45f, 110f, 55f)
        assertEquals(100f, world.rigidBodies.xOf(body), 1e-4f)
        assertEquals(50f, world.rigidBodies.yOf(body), 1e-4f)
    }

    @Test
    fun aCircleColliderGivesACircleOfThatRadius() {
        val world = space()
        val body = world.rigidBody(circle(8f), Transform(x = 100f, y = 50f))
        assertBounds(world, body, 92f, 42f, 108f, 58f)
        // the corner of the bounding box is outside a circle
        assertFalse(hit(world, body, 107.5f, 57.5f), "corner of the bounding box")
    }

    @Test
    fun anOffsetColliderPutsTheCentreOfMassAtTheTransformPlusTheOffset() {
        val world = space()
        val body = world.rigidBody(box(20f, 10f, offsetX = 6f, offsetY = -4f), Transform(x = 100f, y = 50f))
        val bodies = world.rigidBodies
        assertEquals(106f, bodies.xOf(body), 1e-4f)
        assertEquals(46f, bodies.yOf(body), 1e-4f)
        assertEquals(100f, bodies.originX(body.index), 1e-4f)
        assertEquals(50f, bodies.originY(body.index), 1e-4f)
        assertBounds(world, body, 96f, 41f, 116f, 51f)
    }

    @Test
    fun aBoxScalesByBothAxesOfTheTransform() {
        val world = space()
        val body = world.rigidBody(box(10f, 4f), Transform(x = 100f, y = 50f, scaleX = 2f, scaleY = 3f))
        assertBounds(world, body, 90f, 44f, 110f, 56f)
    }

    @Test
    fun aCircleScalesByTheXScaleOnly() {
        val world = space()
        val body = world.rigidBody(circle(5f), Transform(x = 100f, y = 50f, scaleX = 2f, scaleY = 0.5f))
        assertBounds(world, body, 90f, 40f, 110f, 60f)
    }

    @Test
    fun aNegativeXScaleMirrorsTheOffsetAndKeepsTheSize() {
        val world = space()
        val body = world.rigidBody(box(8f, 6f, offsetX = 10f, offsetY = 4f), Transform(x = 100f, y = 50f, scaleX = -1f))
        assertEquals(90f, world.rigidBodies.xOf(body), 1e-4f)
        assertEquals(54f, world.rigidBodies.yOf(body), 1e-4f)
        assertBounds(world, body, 86f, 51f, 94f, 57f)
    }

    @Test
    fun aColliderThatDoesNotScaleWithTheTransformIgnoresItsScale() {
        val world = space()
        val collider = box(20f, 10f, offsetX = 6f, offsetY = -4f).apply { scalesWithTransform = false }
        val body = world.rigidBody(collider, Transform(x = 100f, y = 50f, scaleX = -2f, scaleY = 3f))
        assertEquals(106f, world.rigidBodies.xOf(body), 1e-4f)
        assertEquals(46f, world.rigidBodies.yOf(body), 1e-4f)
        assertBounds(world, body, 96f, 41f, 116f, 51f)
    }

    @Test
    fun aZeroScaleThrows() {
        val world = space()
        assertFailsWith<IllegalArgumentException> { world.rigidBody(box(10f, 10f), Transform(scaleX = 0f)) }
        assertFailsWith<IllegalArgumentException> { world.rigidBody(box(10f, 10f), Transform(scaleY = 0f)) }
        assertFailsWith<IllegalArgumentException> { world.rigidBody(circle(5f), Transform(scaleX = 0f)) }
    }

    @Test
    fun aRotatedTransformTurnsTheBodyAndTheOffsetAboutTheOrigin() {
        val world = space()
        val bodies = world.rigidBodies
        val plain = world.rigidBody(box(10f, 10f), Transform(x = 100f, y = 50f, rotation = 0.5f))
        assertEquals(0.5f, bodies.angleOf(plain), 1e-6f)
        assertEquals(100f, bodies.xOf(plain), 1e-4f)

        val angle = 0.5f
        val body = world.rigidBody(box(10f, 10f, offsetX = 8f, offsetY = 3f), Transform(x = 100f, y = 50f, rotation = angle))
        assertEquals(angle, bodies.angleOf(body), 1e-6f)
        assertEquals(100f + cos(angle) * 8f - sin(angle) * 3f, bodies.xOf(body), 1e-3f)
        assertEquals(50f + sin(angle) * 8f + cos(angle) * 3f, bodies.yOf(body), 1e-3f)
        assertEquals(100f, bodies.originX(body.index), 1e-3f)
        assertEquals(50f, bodies.originY(body.index), 1e-3f)
    }

    @Test
    fun theBodyIsOnTheColliderLayersAndCollidesWithAllByDefault() {
        val world = space()
        val collider = Collider(ColliderShape.Box(10f, 10f), layers = CollisionLayers.of(3), mask = CollisionLayers.of(5))
        val body = world.rigidBody(collider, Transform())
        assertEquals(collider.layers, world.rigidBodies.layersOf(body))
        assertEquals(CollisionLayers.ALL, world.rigidBodies.maskOf(body))
    }

    @Test
    fun aGivenMaskIsTheBodysMaskNotTheCollidersOwn() {
        val world = space()
        val collider = Collider(ColliderShape.Box(10f, 10f), layers = CollisionLayers.of(3), mask = CollisionLayers.of(5))
        val body = world.rigidBody(collider, Transform(), mask = CollisionLayers.of(2))
        assertEquals(CollisionLayers.of(3), world.rigidBodies.layersOf(body))
        assertEquals(CollisionLayers.of(2), world.rigidBodies.maskOf(body))
    }

    @Test
    fun aLinkedEntityStaysAtTheShapesOriginNotAtTheOffsetCentre() {
        val physics = Physics(space())
        val entities = World()
        val transform = Transform(x = 100f, y = 50f)
        val collider = box(20f, 10f, offsetX = 6f, offsetY = -4f)
        val body = physics.world.rigidBody(collider, transform)
        val entity = entities.spawn(collider, transform)
        entities.add(entity, PhysicsBody, PhysicsBody.of(body))
        physics.step(entities, TestBodies.STEP)
        val t = entities.get(entity, Transform)
        assertEquals(100f, t.x, 1e-3f)
        assertEquals(50f, t.y, 1e-3f)
        assertEquals(106f, physics.world.rigidBodies.xOf(body), 1e-3f)
    }

    @Test
    fun aLinkedEntityOfAnOffsetBodyKeepsItsOriginWhileItTurns() {
        val physics = Physics(space())
        val entities = World()
        val transform = Transform(x = 100f, y = 50f)
        val collider = box(20f, 10f, offsetX = 6f, offsetY = -4f)
        val body = physics.world.rigidBody(collider, transform)
        physics.world.rigidBodies.setAngularVelocity(body, 2f)
        val entity = entities.spawn(collider, transform)
        entities.add(entity, PhysicsBody, PhysicsBody.of(body))
        repeat(30) { physics.step(entities, TestBodies.STEP) }
        val bodies = physics.world.rigidBodies
        val angle = bodies.angleOf(body)
        assertTrue(angle > 0.5f, "it turned: $angle")
        val t = entities.get(entity, Transform)
        assertEquals(bodies.xOf(body) - (cos(angle) * 6f - sin(angle) * -4f), t.x, 1e-3f)
        assertEquals(bodies.yOf(body) - (sin(angle) * 6f + cos(angle) * -4f), t.y, 1e-3f)
        assertEquals(angle, t.rotation)
    }

    private fun hammer(world: PhysicsWorld) =
        world.rigidBody(listOf(Shape.box(4f, 40f, y = 10f), Shape.box(20f, 8f, y = -14f)), 100f, 100f)

    @Test
    fun aMultiShapeBodyLinkedByPhysicsBodyStaysAtItsOriginNotItsCentreOfMass() {
        val physics = Physics(space())
        val entities = World()
        val body = hammer(physics.world)
        val entity = entities.create()
        entities.add(entity, Transform, Transform())
        entities.add(entity, PhysicsBody, PhysicsBody.of(body))
        physics.follow(entities)
        val t = entities.get(entity, Transform)
        assertEquals(100f, t.x, 1e-3f)
        assertEquals(100f, t.y, 1e-3f)
        // the head is as heavy as the handle, so the centre of mass lies 2 units above the origin
        assertEquals(98f, physics.world.rigidBodies.yOf(body), 1e-3f)
    }

    @Test
    fun aTurningMultiShapeBodyKeepsItsEntityWhereTheOriginTurnsAboutTheCentreOfMass() {
        val physics = Physics(space())
        val entities = World()
        val body = hammer(physics.world)
        val bodies = physics.world.rigidBodies
        bodies.setAngularVelocity(body, 2f)
        val entity = entities.create()
        entities.add(entity, Transform, Transform())
        entities.add(entity, PhysicsBody, PhysicsBody.of(body))
        repeat(30) { physics.step(entities, TestBodies.STEP) }
        val angle = bodies.angleOf(body)
        assertTrue(angle > 0.5f, "it turned: $angle")
        val t = entities.get(entity, Transform)
        // the centre of mass stays at (100, 98); the origin is 2 units below it, turned
        assertEquals(98f, bodies.yOf(body), 1e-2f)
        assertEquals(bodies.xOf(body) - 2f * sin(angle), t.x, 1e-2f)
        assertEquals(bodies.yOf(body) + 2f * cos(angle), t.y, 1e-2f)
        assertEquals(angle, t.rotation)
    }

    @Test
    fun aSingleCentredBoxStillHasItsEntityAtTheCentreOfMass() {
        val physics = Physics(PhysicsWorld())
        val entities = World()
        val body = physics.world.rigidBody(Shape.box(10f, 10f), 100f, 50f, angle = 0.3f)
        val entity = entities.create()
        entities.add(entity, Transform, Transform())
        entities.add(entity, PhysicsBody, PhysicsBody.of(body))
        repeat(20) { physics.step(entities, TestBodies.STEP) }
        val t = entities.get(entity, Transform)
        assertEquals(physics.world.rigidBodies.xOf(body), t.x, 1e-4f)
        assertEquals(physics.world.rigidBodies.yOf(body), t.y, 1e-4f)
    }

    @Test
    fun theBodyIsTheBoxAppCollisionsTests() {
        val physics = space()
        val cases = listOf(
            Triple(box(10f, 4f), Transform(x = 100f, y = 50f, scaleX = 2f, scaleY = 3f), listOf(90f, 44f, 110f, 56f)),
            Triple(box(8f, 6f, offsetX = 10f, offsetY = 4f), Transform(x = 100f, y = 50f, scaleX = -1f), listOf(86f, 51f, 94f, 57f)),
            Triple(circle(5f), Transform(x = 100f, y = 50f, scaleX = 2f, scaleY = 0.5f), listOf(90f, 40f, 110f, 60f)),
            Triple(
                circle(5f, offsetX = 3f, offsetY = 2f),
                Transform(x = 100f, y = 50f, scaleX = -2f, scaleY = 3f),
                listOf(84f, 46f, 104f, 66f),
            ),
        )
        for ((collider, transform, bounds) in cases) {
            val entities = World()
            val collisions = Collisions()
            val entity = entities.spawn(collider, transform)
            collisions.detect(entities, Events())
            val middleX = (bounds[0] + bounds[2]) / 2
            val middleY = (bounds[1] + bounds[3]) / 2
            assertNotNull(collisions.firstOverlappingOrNull(ColliderShape.Box(PROBE, PROBE), middleX, middleY))
            collisions.assertBounds(entity, bounds[0], bounds[1], bounds[2], bounds[3])
            val body = physics.rigidBody(collider, transform)
            assertBounds(physics, body, bounds[0], bounds[1], bounds[2], bounds[3])
            physics.rigidBodies.remove(body)
        }
    }

    @Test
    fun densityMaterialAndKindReachTheBody() {
        val world = space()
        val bodies = world.rigidBodies
        // a 10 by 10 box at density 0.1 weighs 10
        val crate = world.rigidBody(box(10f, 10f), Transform(), density = 0.1f, material = Material.RUBBER)
        assertEquals(0.1f, bodies.inverseMassOf(crate), 1e-5f)
        assertEquals(Material.RUBBER.friction, bodies.friction[crate.index])
        assertEquals(Material.RUBBER.staticFriction, bodies.staticFriction[crate.index])
        assertEquals(Material.RUBBER.restitution, bodies.restitution[crate.index])
        val wall = world.rigidBody(box(10f, 10f), Transform(), kind = BodyKind.STATIC)
        assertEquals(BodyKind.STATIC, bodies.kindOf(wall))
        assertEquals(0f, bodies.inverseMassOf(wall))
    }

    @Test
    fun aLaterScaleChangeLeavesTheBodyAsItWas() {
        val world = space()
        val transform = Transform(x = 100f, y = 50f, scaleX = 2f, scaleY = 3f)
        val body = world.rigidBody(box(10f, 4f), transform)
        transform.scaleX = 4f
        transform.scaleY = 0.5f
        assertBounds(world, body, 90f, 44f, 110f, 56f)
    }

    @Test
    fun aNegativeYScaleMirrorsTheOffsetAndKeepsTheSize() {
        val world = space()
        val body = world.rigidBody(box(8f, 6f, offsetX = 10f, offsetY = 4f), Transform(x = 100f, y = 50f, scaleY = -1f))
        assertBounds(world, body, 106f, 43f, 114f, 49f)
        assertEquals(46f, world.rigidBodies.yOf(body), 1e-4f)
    }

    @Test
    fun aNonFiniteScaledOffsetThrows() {
        val world = space()
        assertFailsWith<IllegalArgumentException> { world.rigidBody(box(8f, 6f, offsetX = Float.NaN), Transform()) }
        // 0 times an infinite scale is NaN, so a circle with no offset still fails on scaleY
        assertFailsWith<IllegalArgumentException> { world.rigidBody(circle(5f), Transform(scaleY = Float.POSITIVE_INFINITY)) }
    }

    @Test
    fun aReusedSlotForgetsTheOffsetOfTheBodyBefore() {
        val world = space()
        val bodies = world.rigidBodies
        val first = world.rigidBody(box(8f, 6f, offsetX = 10f, offsetY = 4f), Transform(x = 100f, y = 50f))
        bodies.remove(first)
        val plain = bodies.add(x = 30f, y = 40f)
        assertEquals(first.index, plain.index)
        assertEquals(30f, bodies.originX(plain.index), 1e-4f)
        assertEquals(40f, bodies.originY(plain.index), 1e-4f)
        bodies.remove(plain)
        val centred = world.rigidBody(box(8f, 6f), Transform(x = 70f, y = 80f))
        assertEquals(first.index, centred.index)
        assertEquals(70f, bodies.originX(centred.index), 1e-4f)
        assertEquals(80f, bodies.originY(centred.index), 1e-4f)
        assertEquals(70f, bodies.xOf(centred), 1e-4f)
    }

    @Test
    fun originsSurviveTheStoreGrowing() {
        val world = space()
        val bodies = world.rigidBodies
        // more bodies than the store starts with, so its arrays grow while these are alive
        val made = List(40) { i -> world.rigidBody(box(8f, 6f, offsetX = 5f, offsetY = 3f), Transform(x = i * 20f, y = 10f)) }
        made.forEachIndexed { i, body ->
            assertEquals(i * 20f, bodies.originX(body.index), 1e-3f)
            assertEquals(10f, bodies.originY(body.index), 1e-3f)
            assertEquals(i * 20f + 5f, bodies.xOf(body), 1e-3f)
        }
    }

    private companion object {
        const val PROBE = 0.01f
        const val IN = 0.01f
        const val OUT = 0.02f
    }
}
