package klyph.physics

import klyph.app.Resources
import klyph.entity.Transform
import klyph.entity.World
import klyph.scene.Scene
import klyph.scene.buildScene
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * Checks that a step allocates nothing. Kotlin/Native has no allocation counter, but its garbage
 * collector reports how many objects each collection freed and how many it kept: collect, run the
 * block, collect again, and every object the block made is either freed by that second collection or
 * kept by it. A step that allocated even one object would show a few hundred of them over a few hundred
 * steps. The regular collection and the heap target are pushed out of the way while the block runs,
 * so no collection falls in the middle of it, and the test fails if one did anyway.
 */
@OptIn(NativeRuntimeApi::class, ExperimentalStdlibApi::class)
class AllocationTest {
    /**
     * Objects allocated while [block] runs, after running it twice so everything it grows has grown. Reading
     * the collector's statistics makes a few dozen objects of its own, so what an empty block counts is
     * taken off.
     */
    private fun measure(block: () -> Unit): Long {
        repeat(2) { block() }
        return count(block) - count {}
    }

    private fun count(block: () -> Unit): Long {
        val interval = GC.regularGCInterval
        val target = GC.targetHeapBytes
        val autotune = GC.autotune
        GC.autotune = false
        GC.regularGCInterval = 24.hours
        GC.targetHeapBytes = 1L shl 34
        try {
            GC.collect()
            val before = checkNotNull(GC.lastGCInfo)
            val keptBefore = before.sweepStatistics.values.sumOf { it.keptCount }
            block()
            GC.collect()
            val after = checkNotNull(GC.lastGCInfo)
            assertTrue(after.epoch == before.epoch + 1, "A collection ran while the block did, so it allocated.")
            val swept = after.sweepStatistics.values.sumOf { it.sweptCount }
            val keptAfter = after.sweepStatistics.values.sumOf { it.keptCount }
            return swept + (keptAfter - keptBefore)
        } finally {
            GC.regularGCInterval = interval
            GC.targetHeapBytes = target
            GC.autotune = autotune
        }
    }

    @Test
    fun theAppBridgeAllocatesNothing() {
        // The scene stack as SceneWorlds sees it: one scene on top, with a world.
        val level = buildScene("level") {}
        val order = object : SceneOrder {
            override val top: Scene = level
            override fun contains(scene: Scene): Boolean = scene === level
        }
        val entities = World()
        val worlds = SceneWorlds(order, entities)
        val sceneWorld = SceneWorld { PhysicsWorld() }
        worlds.enter(sceneWorld)
        val scene = checkNotNull(worlds.topOrNull())
        val app = Physics(PhysicsWorld())
        val resources = Resources()
        resources.insert(worlds)
        resources.insert(app)
        // Crates in both worlds, linked to entities the same way.
        val sceneCrates = ArrayList<RigidBody>()
        val appCrates = ArrayList<RigidBody>()
        repeat(100) {
            val x = 20f * (it % 10)
            val y = 20f * (it / 10)
            val inScene = entities.create()
            entities.add(inScene, Transform, Transform(x, y))
            val sceneCrate = scene.world.rigidBody(Shape.box(10f, 10f), x, y)
            sceneCrates += sceneCrate
            entities.add(inScene, PhysicsBody, PhysicsBody.of(sceneCrate))
            val inApp = entities.create()
            entities.add(inApp, Transform, Transform(x, y))
            val appCrate = app.world.rigidBody(Shape.box(10f, 10f), x, y)
            appCrates += appCrate
            entities.add(inApp, PhysicsBody, PhysicsBody.of(appCrate))
        }
        val dt = (1.0 / 60).seconds
        var found = 0
        var linked = 0
        val objects = measure {
            repeat(300) {
                if (physicsOf(level, resources) === scene) found++
                sceneWorld.step(entities, dt)
                app.step(entities, dt)
                for (i in 0 until sceneCrates.size) {
                    if (scene.entityOrNull(sceneCrates[i]) != null) linked++
                    if (app.entityOrNull(appCrates[i]) != null) linked++
                    if (app.entityOrNull(sceneCrates[i]) != null) linked--
                }
            }
        }
        assertTrue(found > 0)
        assertTrue(linked > 0)
        // Every crate found its entity, and none in the other world.
        assertEquals(200, sceneCrates.indices.sumOf { i ->
            listOf(scene.entityOrNull(sceneCrates[i]), app.entityOrNull(appCrates[i]), app.entityOrNull(sceneCrates[i]))
                .let { (a, b, c) -> (if (a != null) 1 else 0) + (if (b != null) 1 else 0) - (if (c != null) 1 else 0) }
        })
        assertTrue(objects < 20, "300 steps of the bridge allocated $objects objects")
    }

