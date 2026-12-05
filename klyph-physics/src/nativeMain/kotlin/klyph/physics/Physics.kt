package klyph.physics

import klyph.app.App
import klyph.app.Phase
import klyph.entity.ComponentType
import klyph.entity.Transform
import klyph.entity.World
import klyph.scene.SceneBuilder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.time.Duration

/**
 * A [PhysicsWorld] run by a klyph app: [App.addPhysics] makes one for the app and steps it every
 * fixed step, and [SceneBuilder.addPhysics] makes one for a scene each time it enters and steps it
 * while the scene is on top. After each step, every entity whose [PhysicsBody] links a body of this
 * world is moved to where its body is, and the entities of other worlds are left alone.
 *
 * Give the entity [klyph.entity.Interpolated] too and klyph draws it between the last two steps, so it
 * moves smoothly at any frame rate.
 *
 * [toString] gives the step count and whether it is paused, for example
 * `Physics(steps=600, paused=false)`.
 *
 * @sample samples.physics.AppSamples.physics
 */
public class Physics(world: PhysicsWorld) {
    /**
     * World that is stepped. Swap it to change levels: the entities linked to bodies of the old
     * world stay where they are, as their handles belong to it, so remove them or link them to bodies
     * of the new one. A scene's world needs no swap: the scene gets a new one each time it enters.
     */
    public var world: PhysicsWorld = world

    /** Whether the world is held still: it is not stepped and entities do not move. [step] still works, one at a time. */
    public var isPaused: Boolean = false

    /** Number of steps taken since this was made. */
    public var stepCount: Long = 0L
        private set

    /**
     * Steps [world] by [dt], then moves the entities of [entities] linked to it to their bodies, as
     * [follow] does.
     *
     * @throws IllegalArgumentException if [dt] is not more than zero or is infinite.
     */
    public fun step(entities: World, dt: Duration) {
        world.step(dt)
        stepCount++
        follow(entities)
    }

    /**
     * Moves every entity of [entities] with a [Transform] and a [PhysicsBody] linking a body of
     * [world] to where its body is now. A link knows its world from the body's handle, so the
     * entities linked to bodies of another world are left alone, and several worlds can run over one
     * entity world: the app's and each scene's.
     */
    public fun follow(entities: World) {
        val world = world
        val number = world.number
        entities.forEach(PhysicsBody, Transform) { _, body, transform ->
            if (body.worldNumber == number) body.moveTo(world, transform)
        }
    }

    override fun toString(): String = "Physics(steps=$stepCount, paused=$isPaused)"
}

/**
 * Links an entity to a body: after each step of the body's world its [Transform] is put where the
 * body is, and turned as the body is. Make one with [PhysicsBody.of], and add it as
 * `world.add(entity, PhysicsBody, PhysicsBody.of(box))`. The body's handle names its world, so the
 * [Physics] that steps that world moves the entity, whether it is the app's or a scene's, and no
 * other does.
 *
 * A rigid body's place is its shapes' origin, the point (0, 0) they were made around, turned with the
 * body: the point given to [PhysicsWorld.rigidBody], which is its centre of mass unless its shapes are
 * off centre, as a hammer's are. A soft body's place is the middle of its ring. A soft body has
 * no one angle, so it turns as its first ring point goes round the middle, from where that was when
 * the link was first followed. A particle does not turn. A body that has been removed leaves its
 * entity where it was, even once a new body has taken its slot.
 *
 * [toString] names the body, for example `PhysicsBody(RigidBody(slot=3, generation=0))`.
 *
 * @sample samples.physics.AppSamples.physicsBody
 */
