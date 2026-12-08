package klyph.physics

import klyph.collision.CollisionLayers
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** How a rigid body moves. */
public enum class BodyKind {
    /** Never moves: the ground, a wall. Nothing pushes it, and it has no velocity. */
    STATIC,

    /** Moves the way forces, contacts and joints push it, and falls under gravity. */
    DYNAMIC,

    /**
     * Moves only the way it's told, with its velocity or [RigidBodies.moveKinematic], whatever hits it:
     * a lift, a moving platform, a spinning paddle. It pushes dynamic bodies, they never push it.
     */
    KINEMATIC,
}

/**
 * Every rigid body in a [PhysicsWorld], as parallel arrays that a [RigidBody] handle indexes: bodies
 * that keep their shape and turn. A removed body's slot is handed out again by the next [add], but
 * its handle is not: every call here that takes a [RigidBody] throws [IllegalArgumentException] when
 * the body has been removed or belongs to another world. [isAlive] says which. To take a body out of
 * the world for a while and keep its handle, [disable] it; to hold it still, [setKind].
 *
 * A body has a position, the point it turns about (its centre of mass), and an angle in radians,
 * clockwise on screen since y grows down. Unlike a particle it keeps its velocity explicitly, linear
 * and angular, because turning needs one: each substep the world
 * 1. remembers where the body was, adds gravity to its velocity and moves it by that velocity,
 * 2. lets the solver push it about, by position and angle,
 * 3. and then takes the velocity to be how far it really moved, divided by the substep.
 *
 * The solver moves a body only through [shove], which keeps count, so step 3 adds what it moved the
 * body to the velocity rather than measuring the move from two positions: a body far from the origin
 * keeps every digit of its speed.
 *
 * That's Müller et al. 2020, "Detailed Rigid Body Simulation with Extended Position Based Dynamics":
 * the same XPBD as the particles, with rotation added. A [BodyKind.KINEMATIC] body skips steps 2 and
 * 3, and a [BodyKind.STATIC] one all three.
 *
 * The arrays grow by doubling when a body is added, never during a step.
 *
 * [toString] gives how many bodies are alive and asleep, for example `RigidBodies(size=40, asleep=12)`.
 */
public class RigidBodies internal constructor(initialCapacity: Int = 16, world: Int = 0) {
    /** The generation of each slot and the world's number, which make and check the handles. */
    internal val generations = Generations(world)

    internal var x = FloatArray(initialCapacity)
    internal var y = FloatArray(initialCapacity)
    internal var angle = FloatArray(initialCapacity)
    internal var prevX = FloatArray(initialCapacity)
    internal var prevY = FloatArray(initialCapacity)
    internal var prevAngle = FloatArray(initialCapacity)
    internal var vx = FloatArray(initialCapacity)
    internal var vy = FloatArray(initialCapacity)
    internal var omega = FloatArray(initialCapacity)
    internal var invMass = FloatArray(initialCapacity)

    // How far the solver has moved each body this substep, by position and angle: what its velocity changes by.
    private var movedX = FloatArray(initialCapacity)
    private var movedY = FloatArray(initialCapacity)
    private var turned = FloatArray(initialCapacity)
    internal var invInertia = FloatArray(initialCapacity)
    internal var kind = IntArray(initialCapacity)

    /**
     * What each slot holds: [FREE], no body; [ACTIVE], a body in the world; [DISABLED], a body taken out
     * of it by [disable], whose handle still works. Every loop of the solver skips all but [ACTIVE].
     */
    internal var state = ByteArray(initialCapacity)

    // Sleeping: whether each body is asleep, how long it has been still, and which island it fell asleep with.
    internal var asleep = BooleanArray(initialCapacity)
    internal var stillFor = FloatArray(initialCapacity)
    internal var island = IntArray(initialCapacity)

    // Each body's inverse mass and inertia as a dynamic body, kept while the solver sees 0 for both:
    // while it sleeps, and while [setKind] holds it static or kinematic.
    private var ownInvMass = FloatArray(initialCapacity)
    private var ownInvInertia = FloatArray(initialCapacity)

    // Bullets: whether each body is swept from where it was to where it is every substep, so it
    // can't pass through anything, and how thin it is at its thinnest, which says how finely.
    internal var bullet = BooleanArray(initialCapacity)
    internal var bulletCount: Int = 0
        private set

    /** Each body's collision layers and mask, as bits: see [PhysicsLayers]. */
    internal var category = IntArray(initialCapacity)
    internal var mask = IntArray(initialCapacity)

    /** Whether any body has ever been given a filter: until then, nobody need look. */
    internal var anyFiltered = false

    /** Whether each body is a sensor: see [setResponse]. */
    internal var sensor = BooleanArray(initialCapacity)

    /** Whether each body passes through the solids: see [setSolidCollision]. */
    internal var passesSolids = BooleanArray(initialCapacity)
    internal var thickness = FloatArray(initialCapacity)

    /** Number of bodies asleep. */
    public var sleepingCount: Int = 0
        private set

    /** What each body is made of, around its centre of mass; none for a body made with [add]. */
    internal var shapes = arrayOfNulls<Array<Shape>>(initialCapacity)

    /**
     * Where each body's centre of mass is from its shapes' origin, the point (0, 0) they were made
     * around, before the body turns: what [PhysicsBody] takes off to put an entity at that origin.
     */
    internal var massCenterX = FloatArray(initialCapacity)
    internal var massCenterY = FloatArray(initialCapacity)

    /** How far each body's shapes reach from its centre of mass: a circle round it holds them all. */
    internal var reach = FloatArray(initialCapacity)

    /** Each body's [Material], spread over four arrays. */
    internal var friction = FloatArray(initialCapacity)
    internal var staticFriction = FloatArray(initialCapacity)
    internal var restitution = FloatArray(initialCapacity)
    internal var rollingResistance = FloatArray(initialCapacity)

    /** Each body's own damping, per second, on top of the world's: see [setLinearDamping] and [setAngularDamping]. */
    private var linearDamping = FloatArray(initialCapacity)
    private var angularDamping = FloatArray(initialCapacity)

    // The cosine and sine of each body's angle, kept up to date whenever it turns, plus those from
    // the start of the substep so speculative contacts and friction need no trig calls.
    internal var cos = FloatArray(initialCapacity)
    internal var sin = FloatArray(initialCapacity)
    internal var prevCos = FloatArray(initialCapacity)
    internal var prevSin = FloatArray(initialCapacity)