    @Test
    fun placingLinksAllocatesNothing() {
        val entities = World()
        val physics = Physics(PhysicsWorld())
        repeat(100) {
            val entity = entities.create()
            val crate = physics.world.rigidBody(Shape.box(10f, 10f), 20f * (it % 10), 20f * (it / 10))
            entities.add(entity, Transform, Transform())
            entities.add(entity, PhysicsBody, PhysicsBody.of(crate))
        }
        // The first pass places every link; the passes measured find them placed.
        physics.place(entities)
        val objects = measure { repeat(300) { physics.place(entities) } }
        assertTrue(objects < 20, "300 placements allocated $objects objects")
    }

    @Test
    fun aStepAllocatesNothing() {
        val world = PhysicsWorld()
        val ps = world.particles
        val cs = world.constraints
        val line = List(500) { ps.add(it.toFloat(), 0f) }
        for (p in 1 until 300) cs.distance(line[p - 1], line[p], compliance = 0.001f)
        for (p in 300 until 400) cs.rope(line[p - 1], line[p])
        for (p in 2 until 300) cs.bend(line[p - 2], line[p - 1], line[p], compliance = 0.01f)
        // a cloth whose links can tear, so the tear check runs every step
        world.cloth(600f, 0f, columns = 10, rows = 8, spacing = 6f, tearAt = 3f)
        cs.pin(line[0])
        cs.area(List(50) { ps.add(400f + 10f * kotlin.math.cos(it * 0.1257f), 10f * kotlin.math.sin(it * 0.1257f)) })
        // a floor and a moving solid under all of it, some particles round, so collisions run too
        world.solids = SolidGrid(40, 10, 16f).apply {
            for (c in 0 until columns) fill(c, 9)
            fill(5, 8, SolidShape.RISING)
            add(Solid.moving(100f, 100f, 140f, 120f))
        }
        repeat(50) { ps.add(200f + it, 50f, radius = 2f) }
        // blobs and colliding grains, so the broadphase and body collisions run too
        repeat(6) { world.softBody(SoftBodyShape.semiDisc(13f, 14, 8, 34f), 150f + it * 30f, 100f) }
        repeat(60) { ps.add(160f + it % 20 * 5f, 20f + it / 20 * 5f, radius = 2f, bodyCollision = BodyCollision.COLLIDE) }
        // and a hand dragging one of the blobs about
        world.grab(150f, 90f)
        var frame = 0
        val objects = measure {
            repeat(300) {
                frame++
                world.moveGrab(150f + (frame % 120) * 2f, 60f)
                world.step(1f / 60f)
            }
        }
        assertTrue(objects < 20, "300 steps allocated $objects objects")
    }

