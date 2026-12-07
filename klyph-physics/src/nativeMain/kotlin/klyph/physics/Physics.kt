package klyph.physics

import klyph.app.App
import klyph.app.Phase
import klyph.entity.ComponentType
import klyph.entity.Entity
import klyph.entity.Transform
import klyph.entity.World
import klyph.entity.snapInterpolation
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
 * A link is also placed on its body before its first step: by the fixed-step system, after the step
 * or in its place while the world is paused, or, in a frame with no fixed step, by a
 * [Phase.LATE_UPDATE] system that [App.addPhysics] and [SceneBuilder.addPhysics] add. The entity is
 * drawn where its body is from then on.
 *
 * Give the entity [klyph.entity.Interpolated] too and klyph draws it between the last two steps, so it
 * moves smoothly at any frame rate. A placed entity does not slide in from where it was spawned.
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

    /** The entities each kind of body was last followed to, by slot. */
    private val rigidEntities = LinkedEntities()
    private val softEntities = LinkedEntities()
    private val particleEntities = LinkedEntities()

    /** The entity world given to the last [follow], whose entities the tables hold. */
    private var followed: World? = null

    /** Number of [follow] calls so far, which stamps each table entry with the follow that wrote it. */
    private var follows = 0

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
     * [world] to where its body is now, and places each link not yet placed, as [PhysicsBody] says.
     * A link knows its world from the body's handle, so the
     * entities linked to bodies of another world are left alone, and several worlds can run over one
     * entity world: the app's and each scene's.
     */
    public fun follow(entities: World) {
        val world = world
        val number = world.number
        if (follows == Int.MAX_VALUE) {
            rigidEntities.forget()
            softEntities.forget()
            particleEntities.forget()
            follows = 0
        }
        val stamp = ++follows
        followed = entities
        entities.forEach(PhysicsBody, Transform) { entity, body, transform ->
            if (body.worldNumber == number && body.moveTo(world, transform)) {
                body.markPlaced(entities, entity)
                when (body.kind) {
                    PhysicsBody.RIGID -> rigidEntities.put(body.bits, entity, stamp)
                    PhysicsBody.SOFT -> softEntities.put(body.bits, entity, stamp)
                    else -> particleEntities.put(body.bits, entity, stamp)
                }
            }
        }
    }

    /**
     * Moves the links of [world] that are not placed yet to their bodies, snaps an
     * [klyph.entity.Interpolated] one there and marks it placed; the placed ones are left alone. It
     * runs in place of a step while the world is paused and in a late-update system every frame, so a
     * body linked while paused or between two fixed steps is in place before it is drawn. It allocates nothing.
     */
    internal fun place(entities: World) {
        val world = world
        val number = world.number
        // the flag first: once placed, a link costs one read here and its Transform is never looked up
        entities.forEach(PhysicsBody) { entity, body ->
            if (body.isPlaced || body.worldNumber != number) return@forEach
            val transform = entities.getOrNull(entity, Transform) ?: return@forEach
            if (body.moveTo(world, transform)) body.markPlaced(entities, entity)
        }
    }

    /**
     * Returns the entity the last [follow] or [step] moved to [body], or `null` if none did. It is
     * found in a table the follow fills as it moves the entities, so it allocates nothing and costs
     * one array read: a contact's body becomes the piece it is drawn as, with no map kept by the game.
     *
     * Returns `null` for a body of another world than [world], for a body that has been removed, for
     * an entity destroyed since, and for a link added since the last follow, which the next one finds.
     * When two entities are linked to one body, the one the follow came to last is returned.
     *
     * @sample samples.physics.AppSamples.entityOrNull
     */
    public fun entityOrNull(body: RigidBody): Entity? {
        val bodies = world.rigidBodies
        if (!bodies.isCurrent(body.bits)) return null
        return rigidEntities.get(body.bits, follows, followed)
    }

    /**
     * Returns the entity the last [follow] or [step] moved to [body], or `null` if none did, as the
     * rigid body's [entityOrNull] does.
     */
    public fun entityOrNull(body: SoftBody): Entity? {
        if (!world.softBodies.slots.isCurrent(body.bits)) return null
        return softEntities.get(body.bits, follows, followed)
    }

    /**
     * Returns the entity the last [follow] or [step] moved to [particle], or `null` if none did, as
     * the rigid body's [entityOrNull] does.
     */
    public fun entityOrNull(particle: Particle): Entity? {
        val particles = world.particles
        if (!particles.isCurrent(particle.bits)) return null
        return particleEntities.get(particle.bits, follows, followed)
    }

    override fun toString(): String = "Physics(steps=$stepCount, paused=$isPaused)"
}