    // Where a kinematic body has been told to be at the end of the step, if [hasTarget].
    private var targetX = FloatArray(initialCapacity)
    private var targetY = FloatArray(initialCapacity)
    private var targetAngle = FloatArray(initialCapacity)
    private var hasTarget = BooleanArray(initialCapacity)

    private var free = IntArray(8)
    private var freeCount = 0

    /** One past the highest slot ever handed out. */
    @PublishedApi
    internal var end: Int = 0

    /** Number of bodies alive. */
    public val size: Int get() = end - freeCount

    /**
     * Calls [action] with every body alive, disabled ones too, in slot order. [action] may remove the
     * body it is given, but must not add any.
     *
     * @sample samples.physics.RigidBodySamples.forEach
     */
    public inline fun forEach(action: (RigidBody) -> Unit) {
        for (b in 0 until end) if (isAliveAt(b)) action(handle(b))
    }

    /**
     * Adds a body of [kind] at ([x], [y]), turned by [angle] radians, at rest, and returns its handle.
     *
     * Its [mass] and its moment of [inertia] (how hard it is to turn, in mass times units squared) only
     * matter to a [BodyKind.DYNAMIC] body, or one [setKind] makes dynamic later. It has no shape, so
     * nothing touches it: most bodies are better made from shapes with [PhysicsWorld.rigidBody], which
     * works both out from their size.
     * Pass the arguments after [y] by name.
     *
     * @throws IllegalArgumentException if the position or angle is not finite, or [mass] or [inertia]
     * is not finite and more than 0.
     */
    public fun add(x: Float, y: Float, angle: Float = 0f, mass: Float = 1f, inertia: Float = 1f, kind: BodyKind = BodyKind.DYNAMIC): RigidBody =
        handle(addAt(x, y, angle, mass, inertia, kind))

    internal fun addAt(x: Float, y: Float, angle: Float, mass: Float, inertia: Float, kind: BodyKind): Int {
        require(x.isFinite() && y.isFinite() && angle.isFinite()) { "Body position ($x, $y) or angle $angle is not finite." }
        require(mass > 0f && mass.isFinite()) { "Body mass $mass is not finite and more than 0." }
        require(inertia > 0f && inertia.isFinite()) { "Body inertia $inertia is not finite and more than 0." }
        val b = if (freeCount > 0) free[--freeCount] else {
            if (end == this.x.size) grow()
            end++
        }
        this.x[b] = x
        this.y[b] = y
        this.angle[b] = angle
        prevX[b] = x
        prevY[b] = y
        prevAngle[b] = angle
        vx[b] = 0f
        vy[b] = 0f
        omega[b] = 0f
        this.kind[b] = kind.ordinal
        ownInvMass[b] = 1f / mass
        ownInvInertia[b] = 1f / inertia
        val moves = kind == BodyKind.DYNAMIC
        invMass[b] = if (moves) ownInvMass[b] else 0f
        invInertia[b] = if (moves) ownInvInertia[b] else 0f
        hasTarget[b] = false
        state[b] = ACTIVE
        asleep[b] = false
        stillFor[b] = 0f
        bullet[b] = false
        category[b] = CollisionLayers.DEFAULT.bits
        mask[b] = CollisionLayers.ALL.bits
        sensor[b] = false
        passesSolids[b] = false
        thickness[b] = 0f
        shapes[b] = NO_SHAPES
        massCenterX[b] = 0f
        massCenterY[b] = 0f
        reach[b] = 0f
        linearDamping[b] = 0f
        angularDamping[b] = 0f
        setMaterial(b, Material.DEFAULT)
        val c = kotlin.math.cos(angle)
        val s = kotlin.math.sin(angle)
        cos[b] = c
        sin[b] = s
        prevCos[b] = c
        prevSin[b] = s
        movedX[b] = 0f
        movedY[b] = 0f
        turned[b] = 0f
        return b
    }

    /**
     * Adds a body of [kind] made of [shapes] at [density], and returns its handle.
     *
     * The shapes' origin, the point (0, 0) they were made around, goes at ([x], [y]), turned by
     * [angle]; the body itself is at its centre of mass, where it balances and turns about. Mass and
     * inertia come from the shapes' areas and the [density]. Its [material] says how it grips and
     * bounces. Pass the arguments after [y] by name.
     *
     * @throws IllegalArgumentException if [shapes] is empty, [density] is not finite and more than 0,
     * or the position or angle is not finite.
     *
     * @sample samples.physics.RigidBodySamples.add
     */
    public fun add(
        shapes: List<Shape>,
        x: Float,
        y: Float,
        angle: Float = 0f,
        density: Float = DENSITY,
        material: Material = Material.DEFAULT,
        kind: BodyKind = BodyKind.DYNAMIC,
    ): RigidBody = handle(addAt(shapes, x, y, angle, density, material, kind))

    internal fun addAt(
        shapes: List<Shape>,
        x: Float,
        y: Float,
        angle: Float = 0f,
        density: Float = DENSITY,
        material: Material = Material.DEFAULT,
        kind: BodyKind = BodyKind.DYNAMIC,
    ): Int {
        require(shapes.isNotEmpty()) { "A body needs at least one shape." }
        require(density > 0f && density.isFinite()) { "Body density $density is not finite and more than 0." }
        val mass = MassProperties(shapes, density)
        val c = kotlin.math.cos(angle)
        val s = kotlin.math.sin(angle)
        val b = addAt(x + c * mass.centerX - s * mass.centerY, y + s * mass.centerX + c * mass.centerY, angle, mass.mass, mass.inertia, kind)
        val placed = Array(shapes.size) { shapes[it].moved(-mass.centerX, -mass.centerY) }
        this.shapes[b] = placed
        massCenterX[b] = mass.centerX
        massCenterY[b] = mass.centerY
        var far = 0f
        for (shape in placed) for (i in 0 until shape.vertexCount) {
            far = maxOf(far, sqrt(shape.vx[i] * shape.vx[i] + shape.vy[i] * shape.vy[i]) + shape.radius)
        }
        reach[b] = far
        thickness[b] = placed.minOf { it.thickness }
        setMaterial(b, material)
        return b
    }