public class PhysicsBody private constructor(
    private val kind: Int,
    /** The bits of the body's handle, which name its slot, its generation and its world. */
    private val bits: Long,
) {
    /** The number of the world the body is in. */
    internal val worldNumber: Int get() = HandleBits.world(bits)

    /** For a soft body: the angle its first ring point was at, seen from its middle, when first followed. */
    private var startAngle = Float.NaN

    internal fun moveTo(world: PhysicsWorld, transform: Transform) {
        when (kind) {
            RIGID -> {
                val bodies = world.rigidBodies
                if (!bodies.generations.isCurrent(bits, bodies.end)) return
                val b = HandleBits.index(bits)
                transform.x = bodies.originX(b)
                transform.y = bodies.originY(b)
                transform.rotation = bodies.angle(b)
            }
            SOFT -> {
                val bodies = world.softBodies
                if (!bodies.slots.isCurrent(bits)) return
                val b = HandleBits.index(bits)
                val x = bodies.centerX(b)
                val y = bodies.centerY(b)
                val first = bodies.particle(b, 0)
                val angle = atan2(world.particles.y(first) - y, world.particles.x(first) - x)
                if (startAngle.isNaN()) startAngle = angle
                transform.x = x
                transform.y = y
                transform.rotation = wrap(angle - startAngle)
            }
            else -> {
                val particles = world.particles
                if (!particles.generations.isCurrent(bits, particles.end)) return
                val p = HandleBits.index(bits)
                transform.x = particles.x(p)
                transform.y = particles.y(p)
            }
        }
    }

    override fun toString(): String {
        val body = when (kind) {
            RIGID -> RigidBody(bits).toString()
            SOFT -> SoftBody(bits).toString()
            else -> Particle(bits).toString()
        }
        return "PhysicsBody($body)"
    }

    /** Makes the links, and is the component type they are stored under. */
    public companion object : ComponentType<PhysicsBody>("PhysicsBody") {
        private const val RIGID = 0
        private const val SOFT = 1
        private const val PARTICLE = 2

        /**
         * Returns a link that follows [body]: its shapes' origin and its angle. The [Physics] that
         * steps the body's world moves it.
         *
         * @sample samples.physics.AppSamples.physicsBody
         */
        public fun of(body: RigidBody): PhysicsBody = PhysicsBody(RIGID, body.bits)

        /**
         * Returns a link that follows [body], as [of] does without a world: the body's handle names
         * its world, so [world] is not needed.
         */
        @Deprecated("A body's handle names its world.", ReplaceWith("PhysicsBody.of(body)"))
        @Suppress("UnusedParameter")
        public fun of(body: RigidBody, world: PhysicsWorld): PhysicsBody = of(body)

        /**
         * Returns a link that follows [body]: the middle of its ring, and how far it has turned. The
         * [Physics] that steps the body's world moves it.
         */
        public fun of(body: SoftBody): PhysicsBody = PhysicsBody(SOFT, body.bits)

        /**
         * Returns a link that follows [body], as [of] does without a world: the body's handle names
         * its world, so [world] is not needed.
         */
        @Deprecated("A body's handle names its world.", ReplaceWith("PhysicsBody.of(body)"))
        @Suppress("UnusedParameter")
        public fun of(body: SoftBody, world: PhysicsWorld): PhysicsBody = of(body)

        /**
         * Returns a link that follows [particle]: its place. The [Physics] that steps the particle's
         * world moves it.
         */
        public fun of(particle: Particle): PhysicsBody = PhysicsBody(PARTICLE, particle.bits)

        /**
         * Returns a link that follows [particle], as [of] does without a world: the particle's handle
         * names its world, so [world] is not needed.
         */
        @Deprecated("A particle's handle names its world.", ReplaceWith("PhysicsBody.of(particle)"))
        @Suppress("UnusedParameter")
        public fun of(particle: Particle, world: PhysicsWorld): PhysicsBody = of(particle)

        private const val TWO_PI = (2.0 * PI).toFloat()

        /** [angle] brought into -π..π, so a soft body that has rolled many times is not drawn at a huge angle. */
        private fun wrap(angle: Float): Float {
            var a = angle % TWO_PI
            if (a > PI.toFloat()) a -= TWO_PI
            if (a < -PI.toFloat()) a += TWO_PI
            return a
        }
    }
}

