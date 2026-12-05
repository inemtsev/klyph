package klyph.physics

import klyph.app.App
import klyph.app.Phase
import klyph.entity.ComponentType
import klyph.entity.Entity
import klyph.entity.Transform
import klyph.entity.World
import klyph.scene.SceneBuilder
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.time.Duration

/**
 * A [PhysicsWorld] run by a klyph app: [App.addPhysics] makes one for the app and steps it every
 * fixed step, and [SceneBuilder.addPhysics] makes one for a scene each time it enters and steps it
 * while the scene is on top. After each step, every entity whose [PhysicsBody] belongs to this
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
     * World that is stepped. Swap it to change levels: entities linked with [PhysicsBody.of] given
     * the old world stay where they are, and those linked without a world follow whatever has the
     * same slot in the new one, so remove or relink them. A scene's world needs no swap: the scene
     * gets a new one each time it enters.
     */
    public var world: PhysicsWorld = world

    /** Whether the world is held still: it is not stepped and entities do not move. [step] still works, one at a time. */
    public var isPaused: Boolean = false

    /** Number of steps taken since this was made. */
    public var stepCount: Long = 0L
        private set

    /** What [follow] does with a link made without a world: a scene's world sets it before each step. */
    internal var unboundLinks: UnboundLinks = UnboundLinks.MOVE

    /**
     * Steps [world] by [dt], then moves the entities of [entities] linked to it to their bodies, as
     * [follow] does. Like [follow], it fails on an entity linked without a world when this is a
     * scene's world and the app has no world of its own, after the world has stepped.
     *
     * @throws IllegalArgumentException if [dt] is not more than zero or is infinite.
     * @throws IllegalStateException if this is a scene's world, the app has no world of its own, and
     *   an entity is linked without a world, which nothing would move.
     */
    public fun step(entities: World, dt: Duration) {
        world.step(dt)
        stepCount++
        follow(entities)
    }

    /**
     * Moves every entity of [entities] with a [Transform] and a [PhysicsBody] of this to where its
     * body is now. A link made with [PhysicsBody.of] given a world is this one's while that world is
     * [world]. A link made without one is moved by the app's own world, from [App.addPhysics], and by
     * a [Physics] made by hand, never by a scene's world. Entities linked to another world are left
     * alone, so several worlds can run over one entity world.
     *
     * @throws IllegalStateException if this is a scene's world, the app has no world of its own, and
     *   an entity is linked without a world, which nothing would move.
     */
    public fun follow(entities: World) {
        val world = world
        val unbound = unboundLinks
        entities.forEach(PhysicsBody, Transform) { entity, body, transform ->
            val linked = body.world
            if (linked === world || linked == null && movesUnbound(unbound, entity)) body.moveTo(world, transform)
        }
    }

    override fun toString(): String = "Physics(steps=$stepCount, paused=$isPaused)"
}

/**
 * Returns `true` if a [Physics] whose links made without a world are [unbound] moves such a link
 * of [entity].
 *
 * @throws IllegalStateException if [unbound] is [UnboundLinks.REJECT].
 */
private fun movesUnbound(unbound: UnboundLinks, entity: Entity): Boolean {
    check(unbound != UnboundLinks.REJECT) {
        "Entity $entity is linked without a world, which only the app's own world moves; " +
            "link it with PhysicsBody.of(body, world)."
    }
    return unbound == UnboundLinks.MOVE
}

/** What a [Physics] does with a [PhysicsBody] made without a world. */
internal enum class UnboundLinks {
    /** Moves it: the app's own world, or a [Physics] made by hand. */
    MOVE,

    /** Leaves it to the app's own world: a scene's world while the app has one. */
    SKIP,

    /** Fails, as nothing would move it: a scene's world while the app has none. */
    REJECT,
}

/**
 * Links an entity to a body in a [Physics]' world: after each step its [Transform] is put where
 * the body is, and turned as the body is. Make one with [PhysicsBody.of], and add it as
 * `world.add(entity, PhysicsBody, PhysicsBody.of(box, world))`.
 *
 * Give [PhysicsBody.of] the world the body is in, and only that world moves the entity. A link made
 * without a world belongs to the app's own world, from [App.addPhysics], as in an app with one
 * world: a scene's world never moves it, and fails when it finds one while the app has no world of
 * its own. Link the bodies of a scene's world with their world.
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
    /** The world the body is in, or `null` for a link made without one. */
    internal val world: PhysicsWorld?,
) {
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
         * Returns a link that follows [body] of [world]: its shapes' origin and its angle. Only the
         * [Physics] that steps [world] moves it.
         *
         * @sample samples.physics.AppSamples.physicsBody
         */
        public fun of(body: RigidBody, world: PhysicsWorld): PhysicsBody = PhysicsBody(RIGID, body.bits, world)

        /**
         * Returns a link that follows [body]: its shapes' origin and its angle. A scene's world
         * never moves it; for one, give the world.
         */
        public fun of(body: RigidBody): PhysicsBody = PhysicsBody(RIGID, body.bits, null)

        /**
         * Returns a link that follows [body] of [world]: the middle of its ring, and how far it has
         * turned. Only the [Physics] that steps [world] moves it.
         */
        public fun of(body: SoftBody, world: PhysicsWorld): PhysicsBody = PhysicsBody(SOFT, body.bits, world)

        /**
         * Returns a link that follows [body]: the middle of its ring, and how far it has turned.
         * A scene's world never moves it; for one, give the world.
         */
        public fun of(body: SoftBody): PhysicsBody = PhysicsBody(SOFT, body.bits, null)

        /**
         * Returns a link that follows [particle] of [world]: its place. Only the [Physics] that steps
         * [world] moves it.
         */
        public fun of(particle: Particle, world: PhysicsWorld): PhysicsBody = PhysicsBody(PARTICLE, particle.bits, world)

        /**
         * Returns a link that follows [particle]: its place. A scene's world never moves it; for one,
         * give the world.
         */
        public fun of(particle: Particle): PhysicsBody = PhysicsBody(PARTICLE, particle.bits, null)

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
 * Link the scene's bodies with [PhysicsBody.of] given the world: its step leaves links made without
 * a world to the app's own world, and throws [IllegalStateException] when it finds one while the
 * app has no world of its own.
 *
 * @sample samples.physics.AppSamples.addPhysics
 */
public fun SceneBuilder.addPhysics(create: () -> PhysicsWorld = { PhysicsWorld() }) {
    val world = SceneWorld(create)
    onPrepare { app -> app.sceneWorlds().enter(world, appHasWorld = app.resources.has<Physics>()) }
    addSystem(Phase.FIXED_UPDATE) { app ->
        world.step(app.world, app.time.fixedDelta, appHasWorld = app.resources.has<Physics>())
    }
}

/**
 * The [Physics] systems work on: the world of the topmost scene on [App.scenes] that has one, made
 * by [SceneBuilder.addPhysics], or else the app's own, from [addPhysics].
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