    /**
     * Sets how [body] moves. A [Motion.BULLET] is not held to [PhysicsConfig.maxStep] a substep: it goes
     * as fast as it is thrown, and every substep it is swept from where it was to where it went and
     * stopped where it first meets a body or a solid, so nothing fast passes through a thin wall or
     * another body. It costs a few shape tests a substep for each bullet; use it for the few things that
     * need it.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.setMotion
     */
    public fun setMotion(body: RigidBody, motion: Motion) {
        setBullet(slotOf(body), motion == Motion.BULLET)
    }

    /**
     * Returns how [body] moves: see [setMotion].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun motionOf(body: RigidBody): Motion = if (bullet[slotOf(body)]) Motion.BULLET else Motion.NORMAL

    internal fun setBullet(b: Int, isBullet: Boolean) {
        if (bullet[b] == isBullet) return
        bullet[b] = isBullet
        if (state[b] != FREE) bulletCount += if (isBullet) 1 else -1
    }

    internal fun isBullet(b: Int): Boolean = bullet[b]

    /**
     * Puts [body] on [layers] and has it collide with what is on a layer of [mask] and holds a layer of
     * [body]'s in its own mask; see [PhysicsLayers]. The layers say nothing about the solids: see
     * [setSolidCollision]. It wakes, as what it rested on may no longer hold it.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.setLayers
     */
    public fun setLayers(body: RigidBody, layers: CollisionLayers, mask: CollisionLayers) {
        setFilter(slotOf(body), layers.bits, mask.bits)
    }

    /**
     * Returns the layers [body] is on: see [setLayers].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun layersOf(body: RigidBody): CollisionLayers = CollisionLayers(category[slotOf(body)])

    /**
     * Returns the layers [body] collides with: see [setLayers].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun maskOf(body: RigidBody): CollisionLayers = CollisionLayers(mask[slotOf(body)])

    internal fun setFilter(b: Int, category: Int, mask: Int) {
        this.category[b] = category
        this.mask[b] = mask
        if (category != CollisionLayers.DEFAULT.bits || mask != CollisionLayers.ALL.bits) anyFiltered = true
        if (isActive(b)) wake(b)
    }

    internal fun category(b: Int): Int = category[b]

    internal fun mask(b: Int): Int = mask[b]

    /**
     * Sets what [body] does to what it overlaps. A [ContactResponse.SENSE] body, a sensor, never pushes
     * or is pushed: it only notices what is in it, and [Events.sensorsEntered] and [Events.sensorsExited]
     * say what came and went. It notices rigid bodies, soft bodies and loose particles its layers let it
     * collide with, but not the solids or other sensors, and raycasts pass through it. It moves as its
     * kind says, so a dynamic sensor falls; most are static, or kinematic to carry them about.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.setResponse
     */
    public fun setResponse(body: RigidBody, response: ContactResponse) {
        setSensor(slotOf(body), response == ContactResponse.SENSE)
    }

    /**
     * Returns what [body] does to what it overlaps: see [setResponse].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun responseOf(body: RigidBody): ContactResponse = if (sensor[slotOf(body)]) ContactResponse.SENSE else ContactResponse.PUSH

    internal fun setSensor(b: Int, isSensor: Boolean) {
        sensor[b] = isSensor
        if (isActive(b)) wake(b)
    }

    internal fun isSensor(b: Int): Boolean = sensor[b]

    /**
     * Sets whether [body] is kept out of the solids, the [SolidGrid] and its moving solids. It is
     * [SolidCollision.COLLIDE] by default; a [SolidCollision.PASS] body falls through the level. A body
     * set back to [SolidCollision.COLLIDE] while a little way into a solid is pushed out; one sunk most
     * of the way in stays there. A change wakes it; setting the value it already has does nothing.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.setSolidCollision
     */
    public fun setSolidCollision(body: RigidBody, solidCollision: SolidCollision) {
        setPassesSolids(slotOf(body), solidCollision == SolidCollision.PASS)
    }

    /**
     * Returns whether [body] is kept out of the solids: see [setSolidCollision].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun solidCollisionOf(body: RigidBody): SolidCollision =
        if (passesSolids[slotOf(body)]) SolidCollision.PASS else SolidCollision.COLLIDE

    internal fun setPassesSolids(b: Int, passes: Boolean) {
        if (passesSolids[b] == passes) return
        passesSolids[b] = passes
        if (isActive(b)) wake(b)
    }

    /** Whether bodies [p] and [q] are let collide by their filters: see [Filter]. */
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun filtered(p: Int, q: Int): Boolean = anyFiltered && !PhysicsLayers.collides(category[p], mask[p], category[q], mask[q])

    /**
     * Makes [body] grip, bounce and roll like [material].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun setMaterial(body: RigidBody, material: Material) {
        setMaterial(slotOf(body), material)
    }

    internal fun setMaterial(b: Int, material: Material) {
        friction[b] = material.friction
        staticFriction[b] = material.staticFriction
        restitution[b] = material.restitution
        rollingResistance[b] = material.rollingResistance
    }

    /**
     * Sets [body]'s own damping of its velocity, per second, added to the world's
     * [PhysicsConfig.damping]: every substep of `h` seconds its velocity is multiplied by
     * `exp(-(worldDamping + damping) * h)`. Only a [BodyKind.DYNAMIC] body is damped. 3 takes about
     * 95% of its speed away in a second, in the air as on the ground. Every body starts at 0, which
     * leaves only the world's damping; the functions that create a body take none, so set it after
     * creating the body. Spin has its own: see [setAngularDamping].
     *
     * @throws IllegalArgumentException if [damping] is negative or not finite, or [body] was removed
     * or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.setLinearDamping
     */
    public fun setLinearDamping(body: RigidBody, damping: Float) {
        val b = slotOf(body)
        require(damping >= 0f && damping.isFinite()) { "Linear damping $damping is negative or not finite." }
        linearDamping[b] = damping
    }

    /**
     * Returns [body]'s own damping of its velocity, per second, added to the world's: see [setLinearDamping].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun linearDampingOf(body: RigidBody): Float = linearDamping[slotOf(body)]

    /**
     * Sets [body]'s own damping of its spin, per second, added to the world's [PhysicsConfig.damping]:
     * every substep of `h` seconds its angular velocity is multiplied by
     * `exp(-(worldDamping + damping) * h)`. Only a [BodyKind.DYNAMIC] body is damped. Every body starts at 0, which leaves only the world's
     * damping; the functions that create a body take none, so set it after creating the body. To slow a
     * ball rolling along the ground, give it a [Material.rollingResistance] instead, which works only
     * while it touches something.
     *
     * @throws IllegalArgumentException if [damping] is negative or not finite, or [body] was removed
     * or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.setAngularDamping
     */
    public fun setAngularDamping(body: RigidBody, damping: Float) {
        val b = slotOf(body)
        require(damping >= 0f && damping.isFinite()) { "Angular damping $damping is negative or not finite." }
        angularDamping[b] = damping
    }

