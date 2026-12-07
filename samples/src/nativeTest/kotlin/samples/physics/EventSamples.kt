package samples.physics

import klyph.physics.BodyKind
import klyph.physics.JointEnd
import klyph.physics.PhysicsWorld
import klyph.physics.Shape
import klyph.physics.SolidGrid
import klyph.physics.SolidTags
import klyph.physics.TouchSide
import klyph.physics.otherThan
import klyph.physics.rigidBody
import samples.Sample
import samples.assertPrints
import kotlin.time.Duration.Companion.seconds

class EventSamples {
    @Sample
    fun contactsBegun() {
        val world = PhysicsWorld()
        val ground = world.rigidBody(Shape.box(200f, 10f), x = 0f, y = 30f, kind = BodyKind.STATIC)
        val ball = world.rigidBody(Shape.circle(5f), x = 0f, y = 0f)
        var landed = false
        repeat(60) {
            world.step(1.seconds / 60)
            if (world.events.contactsBegun.has(TouchSide.of(ball), TouchSide.of(ground))) landed = true
        }
        assertPrints(landed, "true")
    }

    @Sample
    fun otherThan() {
        val world = PhysicsWorld()
        val ground = world.rigidBody(Shape.box(200f, 10f), x = 0f, y = 30f, kind = BodyKind.STATIC)
        val ball = world.rigidBody(Shape.circle(5f), x = 0f, y = 0f)
        var hit: TouchSide? = null
        repeat(60) {
            world.step(1.seconds / 60)
            val begun = world.events.contactsBegun
            for (i in 0 until begun.size) {
                if (begun[i].involves(TouchSide.of(ball))) hit = begun[i].otherThan(TouchSide.of(ball))
            }
        }
        assertPrints(hit == TouchSide.of(ground), "true")
    }

    @Sample
    fun approachSpeed() {
        val world = PhysicsWorld()
        world.rigidBody(Shape.box(200f, 10f), x = 0f, y = 300f, kind = BodyKind.STATIC)
        val ball = world.rigidBody(Shape.circle(5f), x = 0f, y = 0f)
        var hardest = 0f
        repeat(120) {
            world.step(1.seconds / 60)
            val begun = world.events.contactsBegun
            for (i in 0 until begun.size) {
                if (begun[i].involves(TouchSide.of(ball))) hardest = maxOf(hardest, begun[i].approachSpeed)
            }
        }
        // Fallen 290 units at 1500 per second squared: close to 930 units per second.
        assertPrints(hardest > 800f, "true")
    }

    @Sample
    fun isTouching() {
        val world = PhysicsWorld()
        world.rigidBody(Shape.box(200f, 10f), x = 0f, y = 30f, kind = BodyKind.STATIC)
        val ball = world.rigidBody(Shape.circle(5f), x = 0f, y = 0f)
        world.step(1.seconds / 60)
        assertPrints(world.events.isTouching(ball), "false")
        repeat(60) { world.step(1.seconds / 60) }
        assertPrints(world.events.isTouching(ball), "true")
    }

    @Sample
    fun isOnFloor() {
        val pad = SolidTags.of(2)
        val world = PhysicsWorld()
        val grid = SolidGrid(columns = 10, rows = 10, tileSize = 16f)
        grid.fill(column = 3, row = 9, tags = pad)
        world.solids = grid
        val drop = world.particles.add(x = 56f, y = 100f)
        repeat(60) { world.step(1.seconds / 60) }
        assertPrints(world.events.isOnFloor(drop), "true")
        assertPrints(world.events.floorTagsOf(drop).intersects(pad), "true")
    }

    @Sample
    fun brokenJointAt() {
        val world = PhysicsWorld()
        val sign = world.rigidBody(Shape.box(20f, 20f), x = 0f, y = 10f, density = 10f)
        // A weak weld to the world: the sign's weight breaks it at once.
        val nail = world.joints.weld(sign, JointEnd.WORLD, x = 0f, y = 0f, breakForce = 1f)
        world.step(1.seconds / 60)
        assertPrints(world.events.brokenJointCount, "1")
        assertPrints(world.events.brokenJointAt(0) == nail, "true")
    }
}