/**
 * Links an entity to a body: its [Transform] is put where the body is, and turned as the body is,
 * as soon as it is linked and after each step of the body's world. Make one with [PhysicsBody.of], and add it as
 * `world.add(entity, PhysicsBody, PhysicsBody.of(box))`. The body's handle names its world, so the
 * [Physics] that steps that world moves the entity, whether it is the app's or a scene's, and no
 * other does.
 *
 * The first move does not wait for a step: the world's fixed-step system makes it after its step,
 * or in its place while the world is paused, and in a frame with no fixed step a
 * [Phase.LATE_UPDATE] system makes it, so the entity is drawn at its body, not where it was spawned.
 * See [App.addPhysics] for where these systems run. That move also makes an
 * [klyph.entity.Interpolated] entity's previous place its body's, so it does not slide in.
 *
 * A rigid body's place is its shapes' origin, the point (0, 0) they were made around, turned with the
 * body: the point given to [PhysicsWorld.rigidBody], which is its centre of mass unless its shapes are
 * off centre, as a hammer's are. [RigidBodies.originXOf] and [RigidBodies.originYOf] read it. A soft
 * body's place is the middle of its ring. A soft body has no one angle, so it turns as its first
 * ring point goes round the middle, from where that was when the link was first followed. A particle
 * does not turn. A body that has been removed leaves its entity where it was, even once a new body
 * has taken its slot.
 *
 * [toString] names the body, for example `PhysicsBody(RigidBody(slot=3, generation=0))`.
 *
 * @sample samples.physics.AppSamples.physicsBody
 */