    /**
     * Returns [body]'s own damping of its spin, per second, added to the world's: see [setAngularDamping].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun angularDampingOf(body: RigidBody): Float = angularDamping[slotOf(body)]

    /**
     * Returns the shapes [body] is made of, placed around its centre of mass: a point (sx, sy) of one is
     * in the world at [worldXOf] and [worldYOf] of it. A body made without shapes has none.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun shapesOf(body: RigidBody): List<Shape> = shapes[slotOf(body)]!!.asList()

    internal fun shapeCount(b: Int): Int = shapes[b]!!.size

    internal fun shape(b: Int, i: Int): Shape = shapes[b]!![i]

    /**
     * Returns where the point ([localX], [localY]) of [body], measured from its centre of mass in its own
     * frame, is in the world, across.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.worldXOf
     */
    public fun worldXOf(body: RigidBody, localX: Float, localY: Float): Float = worldX(slotOf(body), localX, localY)

    internal fun worldX(b: Int, localX: Float, localY: Float): Float = x[b] + cos[b] * localX - sin[b] * localY

    /**
     * Returns where the point ([localX], [localY]) of [body] is in the world, down: see [worldXOf].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun worldYOf(body: RigidBody, localX: Float, localY: Float): Float = worldY(slotOf(body), localX, localY)

    internal fun worldY(b: Int, localX: Float, localY: Float): Float = y[b] + sin[b] * localX + cos[b] * localY

    /**
     * Returns where the world point ([worldX], [worldY]) is on [body], across, measured from its centre of mass in its own frame.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun localXOf(body: RigidBody, worldX: Float, worldY: Float): Float = localX(slotOf(body), worldX, worldY)

    internal fun localX(b: Int, wx: Float, wy: Float): Float = cos[b] * (wx - x[b]) + sin[b] * (wy - y[b])

    /**
     * Returns where the world point ([worldX], [worldY]) is on [body], down: see [localXOf].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun localYOf(body: RigidBody, worldX: Float, worldY: Float): Float = localY(slotOf(body), worldX, worldY)

    internal fun localY(b: Int, wx: Float, wy: Float): Float = -sin[b] * (wx - x[b]) + cos[b] * (wy - y[b])

    /**
     * Returns `true` if the world point ([x], [y]) is inside one of [body]'s shapes.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.contains
     */
    public fun contains(body: RigidBody, x: Float, y: Float): Boolean = contains(slotOf(body), x, y)

    internal fun contains(b: Int, wx: Float, wy: Float): Boolean {
        val lx = localX(b, wx, wy)
        val ly = localY(b, wx, wy)
        for (shape in shapes[b]!!) if (shape.contains(lx, ly)) return true
        return false
    }

    /**
     * Removes [body] and every joint, attachment and grab that holds it, so that the body that takes its
     * slot, which may be handed out again, inherits none. What rested on it wakes and falls. From then
     * on [isAlive] returns `false` for [body], and the store rejects it.
     *
     * @throws IllegalArgumentException if [body] was already removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.remove
     */
    public fun remove(body: RigidBody) {
        remove(slotOf(body))
    }

    // What holds on to these bodies, and must let go of one that is removed: its slot is handed out
    // again, and the next body must not inherit what held this one.
    private val holders = ArrayList<RigidBodyHolder>(5)

    /** Makes [holder] let go of every body that is removed from now on. */
    internal fun register(holder: RigidBodyHolder) {
        holders.add(holder)
    }

    internal fun remove(b: Int) {
        if (!isAlive(b)) return
        for (i in 0 until holders.size) holders[i].letGo(b)
        // what rested on it wakes and falls: a body that sleeps did so with everything it touched, and
        // a static or kinematic one may hold up any sleeping body
        if (kind[b] == DYNAMIC) wake(b) else wakeAll()
        if (bullet[b]) {
            bullet[b] = false
            bulletCount--
        }
        state[b] = FREE
        generations.bump(b)
        invMass[b] = 0f
        invInertia[b] = 0f
        if (freeCount == free.size) free = free.copyOf(free.size * 2)
        free[freeCount++] = b
    }

    /**
     * Removes every body and every joint, attachment and grab that holds them. Slots start from 0 again;
     * every handle made before is rejected from then on.
     */
    public fun clear() {
        for (i in 0 until holders.size) holders[i].letGoAll()
        generations.bumpAll(end)
        state.fill(FREE, 0, end)
        asleep.fill(false, 0, end)
        invMass.fill(0f, 0, end)
        invInertia.fill(0f, 0, end)
        sleepingCount = 0
        bulletCount = 0
        anyFiltered = false
        end = 0
        freeCount = 0
    }

    /**
     * Returns `true` if [body] is still in the world: it was made by this world and has not been
     * removed. A handle kept after [remove] returns `false`, even once a new body has the slot.
     *
     * @sample samples.physics.RigidBodySamples.remove
     */
    public fun isAlive(body: RigidBody): Boolean = isCurrent(body.bits)

    /** Whether [bits] is the handle of a live body of this world, enabled or not. */
    internal fun isCurrent(bits: Long): Boolean = generations.isCurrent(bits, end) { state[it] != FREE }

    /** Whether slot [b] holds a body, enabled or not: one whose handle works. */
    internal fun isAlive(b: Int): Boolean = isAliveAt(b)

    /** Whether slot [b], in range, is a body in the world: alive and enabled. The solver sees no other. */
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun isActive(b: Int): Boolean = state[b] == ACTIVE

    /** Whether slot [b], in range, is a body that falls and is pushed: enabled and [DYNAMIC], asleep or not. */
    internal fun isDynamic(b: Int): Boolean = state[b] == ACTIVE && kind[b] == DYNAMIC

    /** Whether slot [b], in range, is a [DYNAMIC] body that is awake: the ones that move, and the ones that can fall asleep. */
    internal fun isAwakeDynamic(b: Int): Boolean = isDynamic(b) && !asleep[b]

    @PublishedApi
    internal fun isAliveAt(b: Int): Boolean = b in 0 until end && state[b] != FREE