    @Test
    fun aStepOfRigidBodiesAmongBlobsAndGrainsAllocatesNothing() {
        val world = PhysicsWorld()
        world.solids = SolidGrid(40, 30, 16f).apply {
            for (c in 0 until columns) fill(c, 29)
            for (r in 0 until 30) {
                fill(0, r)
                fill(columns - 1, r)
            }
            fill(10, 28, SolidShape.RISING)
            add(Solid.moving(400f, 300f, 460f, 316f))
            add(Solid.moving(200f, 340f, 240f, 364f))
        }
        // a stack, a pile of every kind of shape, and a kinematic paddle sweeping through them
        val stack = List(6) { world.rigidBody(Shape.box(20f, 20f), 100f, 454f - it * 20f) }
        val shapes = arrayOf(Shape.box(16f, 16f), Shape.circle(8f), Shape.capsule(20f, 5f), Shape.polygon(-8f, 6f, 0f, -8f, 8f, 6f))
        // every third rolls against resistance, and every fifth is damped of its own
        val rough = Material(rollingResistance = 0.2f)
        repeat(40) {
            val material = if (it % 3 == 0) rough else Material.DEFAULT
            val x = 250f + (it % 8) * 20f
            val body = world.rigidBody(shapes[it % shapes.size], x, 200f + (it / 8) * 24f, angle = it * 0.4f, material = material)
            if (it % 5 == 0) {
                world.rigidBodies.setLinearDamping(body, 1f)
                world.rigidBodies.setAngularDamping(body, 2f)
            }
        }
        val paddle = world.rigidBody(Shape.box(60f, 8f), 300f, 380f, kind = BodyKind.KINEMATIC)
        world.rigidBodies.setAngularVelocity(paddle, 1f)
        // blobs and grains among them, and a rope tied to a crate, so the soft-rigid coupling runs too
        repeat(4) { world.softBody(SoftBodyShape.semiDisc(13f, 14, 8, 34f), 200f + it * 60f, 440f) }
        repeat(30) { world.particles.add(260f + it % 10 * 5f, 100f + it / 10 * 5f, radius = 2f, bodyCollision = BodyCollision.COLLIDE) }
        val knot = world.particles.add(100f, 330f)
        world.attach(knot, stack[0])
        // and joints of every kind, with limits, motors and a weld that breaks
        val arm = world.rigidBody(Shape.box(40f, 6f), 500f, 100f)
        val hinge = world.joints.hinge(arm, JointEnd.WORLD, 480f, 100f)
        world.joints.setLimits(hinge, -1f, 1f)
        world.joints.setMotor(hinge, 3f, 1e5f)
        val lift = world.rigidBody(Shape.box(30f, 6f), 560f, 100f)
        val slider = world.joints.slider(lift, JointEnd.WORLD, 560f, 100f, 0f, 1f)
        world.joints.setLimits(slider, -60f, 0f)
        world.joints.setMotor(slider, 20f, 1e5f)
        world.joints.weld(world.rigidBody(Shape.box(10f, 10f), 600f, 60f), JointEnd.WORLD, 600f, 55f, breakForce = 1e4f)
        world.joints.distance(arm, knot, 510f, 100f, 100f, 330f)
        val objects = measure { repeat(200) { world.step(1f / 60f) } }
        assertTrue(objects < 20, "200 steps allocated $objects objects")
    }

    @Test
    fun readingTouchesAndTheStoresAllocatesNothing() {
        val world = PhysicsWorld()
        world.solids = SolidGrid(40, 30, 16f).apply { for (c in 0 until columns) fill(c, 29) }
        val bodies = world.rigidBodies
        // crates that bounce, so touches begin and end all the time
        repeat(30) {
            world.rigidBody(Shape.box(12f, 12f), 40f + it * 18f, 300f + (it % 5) * 20f, material = Material(restitution = 0.9f))
        }
        val drop = world.particles.add(300f, 100f)
        var read = 0f
        var seen = 0
        val lists = arrayOf(world.events.contactsBegun, world.events.contactsEnded)
        val objects = measure {
            repeat(200) {
                world.step(1f / 60f)
                for (touches in lists) {
                    for (i in 0 until touches.size) {
                        val touch = touches[i]
                        if (touch.a.kind != TouchKind.RIGID_BODY) continue
                        val body = touch.a.toRigidBody()
                        if (bodies.isAlive(body)) read += bodies.xOf(body) + bodies.velocityYOf(body) + bodies.angleOf(body)
                        if (touches.has(touch.a, touch.b) && touch.involves(TouchSide.SOLIDS)) seen++
                        read += touch.approachSpeed
                    }
                }
                read += world.particles.yOf(drop) + world.velocityYOf(drop)
            }
        }
        assertTrue(seen > 0, "crates touched the floor")
        assertTrue(read.isFinite())
        assertTrue(objects < 20, "200 steps of reading touches and the stores allocated $objects objects")
    }

    @Test
    fun buildingTheBroadphaseAllocatesNothingOnceItHasGrown() {
        val bp = Broadphase()
        val random = kotlin.random.Random(1)
        val xs = FloatArray(2000) { random.nextFloat() * 1000f }
        val ys = FloatArray(2000) { random.nextFloat() * 1000f }
        val objects = measure {
            repeat(100) {
                bp.clear()
                for (i in xs.indices) bp.addMoving(i, xs[i], ys[i], 2f, 3f, 2f)
                bp.build()
            }
        }
        assertTrue(objects < 20, "100 builds allocated $objects objects")
    }
}
