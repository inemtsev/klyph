package samples.physics

import klyph.collision.Collider
import klyph.collision.CollisionLayers
import klyph.collision.Shape
import klyph.entity.Transform
import klyph.physics.BodyKind
import klyph.physics.PhysicsWorld
import klyph.physics.rigidBody
import samples.Sample
import samples.assertPrints
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class ColliderBodySamples {
    @Sample
    fun rigidBody() {
        val crateLayer = CollisionLayers.of(1)
        val bulletLayer = CollisionLayers.of(2)
        // The crate is described once, as the collider that bullets are tested against.
        val collider = Collider(Shape.Box(16f, 16f), layers = crateLayer, mask = bulletLayer)
        val transform = Transform(x = 0f, y = 0f)

        val world = PhysicsWorld()
        world.rigidBody(klyph.physics.Shape.box(400f, 20f), x = 0f, y = 100f, kind = BodyKind.STATIC)
        val crate = world.rigidBody(collider, transform)

        // The body is on the collider's layers.
        assertPrints(world.rigidBodies.layersOf(crate) == collider.layers, "true")

        repeat(120) { world.step(1.seconds / 60) }

        // It fell and came to rest on the ground's top, at y = 90, with its middle 8 above that.
        assertTrue(world.rigidBodies.yOf(crate) in 80f..84f)
    }
}