    /**
     * Takes [body] out of the world until [enable] puts it back, keeping its handle. A disabled body
     * does not move, touches nothing, is found by no query or sensor and cannot be grabbed; its joints
     * and attachments hold nothing, and its touches end in the next step. It keeps its position, angle
     * and velocity, and a [PhysicsBody] linked to it stays where it is. What rested on it wakes and
     * falls. Disabling a disabled body does nothing.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.disable
     */
    public fun disable(body: RigidBody) {
        disable(slotOf(body))
    }

    internal fun disable(b: Int) {
        if (state[b] != ACTIVE) return
        // what rested on it wakes and falls, as when it is removed
        if (kind[b] == DYNAMIC) wake(b) else wakeAll()
        state[b] = DISABLED
        for (i in 0 until holders.size) holders[i].disabled(b)
    }

    /**
     * Puts [body], taken out by [disable], back in the world, awake: it carries on from where it was,
     * with the velocity it had. Enabling an enabled body does nothing.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.disable
     */
    public fun enable(body: RigidBody) {
        enable(slotOf(body))
    }

    internal fun enable(b: Int) {
        if (state[b] != DISABLED) return
        state[b] = ACTIVE
        stillFor[b] = 0f
        // a sleeping body is not woken by a still static or kinematic one, which may now be under it
        if (kind[b] != DYNAMIC) wakeAll()
        // a body joined to it may have fallen asleep alone, and the solver does not wake the ends of a joint
        for (i in 0 until holders.size) holders[i].enabled(b)
    }

    /**
     * Returns `true` if [body] is in the world, and `false` while [disable] has taken it out.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.disable
     */
    public fun isEnabled(body: RigidBody): Boolean = state[slotOf(body)] == ACTIVE

    /**
     * Returns whether [body] is dynamic, kinematic or static.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun kindOf(body: RigidBody): BodyKind = BodyKind.entries[kind[slotOf(body)]]

    /**
     * Makes [body] [kind], at rest: a [BodyKind.STATIC] or [BodyKind.KINEMATIC] body is held still where
     * it is until moved, and a body made [BodyKind.DYNAMIC] again gets back the mass and inertia it was
     * made with and falls from rest. Its shapes, material, layers and [Motion] stay as they were. What
     * it touches wakes. Setting the kind it already has does nothing.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.setKind
     */
    public fun setKind(body: RigidBody, kind: BodyKind) {
        setKind(slotOf(body), kind)
    }

    internal fun setKind(b: Int, kind: BodyKind) {
        val k = kind.ordinal
        if (this.kind[b] == k) return
        // what rested on it wakes: a dynamic body slept with everything it touched, and a static or
        // kinematic one may hold up any sleeping body
        if (isActive(b)) {
            if (this.kind[b] == DYNAMIC) wake(b) else wakeAll()
        }
        this.kind[b] = k
        val moves = k == DYNAMIC
        invMass[b] = if (moves) ownInvMass[b] else 0f
        invInertia[b] = if (moves) ownInvInertia[b] else 0f
        vx[b] = 0f
        vy[b] = 0f
        omega[b] = 0f
        hasTarget[b] = false
        stillFor[b] = 0f
        // it is still now: a previous pose from before would read as a move that no substep makes
        prevX[b] = x[b]
        prevY[b] = y[b]
        prevAngle[b] = angle[b]
        prevCos[b] = cos[b]
        prevSin[b] = sin[b]
    }

    internal fun kind(b: Int): BodyKind = BodyKind.entries[kind[b]]

    /**
     * Returns where [body]'s centre of mass is, across. It is not where the shapes' origin is when they
     * are off centre: see [originXOf].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun xOf(body: RigidBody): Float = x[slotOf(body)]

    internal fun x(b: Int): Float = x[b]

    /**
     * Returns where [body]'s centre of mass is, down. See [originYOf] for where its shapes' origin is.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun yOf(body: RigidBody): Float = y[slotOf(body)]

    internal fun y(b: Int): Float = y[b]

    /**
     * Returns how far [body] is turned, in radians, clockwise on screen. It is not wrapped: two turns is 4π.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun angleOf(body: RigidBody): Float = angle[slotOf(body)]

    internal fun angle(b: Int): Float = angle[b]

    /**
     * Returns where [body]'s shapes' origin is, across: the point (0, 0) its shapes were made around,
     * which is the point given to [PhysicsWorld.rigidBody], turned with the body. It is where a
     * [PhysicsBody] puts its entity, and differs from [xOf], the centre of mass, when the shapes are off centre.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.originXOf
     */
    public fun originXOf(body: RigidBody): Float = originX(slotOf(body))

    /**
     * Returns where [body]'s shapes' origin is, down: see [originXOf].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun originYOf(body: RigidBody): Float = originY(slotOf(body))

    /** Returns where body [b]'s shapes' origin is now, across: its centre of mass less its turned [massCenterX]. */
    internal fun originX(b: Int): Float = x[b] - (cos[b] * massCenterX[b] - sin[b] * massCenterY[b])

    /** Returns where body [b]'s shapes' origin is now, down: see [originX]. */
    internal fun originY(b: Int): Float = y[b] - (sin[b] * massCenterX[b] + cos[b] * massCenterY[b])

    /**
     * Returns how fast [body] moves across, in units per second.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun velocityXOf(body: RigidBody): Float = vx[slotOf(body)]

    internal fun velocityX(b: Int): Float = vx[b]

    /**
     * Returns how fast [body] moves down, in units per second.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun velocityYOf(body: RigidBody): Float = vy[slotOf(body)]

    internal fun velocityY(b: Int): Float = vy[b]

    /**
     * Returns how fast [body] turns, in radians per second, clockwise on screen.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun angularVelocityOf(body: RigidBody): Float = omega[slotOf(body)]

    internal fun angularVelocity(b: Int): Float = omega[b]

    /**
     * Returns `true` if [body] is asleep: it and everything it touched were still for
     * [PhysicsConfig.timeToSleep], so it is not moved or solved until something wakes it. See [wake].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun isAsleep(body: RigidBody): Boolean = asleep[slotOf(body)]

    internal fun isAsleep(b: Int): Boolean = asleep[b]

    /**
     * Wakes [body] and every body that fell asleep with it: its island, everything it touched or was
     * joined to. A body wakes by itself when an awake one hits it, when it is grabbed, given a velocity,
     * moved or joined, and when what holds it up is removed; call this when you change the world some
     * other way, such as removing a particle it rests on. Waking an awake body does nothing.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.wake
     */
    public fun wake(body: RigidBody) {
        wake(slotOf(body))
    }