public class PhysicsBody private constructor(
    /** What kind of body it follows: [RIGID], [SOFT] or [PARTICLE]. */
    internal val kind: Int,
    /** The bits of the body's handle, which name its slot, its generation and its world. */
    internal val bits: Long,
) {
    /** The number of the world the body is in. */
    internal val worldNumber: Int get() = HandleBits.world(bits)

    /** For a soft body: the angle its first ring point was at, seen from its middle, when first followed. */
    private var startAngle = Float.NaN

    /** Whether the link has been moved to its body once, and an interpolated entity snapped there. */
    internal var isPlaced: Boolean = false
        private set

    /** Marks the link placed, after its first move, and draws [entity] there at once if it is interpolated. */
    internal fun markPlaced(entities: World, entity: Entity) {
        if (isPlaced) return
        entities.snapInterpolation(entity)
        isPlaced = true
    }

    /** Moves [transform] to the body in [world], and returns `false`, moving nothing, if the body was removed. */
    internal fun moveTo(world: PhysicsWorld, transform: Transform): Boolean = when (kind) {
        RIGID -> moveToRigidBody(world.rigidBodies, transform)
        SOFT -> moveToSoftBody(world, transform)
        else -> moveToParticle(world.particles, transform)
    }

    private fun moveToRigidBody(bodies: RigidBodies, transform: Transform): Boolean {
        if (!bodies.isCurrent(bits)) return false
        val b = HandleBits.index(bits)
        transform.x = bodies.originX(b)
        transform.y = bodies.originY(b)
        transform.rotation = bodies.angle(b)
        return true
    }

    private fun moveToSoftBody(world: PhysicsWorld, transform: Transform): Boolean {
        val bodies = world.softBodies
        if (!bodies.slots.isCurrent(bits)) return false
        val b = HandleBits.index(bits)
        val x = bodies.centerX(b)
        val y = bodies.centerY(b)
        val first = bodies.particle(b, 0)
        val angle = atan2(world.particles.y(first) - y, world.particles.x(first) - x)
        if (startAngle.isNaN()) startAngle = angle
        transform.x = x
        transform.y = y
        transform.rotation = wrap(angle - startAngle)
        return true
    }

    private fun moveToParticle(particles: Particles, transform: Transform): Boolean {
        if (!particles.isCurrent(bits)) return false
        val p = HandleBits.index(bits)
        transform.x = particles.x(p)
        transform.y = particles.y(p)
        return true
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
        internal const val RIGID = 0
        internal const val SOFT = 1
        internal const val PARTICLE = 2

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
 * step, unless paused, then moves every entity linked to it by a [PhysicsBody] to its body. A link
 * is placed on its body before its first step: by this system after the step, or in its place while
 * the world is paused, and in a frame with no fixed step by a [Phase.LATE_UPDATE] system this also
 * adds, so it is drawn in place and, with [klyph.entity.Interpolated], does not slide in from where
 * it was spawned. It
 * steps whatever scene is on top; for a world that pauses with its scene and starts over each time
 * the scene enters, use [SceneBuilder.addPhysics] instead. [physics] finds this one when no scene
 * on the stack has a world of its own.
 *
 * Systems run in the order they are added. Add the fixed-step systems that push, steer or spawn
 * things before calling this, and those that read what happened, such as contacts, after. The same
 * holds in [Phase.LATE_UPDATE]: a late-update system added before this call, such as a camera
 * following a body's entity, sees a link made since the last fixed step where it was spawned.
 *
 * @throws IllegalArgumentException if this app already runs a world of its own.
 */
public fun App.addPhysics(world: PhysicsWorld = PhysicsWorld()): Physics {
    require(!resources.has<Physics>()) { "App already runs a world of its own; change it with Physics.world." }
    val physics = Physics(world)
    resources.insert(physics)
    addSystem(Phase.FIXED_UPDATE) { app ->
        if (physics.isPaused) physics.place(app.world) else physics.step(app.world, app.time.fixedDelta)
    }
    addSystem(Phase.LATE_UPDATE) { app -> physics.place(app.world) }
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
 * A link is placed on its body before its first step, as for the app's world: by the scene's
 * fixed-step system, after the step or in its place while paused, or, in a frame with no fixed step,
 * by a [Phase.LATE_UPDATE] system this adds to the scene. Scene systems run after all of the app's,
 * so an app's late-update system, such as a camera following one of the scene's bodies, sees a link
 * made since the last fixed step where it was spawned; follow it from a scene system added after
 * this call instead.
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
    addSystem(Phase.LATE_UPDATE) { app -> world.place(app.world) }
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

/**
 * The entities one kind of body was followed to, by slot: the handle's bits, the entity and the
 * number of the follow that wrote them. An entity is stored only when it changes, so a follow that
 * finds the same links as the last allocates nothing.
 */
internal class LinkedEntities {
    private var bits = LongArray(0)
    private var stamps = IntArray(0)
    private var entities = arrayOfNulls<Entity>(0)

    /** Writes down that the follow numbered [stamp] moved [entity] to the body of handle [bits]. */
    fun put(bits: Long, entity: Entity, stamp: Int) {
        val slot = HandleBits.index(bits)
        if (slot >= stamps.size) grow(slot)
        this.bits[slot] = bits
        stamps[slot] = stamp
        val old = entities[slot]
        if (old == null || old.index != entity.index || old.generation != entity.generation) entities[slot] = entity
    }

    /**
     * Returns the entity the follow numbered [stamp] moved to the body of handle [bits], if it is
     * still alive in [entities], or `null`.
     */
    fun get(bits: Long, stamp: Int, entities: World?): Entity? {
        val slot = HandleBits.index(bits)
        val entity = if (isFollowed(slot, bits, stamp)) this.entities[slot] else null
        // Returned as read from the array, already boxed: a non-null Entity returned as Entity? would be boxed anew.
        return if (entity != null && entities != null && entities.isAlive(entity)) this.entities[slot] else null
    }

    /** Whether the follow numbered [stamp] wrote [slot], for the body of handle [bits]. */
    private fun isFollowed(slot: Int, bits: Long, stamp: Int): Boolean =
        slot < stamps.size && stamps[slot] == stamp && this.bits[slot] == bits

    /** Forgets every entry, before the follow count starts again. */
    fun forget() {
        stamps.fill(0)
    }

    private fun grow(slot: Int) {
        val size = maxOf(slot + 1, stamps.size * 2, MIN_SIZE)
        bits = bits.copyOf(size)
        stamps = stamps.copyOf(size)
        entities = entities.copyOf(size)
    }

    override fun toString(): String = "LinkedEntities(slots=${stamps.size})"

    private companion object {
        const val MIN_SIZE = 16
    }
}
