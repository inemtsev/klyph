package klyph.physics

import klyph.app.App
import klyph.app.Phase
import klyph.entity.ComponentType
import klyph.entity.Transform
import klyph.entity.World
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.time.Duration

/**
 * A [PhysicsWorld] run by a klyph app: [App.addPhysics] makes one and steps it every fixed step.
 * After each step, every entity whose [PhysicsBody] belongs to this world is moved to where its
 * body is, and the entities of other worlds are left alone.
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
     * World that is stepped. Swap it to change levels: entities linked with [PhysicsBody.of] given
     * the old world stay where they are, and those linked without a world follow whatever has the
     * same slot in the new one, so remove or relink them.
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
     * Moves every entity of [entities] with a [Transform] and a [PhysicsBody] of this to where its
     * body is now. A link made with [PhysicsBody.of] given a world is this one's while that world is
     * [world]; a link made without one is this one's if this is the first [Physics] to move it.
     * Entities linked to another world are left alone, so several worlds can run over one entity
     * world.
     */
    public fun follow(entities: World) {
        val world = world
        entities.forEach(PhysicsBody, Transform) { _, body, transform ->
            if (body.isMovedBy(this)) body.moveTo(world, transform)
        }
    }

    override fun toString(): String = "Physics(steps=$stepCount, paused=$isPaused)"
}

/**
 * Links an entity to a body in a [Physics]' world: after each step its [Transform] is put where
 * the body is, and turned as the body is. Make one with [PhysicsBody.of], and add it as
 * `world.add(entity, PhysicsBody, PhysicsBody.of(box, world))`.
 *
 * Give [PhysicsBody.of] the world the body is in, and only that world moves the entity. A link made
 * without a world belongs to the first [Physics] that moves it, which is right while one world
 * runs, but not when an app world and a scene world both step, or when a scene with a world is
 * pushed over another before that one has stepped.
 *
 * A rigid body's place is its shapes' origin, the point (0, 0) they were made around, turned with the
 * body: the point given to [PhysicsWorld.rigidBody], which is its centre of mass unless its shapes are
 * off centre, as a hammer's are. A soft body's place is the middle of its ring. A soft body has
 * no one angle, so it turns as its first ring point goes round the middle, from where that was when
 * the link was first followed. A particle does not turn. A body that has been removed leaves its
 * entity where it was.
 *
 * [toString] names the body, for example `PhysicsBody(RigidBody(3))`.
 *
 * @sample samples.physics.AppSamples.physicsBody
 */
public class PhysicsBody private constructor(
    private val kind: Int,
    private val index: Int,
    /** The world the body is in, or `null` for a link made without one. */
    private val world: PhysicsWorld?,
) {
    /** For a soft body: the angle its first ring point was at, seen from its middle, when first followed. */
    private var startAngle = Float.NaN

    /** For a link made without a world: the [Physics] that moved it first, the only one that moves it. */
    private var mover: Physics? = null

    /**
     * Returns `true` if [physics] moves this link: when [world] is its world, or for a link made
     * without a world, when [physics] is the first to ask.
     */
    internal fun isMovedBy(physics: Physics): Boolean {
        if (world != null) return world === physics.world
        val mover = mover ?: physics.also { mover = it }
        return mover === physics
    }

    internal fun moveTo(world: PhysicsWorld, transform: Transform) {
        when (kind) {
            RIGID -> {
                val bodies = world.rigidBodies
                if (!bodies.isAlive(index)) return
                transform.x = bodies.originX(index)
                transform.y = bodies.originY(index)
                transform.rotation = bodies.angle(index)
            }
            SOFT -> {
                val bodies = world.softBodies
                if (!bodies.isAlive(index)) return
                val x = bodies.centerX(index)
                val y = bodies.centerY(index)
                val first = bodies.particle(index, 0)
                val angle = atan2(world.particles.y(first) - y, world.particles.x(first) - x)
                if (startAngle.isNaN()) startAngle = angle
                transform.x = x
                transform.y = y
                transform.rotation = wrap(angle - startAngle)
            }
            else -> {
                val particles = world.particles
                if (!particles.isAlive(index)) return
                transform.x = particles.x(index)
                transform.y = particles.y(index)
            }
        }
    }

    override fun toString(): String {
        val body = when (kind) {
            RIGID -> RigidBody(index).toString()
            SOFT -> SoftBody(index).toString()
            else -> Particle(index).toString()
        }
        return "PhysicsBody($body)"
    }

    /** Makes the links, and is the component type they are stored under. */
    public companion object : ComponentType<PhysicsBody>("PhysicsBody") {
        private const val RIGID = 0
        private const val SOFT = 1
        private const val PARTICLE = 2

        /**
         * Returns a link that follows [body] of [world]: its shapes' origin and its angle. Only the
         * [Physics] that steps [world] moves it.
         *
         * @sample samples.physics.AppSamples.physicsBody
         */
        public fun of(body: RigidBody, world: PhysicsWorld): PhysicsBody = PhysicsBody(RIGID, body.index, world)

        /**
         * Returns a link that follows [body]: its shapes' origin and its angle. It belongs to the
         * first [Physics] that moves it; when more than one world runs, give the world instead.
         */
        public fun of(body: RigidBody): PhysicsBody = PhysicsBody(RIGID, body.index, null)

        /**
         * Returns a link that follows [body] of [world]: the middle of its ring, and how far it has
         * turned. Only the [Physics] that steps [world] moves it.
         */
        public fun of(body: SoftBody, world: PhysicsWorld): PhysicsBody = PhysicsBody(SOFT, body.index, world)

        /**
         * Returns a link that follows [body]: the middle of its ring, and how far it has turned. It
         * belongs to the first [Physics] that moves it; when more than one world runs, give the
         * world instead.
         */
        public fun of(body: SoftBody): PhysicsBody = PhysicsBody(SOFT, body.index, null)

        /**
         * Returns a link that follows [particle] of [world]: its place. Only the [Physics] that steps
         * [world] moves it.
         */
        public fun of(particle: Particle, world: PhysicsWorld): PhysicsBody = PhysicsBody(PARTICLE, particle.index, world)

        /**
         * Returns a link that follows [particle]: its place. It belongs to the first [Physics] that
         * moves it; when more than one world runs, give the world instead.
         */
        public fun of(particle: Particle): PhysicsBody = PhysicsBody(PARTICLE, particle.index, null)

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
 * step, unless paused, then moves every entity with a [PhysicsBody] and a [Transform] to its body.
 * The [Physics] is also kept as a resource: [physics] finds it again.
 *
 * Systems run in the order they are added. Add the fixed-step systems that push, steer or spawn
 * things before calling this, and those that read what happened, such as contacts, after.
 *
 * @throws IllegalArgumentException if this app already runs physics.
 */
public fun App.addPhysics(world: PhysicsWorld = PhysicsWorld()): Physics {
    require(!resources.has<Physics>()) { "App already runs physics; change its world with physics.world." }
    val physics = Physics(world)
    resources.insert(physics)
    addSystem(Phase.FIXED_UPDATE) { app ->
        if (!physics.isPaused) physics.step(app.world, app.time.fixedDelta)
    }
    return physics
}

/**
 * The [Physics] that [addPhysics] added to this app.
 *
 * @throws NoSuchElementException if [addPhysics] has not been called.
 */
public val App.physics: Physics get() = resources.get()

/** The [Physics] that [addPhysics] added to this app, or `null` if it has not been called. */
public val App.physicsOrNull: Physics? get() = resources.getOrNull()