    internal fun wake(b: Int) {
        if (!isAlive(b) || !asleep[b]) return
        val group = island[b]
        for (other in 0 until end) if (asleep[other] && island[other] == group) wakeOne(other)
    }

    /** Wakes every sleeping body. */
    public fun wakeAll() {
        if (sleepingCount == 0) return
        for (b in 0 until end) if (asleep[b]) wakeOne(b)
    }

    private fun wakeOne(b: Int) {
        asleep[b] = false
        sleepingCount--
        stillFor[b] = 0f
        invMass[b] = ownInvMass[b]
        invInertia[b] = ownInvInertia[b]
        prevX[b] = x[b]
        prevY[b] = y[b]
        prevAngle[b] = angle[b]
        prevCos[b] = cos[b]
        prevSin[b] = sin[b]
        movedX[b] = 0f
        movedY[b] = 0f
        turned[b] = 0f
        // Woken after this substep's bodies moved, it moves as they did: gravity, from rest. Without
        // that, it would sit out the substep's gravity while the solver still pushed it up against it,
        // and come out moving up: a box woken under a load jolts it.
        if (inSubstep) {
            vx[b] = substepGravityX * substepLength
            vy[b] = substepGravityY * substepLength
            x[b] += vx[b] * substepLength
            y[b] += vy[b] * substepLength
        }
    }

    // While a substep is being solved: how long it is, and its gravity, for a body woken in it.
    internal var inSubstep = false
    private var substepLength = 0f
    private var substepGravityX = 0f
    private var substepGravityY = 0f

    /**
     * Puts body [b] to sleep with the rest of [group], its island: it stops where it is, and the solver
     * sees nothing that can move it, so its contacts with other sleeping bodies and the solids aren't
     * even looked for.
     */
    internal fun sleep(b: Int, group: Int) {
        if (asleep[b]) return
        asleep[b] = true
        sleepingCount++
        island[b] = group
        vx[b] = 0f
        vy[b] = 0f
        omega[b] = 0f
        invMass[b] = 0f
        invInertia[b] = 0f
    }

    /** Whether body [b] can push a sleeping body awake: an awake dynamic body, or a kinematic one that moves. */
    internal fun isMoving(b: Int): Boolean = when (kind[b]) {
        DYNAMIC -> !asleep[b]
        KINEMATIC -> vx[b] != 0f || vy[b] != 0f || omega[b] != 0f
        else -> false
    }

    /**
     * Returns one over [body]'s mass: 0 for a body nothing moves, a static or kinematic one. A sleeping body keeps its own.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun inverseMassOf(body: RigidBody): Float = inverseMass(slotOf(body))

    internal fun inverseMass(b: Int): Float = if (asleep[b]) ownInvMass[b] else invMass[b]

    /**
     * Returns one over how hard [body] is to turn: 0 for a body nothing turns. A sleeping body keeps its own.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun inverseInertiaOf(body: RigidBody): Float = inverseInertia(slotOf(body))

    internal fun inverseInertia(b: Int): Float = if (asleep[b]) ownInvInertia[b] else invInertia[b]

    /**
     * Gives [body] a velocity of ([vx], [vy]) units per second, and wakes it. A static body stays still.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.setVelocity
     */
    public fun setVelocity(body: RigidBody, vx: Float, vy: Float) {
        setVelocity(slotOf(body), vx, vy)
    }

    internal fun setVelocity(b: Int, vx: Float, vy: Float) {
        if (kind[b] == STATIC) return
        wake(b)
        this.vx[b] = vx
        this.vy[b] = vy
    }

    /**
     * Sets how fast [body] turns, in radians per second, and wakes it. A static body stays still.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun setAngularVelocity(body: RigidBody, omega: Float) {
        setAngularVelocity(slotOf(body), omega)
    }

    internal fun setAngularVelocity(b: Int, omega: Float) {
        if (kind[b] == STATIC) return
        wake(b)
        this.omega[b] = omega
    }

    /**
     * Adds ([vx], [vy]) units per second to [body]'s velocity, and wakes it. A static body stays still;
     * a kinematic body takes it, as it does [setVelocity].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.addVelocity
     */
    public fun addVelocity(body: RigidBody, vx: Float, vy: Float) {
        addVelocity(slotOf(body), vx, vy)
    }

    internal fun addVelocity(b: Int, vx: Float, vy: Float) {
        if (kind[b] == STATIC) return
        wake(b)
        this.vx[b] += vx
        this.vy[b] += vy
    }

    /**
     * Strikes [body] with the impulse ([ix], [iy]), in mass times units per second, at the world point
     * ([x], [y]), and wakes it. The velocity changes by the impulse over the mass, and the spin by the
     * impulse's torque about the centre of mass over how hard the body is to turn, so a blow through the
     * centre of mass, which [x] and [y] default to, does not spin it. A static or kinematic body
     * ignores it, as nothing moves one; see [addVelocity] to change a kinematic body's velocity.
     *
     * Pass the arguments by name, as the two pairs are easy to swap.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.applyImpulse
     */
    public fun applyImpulse(body: RigidBody, ix: Float, iy: Float, x: Float = xOf(body), y: Float = yOf(body)) {
        applyImpulse(slotOf(body), ix, iy, x, y)
    }

    internal fun applyImpulse(b: Int, ix: Float, iy: Float, x: Float, y: Float) {
        if (kind[b] != DYNAMIC) return
        // A sleeping body parks its inverse mass at 0, which kick would read, so wake it first.
        wake(b)
        kick(b, ix, iy, x - this.x[b], y - this.y[b])
    }

    /**
     * Strikes [body] with a twist of [impulse], in inertia times radians per second, clockwise on
     * screen when positive, and wakes it. A static or kinematic body ignores it.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.applyAngularImpulse
     */
    public fun applyAngularImpulse(body: RigidBody, impulse: Float) {
        applyAngularImpulse(slotOf(body), impulse)
    }

    internal fun applyAngularImpulse(b: Int, impulse: Float) {
        if (kind[b] != DYNAMIC) return
        wake(b)
        omega[b] += impulse * invInertia[b]
    }