/**
 * Runs [world] in this app and returns its [Physics]: steps it in [Phase.FIXED_UPDATE] by the fixed
 * step, unless paused, then moves every entity linked to it by a [PhysicsBody] to its body. It
 * steps whatever scene is on top; for a world that pauses with its scene and starts over each time
 * the scene enters, use [SceneBuilder.addPhysics] instead. [physics] finds this one when no scene
 * on the stack has a world of its own.
 *
 * Systems run in the order they are added. Add the fixed-step systems that push, steer or spawn
 * things before calling this, and those that read what happened, such as contacts, after.
 *
 * @throws IllegalArgumentException if this app already runs a world of its own.
 */
public fun App.addPhysics(world: PhysicsWorld = PhysicsWorld()): Physics {
    require(!resources.has<Physics>()) { "App already runs a world of its own; change it with Physics.world." }
    val physics = Physics(world)
    resources.insert(physics)
    addSystem(Phase.FIXED_UPDATE) { app ->
        if (!physics.isPaused) physics.step(app.world, app.time.fixedDelta)
    }
    return physics
}

/**
 * Gives the scene a physics world of its own, which [create] makes each time the scene enters the
 * stack and which is dropped when it leaves, with the entities the scene owns. While the scene is
 * the topmost scene on the stack with a world, [App.physics] returns it, in the scene's actions and
 * systems and in a scene with no world pushed over it, such as a pause menu.
 *
 * The world is stepped by the fixed step in a [Phase.FIXED_UPDATE] system that this adds to the
 * scene, so it runs only while the scene is on top: a scene pushed over it freezes the world, and
 * a pop goes on from the same step. The scene's systems added before this call run before the
 * step and those added after it run after, and after each step the entities linked to the world
 * by a [PhysicsBody] follow their bodies. [Physics.isPaused] still holds the world still, and
 * [Physics.step] still steps it by hand.
 *
 * The world is made by an `onPrepare` action that this adds, which runs before every `onEnter`
 * action of the scene, so the level built in `onEnter` goes into the new world wherever this call
 * is in the builder. [create] runs once for each entry and should return a new world. The scene
 * keeps the world on an entity of its own, which `World.entityCount` counts.
 *
 * A scene has one world: if it calls this twice, the second world's `onPrepare` action throws
 * [IllegalStateException] when the scene enters, and the scene does not enter.
 *
 * Link the scene's bodies to entities with [PhysicsBody.of], as the app's: each body's handle names
 * the world it is in, so this world moves only the entities linked to its own bodies.
 *
 * @sample samples.physics.AppSamples.addPhysics
 */
public fun SceneBuilder.addPhysics(create: () -> PhysicsWorld = { PhysicsWorld() }) {
    val world = SceneWorld(create)
    onPrepare { app -> app.sceneWorlds().enter(world) }
    addSystem(Phase.FIXED_UPDATE) { app -> world.step(app.world, app.time.fixedDelta) }
}

/**
 * The [Physics] systems work on: the world of the topmost scene on [App.scenes] that has one, made
 * by [SceneBuilder.addPhysics], or else the app's own, from [addPhysics]. Bodies made in either are
 * linked to entities the same way, with [PhysicsBody.of]: each link follows the world its body is in.
 *
 * @throws NoSuchElementException if no scene on the stack has a world and the app has none.
 */
public val App.physics: Physics
    get() = physicsOrNull ?: throw NoSuchElementException(
        "App has no physics; call addPhysics on the app, or in the builder of a scene on the stack.",
    )

/**
 * The [Physics] systems work on, as [physics] finds it, or `null` if no scene on the stack has a
 * world and the app has none.
 */
public val App.physicsOrNull: Physics?
    get() = physicsOf(scenes.currentOrNull, resources)

/** Returns the worlds of this app's scenes, made the first time a scene with a world enters. */
private fun App.sceneWorlds(): SceneWorlds = resources.sceneWorlds { SceneWorlds(StackOrder(scenes), world) }