    /**
     * Puts [body] at ([x], [y]), turned by [angle], keeping its velocity: a teleport, not a move. What
     * rested on a moved static or kinematic body wakes.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun moveTo(body: RigidBody, x: Float, y: Float, angle: Float = angleOf(body)) {
        moveTo(slotOf(body), x, y, angle)
    }

    internal fun moveTo(b: Int, x: Float, y: Float, angle: Float = this.angle[b]) {
        // what rested on a moved static or kinematic body has nothing under it now
        if (isActive(b)) {
            if (kind[b] == DYNAMIC) wake(b) else wakeAll()
        }
        this.x[b] = x
        this.y[b] = y
        this.angle[b] = angle
        val c = kotlin.math.cos(angle)
        val s = kotlin.math.sin(angle)
        cos[b] = c
        sin[b] = s
        prevX[b] = x
        prevY[b] = y
        prevAngle[b] = angle
        prevCos[b] = c
        prevSin[b] = s
    }

    /**
     * Tells kinematic [body] to be at ([x], [y]), turned by [angle], at the end of the next step. It gets
     * there at a steady velocity, which it pushes things with, and keeps that velocity after unless told
     * again. Call it every step to have it follow a path exactly.
     *
     * @throws IllegalArgumentException if [body] is not [BodyKind.KINEMATIC].
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.RigidBodySamples.moveKinematic
     */
    public fun moveKinematic(body: RigidBody, x: Float, y: Float, angle: Float = angleOf(body)) {
        moveKinematic(slotOf(body), x, y, angle)
    }

    internal fun moveKinematic(b: Int, x: Float, y: Float, angle: Float = this.angle[b]) {
        require(kind[b] == KINEMATIC) { "Body ${handle(b)} is ${kind(b)}, and only a kinematic body moves where it is told." }
        targetX[b] = x
        targetY[b] = y
        targetAngle[b] = angle
        hasTarget[b] = true
    }

    /**
     * Returns how fast the world point ([x], [y]) of [body] moves across, in units per second: the body's
     * own velocity plus what its turning adds there.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun pointVelocityXOf(body: RigidBody, x: Float, y: Float): Float = pointVelocityX(slotOf(body), x, y)

    // Both take the whole point, as the public functions do; each reads only the coordinate it needs.
    @Suppress("UnusedParameter")
    internal fun pointVelocityX(b: Int, px: Float, py: Float): Float = vx[b] - omega[b] * (py - y[b])

    /**
     * Returns how fast the world point ([x], [y]) of [body] moves down: see [pointVelocityXOf].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun pointVelocityYOf(body: RigidBody, x: Float, y: Float): Float = pointVelocityY(slotOf(body), x, y)

    @Suppress("UnusedParameter")
    internal fun pointVelocityY(b: Int, px: Float, py: Float): Float = vy[b] + omega[b] * (px - x[b])

    /**
     * Starts a step of [dt] seconds: every kinematic body told where to go is given the velocity that
     * gets it there.
     */
    internal fun beginStep(dt: Float) {
        for (b in 0 until end) {
            if (!hasTarget[b]) continue
            hasTarget[b] = false
            // a disabled body is not moved, and goes nowhere it was told while disabled
            if (state[b] != ACTIVE) continue
            vx[b] = (targetX[b] - x[b]) / dt
            vy[b] = (targetY[b] - y[b]) / dt
            omega[b] = (targetAngle[b] - angle[b]) / dt
        }
    }

    /**
     * Moves every body that moves on by a substep of [h] seconds: a dynamic one gains gravity ([gx],
     * [gy]) and loses a little to damping, the world's [keep] times its own, and none moves further
     * than [maxStep]. A body with no damping of its own costs no call to `exp`.
     */
    internal fun integrate(h: Float, keep: Float, gx: Float, gy: Float, maxStep: Float) {
        inSubstep = true
        substepLength = h
        substepGravityX = gx
        substepGravityY = gy
        val gxH = gx * h
        val gyH = gy * h
        val maxSpeed = maxStep / h
        val maxSpeedSq = maxSpeed * maxSpeed
        for (b in 0 until end) {
            if (state[b] != ACTIVE || asleep[b]) continue
            val k = kind[b]
            if (k == STATIC) continue
            prevX[b] = x[b]
            prevY[b] = y[b]
            prevAngle[b] = angle[b]
            prevCos[b] = cos[b]
            prevSin[b] = sin[b]
            if (k == DYNAMIC) {
                val ownLinear = linearDamping[b]
                val linearKeep = if (ownLinear == 0f) keep else keep * exp(-ownLinear * h)
                val ownAngular = angularDamping[b]
                val angularKeep = if (ownAngular == 0f) keep else keep * exp(-ownAngular * h)
                var bx = (vx[b] + gxH) * linearKeep
                var by = (vy[b] + gyH) * linearKeep
                omega[b] *= angularKeep
                val speedSq = bx * bx + by * by
                if (speedSq > maxSpeedSq && !bullet[b]) {
                    val scale = maxSpeed / sqrt(speedSq)
                    bx *= scale
                    by *= scale
                }
                vx[b] = bx
                vy[b] = by
            }
            x[b] += vx[b] * h
            y[b] += vy[b] * h
            val dAngle = omega[b] * h
            if (dAngle != 0f || turned[b] != 0f) {
                val a = angle[b] + dAngle
                angle[b] = a
                cos[b] = kotlin.math.cos(a)
                sin[b] = kotlin.math.sin(a)
            }
            movedX[b] = 0f
            movedY[b] = 0f
            turned[b] = 0f
        }
    }

    /**
     * Ends a substep of [h] seconds: each dynamic body's velocity becomes how far it really moved over
     * [h]. That's the velocity it moved by plus what the solver added to the move, which is the same
     * as `(x - prevX) / h` but doesn't lose the velocity's low digits to a far-off position.
     */
    internal fun updateVelocities(h: Float) {
        for (b in 0 until end) {
            if (state[b] != ACTIVE || invMass[b] == 0f) continue
            vx[b] += movedX[b] / h
            vy[b] += movedY[b] / h
            omega[b] += turned[b] / h
        }
    }

    /**
     * Moves body [b] as if pushed by ([px], [py]) at the point ([rx], [ry]) from its centre: along by
     * the push over its mass, and turned by the push's torque over its inertia. A positional impulse,
     * the solver's one way of moving a body.
     */
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun shove(b: Int, px: Float, py: Float, rx: Float, ry: Float) {
        shoveWithTorque(b, px, py, rx * py - ry * px)
    }

    /**
     * Moves body [b] by positional impulse ([px], [py]) and angular impulse [torque], updating
     * `(cos, sin)` with a 3rd-order Taylor step for small turns (sub-ULP accurate for `|turn| < 0.02`).
     */
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun shoveWithTorque(b: Int, px: Float, py: Float, torque: Float) {
        val w = invMass[b]
        if (w == 0f) return
        val dx = px * w
        val dy = py * w
        val turn = torque * invInertia[b]
        x[b] += dx
        y[b] += dy
        if (turn != 0f) {
            val a = angle[b] + turn
            angle[b] = a
            if (abs(turn) < SMALL_TURN) {
                val t2 = turn * turn
                val dc = 1f - 0.5f * t2
                val ds = turn * (1f - t2 * INV_SIX)
                val c = cos[b]
                val s = sin[b]
                cos[b] = c * dc - s * ds
                sin[b] = s * dc + c * ds
            } else {
                cos[b] = kotlin.math.cos(a)
                sin[b] = kotlin.math.sin(a)
            }
        }
        movedX[b] += dx
        movedY[b] += dy
        turned[b] += turn
    }

    /**
     * Turns body [b] as if twisted by the angular push [amount]: by the amount over its inertia. The
     * solver's way of turning a body without moving it, for a joint's angle.
     */
    internal fun twist(b: Int, amount: Float) {
        val turn = amount * invInertia[b]
        if (turn == 0f) return
        angle[b] += turn
        cos[b] = kotlin.math.cos(angle[b])
        sin[b] = kotlin.math.sin(angle[b])
        turned[b] += turn
    }

    /**
     * Changes body [b]'s velocity as if struck by the impulse ([ix], [iy]) at the point ([rx], [ry]) from
     * its centre: along by the impulse over its mass, and its spin by the impulse's torque over its
     * inertia. The velocity pass's one way of changing a body's speed.
     */
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun kick(b: Int, ix: Float, iy: Float, rx: Float, ry: Float) {
        val w = invMass[b]
        if (w == 0f) return
        vx[b] += ix * w
        vy[b] += iy * w
        omega[b] += (rx * iy - ry * ix) * invInertia[b]
    }

    /**
     * How hard body [b] is to move at ([rx], [ry]) from its centre along the unit ([nx], [ny]): its
     * inverse mass plus what turning adds. A push there moves the point by the push times this.
     */
    @Suppress("NOTHING_TO_INLINE")
    internal inline fun inverseMassAt(b: Int, rx: Float, ry: Float, nx: Float, ny: Float): Float {
        val turn = rx * ny - ry * nx
        return invMass[b] + turn * turn * invInertia[b]
    }

    private fun grow() {
        val size = x.size * 2
        x = x.copyOf(size)
        y = y.copyOf(size)
        angle = angle.copyOf(size)
        prevX = prevX.copyOf(size)
        prevY = prevY.copyOf(size)
        prevAngle = prevAngle.copyOf(size)
        vx = vx.copyOf(size)
        vy = vy.copyOf(size)
        omega = omega.copyOf(size)
        invMass = invMass.copyOf(size)
        movedX = movedX.copyOf(size)
        movedY = movedY.copyOf(size)
        turned = turned.copyOf(size)
        invInertia = invInertia.copyOf(size)
        kind = kind.copyOf(size)
        state = state.copyOf(size)
        asleep = asleep.copyOf(size)
        bullet = bullet.copyOf(size)
        category = category.copyOf(size)
        mask = mask.copyOf(size)
        sensor = sensor.copyOf(size)
        passesSolids = passesSolids.copyOf(size)
        thickness = thickness.copyOf(size)
        stillFor = stillFor.copyOf(size)
        island = island.copyOf(size)
        ownInvMass = ownInvMass.copyOf(size)
        ownInvInertia = ownInvInertia.copyOf(size)
        targetX = targetX.copyOf(size)
        targetY = targetY.copyOf(size)
        targetAngle = targetAngle.copyOf(size)
        hasTarget = hasTarget.copyOf(size)
        shapes = shapes.copyOf(size)
        massCenterX = massCenterX.copyOf(size)
        massCenterY = massCenterY.copyOf(size)
        reach = reach.copyOf(size)
        friction = friction.copyOf(size)
        staticFriction = staticFriction.copyOf(size)
        restitution = restitution.copyOf(size)
        rollingResistance = rollingResistance.copyOf(size)
        linearDamping = linearDamping.copyOf(size)
        angularDamping = angularDamping.copyOf(size)
        cos = cos.copyOf(size)
        sin = sin.copyOf(size)
        prevCos = prevCos.copyOf(size)
        prevSin = prevSin.copyOf(size)
    }

    override fun toString(): String = "RigidBodies(size=$size, asleep=$sleepingCount)"

    /** Holds the density bodies are made at unless told otherwise. */
    public companion object {
        /**
         * How heavy a body's shapes are per unit squared, unless told otherwise: a 32-unit crate weighs
         * about 50, as much as a blob.
         */
        public const val DENSITY: Float = 0.05f

        private val NO_SHAPES = emptyArray<Shape>()

        // BodyKind's ordinals, as constants for the hot loops.
        internal const val STATIC = 0
        internal const val DYNAMIC = 1
        internal const val KINEMATIC = 2

        // What a slot holds: see [state].
        internal const val FREE: Byte = 0
        internal const val ACTIVE: Byte = 1
        internal const val DISABLED: Byte = 2

        private const val SMALL_TURN = 0.02f
        private const val INV_SIX = 1f / 6f
    }
}

/** Returns the handle of the body in slot [b] now. */
@PublishedApi
internal fun RigidBodies.handle(b: Int): RigidBody = RigidBody(generations.bits(b))

/**
 * Returns [body]'s slot, after checking that it is a body of this world that has not been removed:
 * the check every public call that takes a body makes, one array read and a compare.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
@Suppress("NOTHING_TO_INLINE")
internal inline fun RigidBodies.slotOf(body: RigidBody): Int {
    require(isCurrent(body.bits)) { generations.problem(body, body.bits) }
    return body.index
}


/** Something that holds on to rigid bodies: joints, attachments, the hand, events, contacts. */
internal interface RigidBodyHolder {
    /** Lets go of everything that holds rigid body [b], which is being removed. */
    fun letGo(b: Int)

    /** Lets go of every rigid body, because the store is being cleared. */
    fun letGoAll()

    /** Lets go of body [b], which is being disabled but keeps its handle. */
    fun disabled(b: Int) {}

    /** Wakes what must wake now that body [b] is enabled again. */
    fun enabled(b: Int) {}
}
