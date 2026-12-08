package klyph.physics

/**
 * What happened in the last [PhysicsWorld.step].
 *
 * **Touches.** [contactsBegun] and [contactsEnded] list the things that started and stopped
 * touching: rigid bodies, soft bodies and the solids, in any pair. Loose particles get none, as sand
 * would flood them: they have the readouts below. A touch begins in the step two things first push on
 * each other, or come within [TOUCH_SLOP], and ends in the first step they don't, so each comes once,
 * however many substeps and points it has. Which of the two is [Touch.a] is not specified: use
 * [otherThan] to get the other side of a touch. Two bodies asleep against each other stay touching, and a
 * body that's removed or disabled ends its touches in the next step.
 *
 * **Sensors.** [sensorsEntered] and [sensorsExited] list what came into and went out of a sensor (see
 * [RigidBodies.setResponse]): rigid bodies, soft bodies and loose particles. The sensor is always [Touch.a].
 *
 * **Joints.** [brokenJointCount] and [brokenJointAt] list the joints that broke.
 *
 * Every touch and joint carries the handles the game holds: a body removed since the step before
 * ends its touches under its own handle, and a new body in its slot begins its own.
 *
 * **Particles on floors.** Which particles stood on a floor, and the [Solid.tags] of those floors. It
 * keeps this step and the one before apart, because "can I jump?" asks about before you left the
 * ground. A floor is any solid that pushed the particle up: a surface flatter than 60 degrees. Walls
 * and ceilings push too, but aren't floors and report no tags. The functions that take a [Particle]
 * throw [IllegalArgumentException] when it was removed or belongs to another world.
 *
 * [toString] gives how many touches of each kind the last step reported, for example
 * `Events(contactsBegun=2, contactsEnded=0, sensorsEntered=1, sensorsExited=0, brokenJoints=0)`.
 *
 * @sample samples.physics.EventSamples.contactsBegun
 */
public class Events internal constructor(
    private val particles: Particles,
    private val bodies: RigidBodies = RigidBodies(),
    private val softBodies: SoftBodies? = null,
) {
    /** Things that started touching in the last step. */
    public val contactsBegun: Touches = Touches()

    /** Things that stopped touching in the last step. */
    public val contactsEnded: Touches = Touches()

    /** Things that came into a sensor in the last step: the sensor is each one's [Touch.a]. */
    public val sensorsEntered: Touches = Touches()

    /** Things that left a sensor, or were removed while in it, in the last step. */
    public val sensorsExited: Touches = Touches()

    // the handles of the joints that broke, as the game holds them
    private var broken = LongArray(4)

    /** Number of joints that broke in the last step. */
    public var brokenJointCount: Int = 0
        private set

    /**
     * Returns the joint at [index] of those that broke in the last step. It has been removed, so
     * [Joints.isAlive] returns `false` for it, and it is equal to the handle the joint was made with.
     *
     * @throws IndexOutOfBoundsException if [index] is not in `0 until brokenJointCount`.
     *
     * @sample samples.physics.EventSamples.brokenJointAt
     */
    public fun brokenJointAt(index: Int): Joint {
        if (index !in 0 until brokenJointCount) {
            throw IndexOutOfBoundsException("Index $index is out of bounds for size $brokenJointCount.")
        }
        return Joint(broken[index])
    }

    // Whether particles' touches are written down now: only in a substep's last pass, as once a
    // substep is enough to know, and the solver makes many. True outside a step, so a module driven
    // by hand records.
    private var recording = true

    /** Starts a pass of a substep: touches are written down in the [last] one only. */
    internal fun beginPass(last: Boolean) {
        recording = last
        // a touch seen again in a later pass or substep is not one of the points it began with
        lastTouch = -1L
        isLastNew = false
    }

    /**
     * Whether a touch of the soft body [owner] (a particle's [Particles.owner], negative for none) is
     * to be written down now. A module asks this before it looks for touches that are not pushes.
     */
    internal fun records(owner: Int): Boolean = owner >= 0 && recording

    /**
     * How much further than its radius a particle of [owner] looks for what it touches: [TOUCH_SLOP]
     * where [records], 0 elsewhere.
     */
    internal fun touchReach(owner: Int): Float = if (records(owner)) TOUCH_SLOP else 0f

    // the number of the step in progress, or of the last one: what a body's stamp is compared with
    private var step = 0

    // the number of the last step each rigid body's slot touched anything in, -1 for never; grown as
    // bodies touch, so a slot past its end has never touched
    private var touchedAt = IntArray(0)

    // what touches, and what's in each sensor, this step and the step before
    private var touching = TouchPairs()
    private var touchedBefore = TouchPairs()
    private var sensing = TouchPairs()
    private var sensedBefore = TouchPairs()

    // touches and sensor overlaps ended because one of their sides was removed before the next step,
    // as pairs of sides made while the removed thing still had its handle
    private val removed = TouchPairs()
    private var removedTouches = LongArray(8)
    private var removedTouchCount = 0
    private var removedSensing = LongArray(8)
    private var removedSensingCount = 0

    init {
        particles.register(
            object : ParticleHolder {
                override fun letGo(p: Int) = letGo(TouchKind.PARTICLE, p)

                override fun letGoAll() = letGoAll(TouchKind.PARTICLE)
            },
        )
        bodies.register(
            object : RigidBodyHolder {
                override fun letGo(b: Int) {
                    letGo(TouchKind.RIGID_BODY, b)
                    // a body that takes the slot next has touched nothing yet
                    if (b < touchedAt.size) touchedAt[b] = -1
                }

                override fun letGoAll() {
                    letGoAll(TouchKind.RIGID_BODY)
                    touchedAt.fill(-1)
                }
            },
        )
    }

    /**
     * Drops active touches and sensor overlaps of [kind] [index] when it is removed, remembering them
     * so the next step still reports them as ended while a newcomer reusing the slot begins fresh.
     */
    internal fun letGo(kind: TouchKind, index: Int) {
        touching.removeInvolving(kind.ordinal, index, removed)
        for (i in 0 until removed.count) removedTouches = addPair(removedTouches, removedTouchCount++, removed.key(i))
        removed.clear()
        sensing.removeInvolving(kind.ordinal, index, removed)
        for (i in 0 until removed.count) removedSensing = addPair(removedSensing, removedSensingCount++, removed.key(i))
        removed.clear()
        lastTouch = -1L
    }

    /**
     * Writes the two sides of touch [key], with the handles of what is in their slots now, as pair
     * [n] of [pairs], and returns [pairs], grown if it had to.
     */
    private fun addPair(pairs: LongArray, n: Int, key: Long): LongArray {
        val into = if (2 * n + 2 > pairs.size) pairs.copyOf(pairs.size * 2) else pairs
        into[2 * n] = sideA(key).packed
        into[2 * n + 1] = sideB(key).packed
        return into
    }

    /** Returns the first side of touch [key] with the handle of what is in its slot now. */
    private fun sideA(key: Long): TouchSide = side(TouchPairs.kindA(key), TouchPairs.a(key))

    /** Returns the second side of touch [key] with the handle of what is in its slot now. */
    private fun sideB(key: Long): TouchSide = side(TouchPairs.kindB(key), TouchPairs.b(key))

    private fun side(kind: Int, slot: Int): TouchSide = when (kind) {
        RIGID_BODY -> TouchSide.of(TouchKind.RIGID_BODY, bodies.generations.bits(slot))
        SOFT_BODY -> TouchSide.of(TouchKind.SOFT_BODY, softBodies?.slots?.bits(slot) ?: slot.toLong())
        PARTICLE -> TouchSide.of(TouchKind.PARTICLE, particles.generations.bits(slot))
        else -> TouchSide.SOLIDS
    }

    /** Adds touch [key] to [touches], with the handles of what is in its slots now. */
    private fun publish(touches: Touches, key: Long, speed: Float = 0f) {
        touches.add(sideA(key), sideB(key), speed)
    }

    /** Drops every touch and sensor overlap of [kind] when its whole store is cleared. */
    internal fun letGoAll(kind: TouchKind) {
        val k = kind.ordinal
        touching.removeInvolving(k, -1)
        touchedBefore.removeInvolving(k, -1)
        sensing.removeInvolving(k, -1)
        sensedBefore.removeInvolving(k, -1)
        removedTouchCount = dropKind(removedTouches, removedTouchCount, kind)
        removedSensingCount = dropKind(removedSensing, removedSensingCount, kind)
        lastTouch = -1L
    }

    /** Drops the pairs of [pairs], [count] of them, with a side of [kind], and returns how many are left. */
    private fun dropKind(pairs: LongArray, count: Int, kind: TouchKind): Int {
        var kept = 0
        for (i in 0 until count) {
            val a = TouchSide(pairs[2 * i])
            val b = TouchSide(pairs[2 * i + 1])
            if (a.kind == kind || b.kind == kind) continue
            pairs[2 * kept] = a.packed
            pairs[2 * kept + 1] = b.packed
            kept++
        }
        return kept
    }

    /**
     * Returns `true` if [particle] stood on a floor at any time during the last step.
     *
     * @throws IllegalArgumentException if [particle] was removed or belongs to another world.
     *
     * @sample samples.physics.EventSamples.isOnFloor
     */
    public fun isOnFloor(particle: Particle): Boolean = particles.contact[particles.slotOf(particle)] and NOW != 0

    /**
     * Returns `true` if [particle] stood on a floor during the step before the last, for coyote time.
     *
     * @throws IllegalArgumentException if [particle] was removed or belongs to another world.
     */
    public fun wasOnFloor(particle: Particle): Boolean = particles.contact[particles.slotOf(particle)] and BEFORE != 0

    /**
     * Returns the tags of every floor [particle] stood on during the last step, together; [SolidTags.NONE] for none.
     *
     * @throws IllegalArgumentException if [particle] was removed or belongs to another world.
     */
    public fun floorTagsOf(particle: Particle): SolidTags = SolidTags(particles.floorTag[particles.slotOf(particle)])

    /**
     * Returns `true` if [particle] was pushed out of anything during the last step: a solid, a body or
     * another particle, floor or not.
     *
     * @throws IllegalArgumentException if [particle] was removed or belongs to another world.
     */
    public fun isTouching(particle: Particle): Boolean = particles.contact[particles.slotOf(particle)] and TOUCHING != 0

    /**
     * Returns `true` if [body] touched anything during the last step: it pushed against another body,
     * a soft body or the solids, or came within the touch slop of one. Sensors do not count, and a
     * body asleep against something still touches it.
     *
     * Unlike [contactsBegun], this is a state, so it answers "is the ball on the ground?" in any
     * step, not only the one where it landed.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.EventSamples.isTouching
     */
    public fun isTouching(body: RigidBody): Boolean {
        val b = bodies.slotOf(body)
        return b < touchedAt.size && touchedAt[b] == step
    }

    /**
     * Returns the unit normal of [particle]'s last contact, across, pointing away from what it
     * touched: (0, -1) on a flat floor. It means something only while [isTouching].
     *
     * @throws IllegalArgumentException if [particle] was removed or belongs to another world.
     */
    public fun contactNormalXOf(particle: Particle): Float = particles.contactNx[particles.slotOf(particle)]

    /**
     * Returns the unit normal of [particle]'s last contact, down: see [contactNormalXOf].
     *
     * @throws IllegalArgumentException if [particle] was removed or belongs to another world.
     */
    public fun contactNormalYOf(particle: Particle): Float = particles.contactNy[particles.slotOf(particle)]

    /**
     * Returns the particle [particle] last touched, or the first particle of the edge it touched, or
     * `null` when it last touched a solid or a rigid body.
     *
     * @throws IllegalArgumentException if [particle] was removed or belongs to another world.
     */
    public fun touchedParticleOrNull(particle: Particle): Particle? {
        val slot = particles.slotOf(particle)
        if (!particles.contactBitsResolved) particles.resolveContactBits()
        val bits = particles.contactABits[slot]
        return if (bits < 0L) null else Particle(bits)
    }

    override fun toString(): String =
        "Events(contactsBegun=${contactsBegun.size}, contactsEnded=${contactsEnded.size}, sensorsEntered=${sensorsEntered.size}, " +
            "sensorsExited=${sensorsExited.size}, brokenJoints=$brokenJointCount)"

    /** Starts a step: this step's touches become the last step's, and nothing has been touched yet. */
    // The engine's own ways in, by slot.
    internal fun isOnFloor(p: Int): Boolean = particles.contact[p] and NOW != 0

    internal fun wasOnFloor(p: Int): Boolean = particles.contact[p] and BEFORE != 0

    internal fun floorTags(p: Int): Int = particles.floorTag[p]

    internal fun isTouching(p: Int): Boolean = particles.contact[p] and TOUCHING != 0

    internal fun contactNormalX(p: Int): Float = particles.contactNx[p]

    internal fun contactNormalY(p: Int): Float = particles.contactNy[p]

    internal fun beginStep() {
        step++
        var t = touchedBefore
        touchedBefore = touching
        touching = t
        touching.clear()
        lastTouch = -1L
        t = sensedBefore
        sensedBefore = sensing
        sensing = t
        sensing.clear()
        contactsBegun.clear()
        contactsEnded.clear()
        sensorsEntered.clear()
        sensorsExited.clear()
        brokenJointCount = 0
        val contact = particles.contact
        val floorTag = particles.floorTag
        for (p in 0 until particles.end) {
            contact[p] = if (contact[p] and NOW != 0) BEFORE else 0
            floorTag[p] = 0
        }
    }

    /**
     * Ends a step: what touches now and didn't before has begun, and what touched before and doesn't
     * now has ended. A touch held by a sleeping body is still there: sleeping, it's not looked at.
     */
    internal fun endStep() {
        particles.resolveContactBits()
        for (i in 0 until touchedBefore.count) {
            val key = touchedBefore.key(i)
            if (!touching.contains(key)) {
                if (isFrozen(key)) {
                    touching.add(key)
                    stamp(key)
                } else {
                    publish(contactsEnded, key)
                }
            }
        }
        for (i in 0 until touching.count) {
            if (!touchedBefore.contains(touching.key(i))) publish(contactsBegun, touching.key(i), touching.speed(i))
        }
        for (i in 0 until removedTouchCount) contactsEnded.add(TouchSide(removedTouches[2 * i]), TouchSide(removedTouches[2 * i + 1]))
        removedTouchCount = 0
        for (i in 0 until sensing.count) if (!sensedBefore.contains(sensing.key(i))) publish(sensorsEntered, sensing.key(i))
        for (i in 0 until sensedBefore.count) if (!sensing.contains(sensedBefore.key(i))) publish(sensorsExited, sensedBefore.key(i))
        for (i in 0 until removedSensingCount) sensorsExited.add(TouchSide(removedSensing[2 * i]), TouchSide(removedSensing[2 * i + 1]))
        removedSensingCount = 0
    }

    /**
     * Whether a touch can't have changed because nothing in it moves: each side is asleep, static or
     * the solids, and one at least asleep, as two still things never touch by themselves.
     */
    private fun isFrozen(key: Long): Boolean {
        var asleep = false
        for (side in 0..1) {
            val kind = if (side == 0) TouchPairs.kindA(key) else TouchPairs.kindB(key)
            if (kind == TouchKind.SOLIDS.ordinal) continue
            if (kind != TouchKind.RIGID_BODY.ordinal) return false
            val b = if (side == 0) TouchPairs.a(key) else TouchPairs.b(key)
            if (!bodies.isAliveAt(b) || !bodies.isActive(b)) return false
            if (bodies.asleep[b]) asleep = true else if (bodies.kind[b] != RigidBodies.STATIC) return false
        }
        return asleep
    }

    /**
     * Records that [kindA] [a] and [kindB] [b] pushed on each other this step, closing at [speed]
     * (0 when it is not measured). A touch keeps the fastest of the points recorded with it the first
     * time it is seen in a step.
     */
    internal fun touch(kindA: TouchKind, a: Int, kindB: TouchKind, b: Int, speed: Float = 0f) {
        // the level has no handle: its side is kept as 0, as [TouchSide.SOLIDS] is
        val key = TouchPairs.ordered(kindA.ordinal, if (kindA == TouchKind.SOLIDS) 0 else a, kindB.ordinal, if (kindB == TouchKind.SOLIDS) 0 else b)
        // a soft body's particles come one after another, each against the same thing: one will do
        if (key == lastTouch) {
            // the other points of a touch just begun: the fastest of them is how fast it began
            if (isLastNew) touching.raise(touching.count - 1, speed)
            return
        }
        lastTouch = key
        // a touch already there this step has its speed and has stamped its bodies
        isLastNew = touching.add(key, speed)
        if (isLastNew) stamp(key)
    }

    /** Marks the rigid bodies of touch [key] as touching in this step. */
    private fun stamp(key: Long) {
        if (TouchPairs.kindA(key) == RIGID_BODY) stampBody(TouchPairs.a(key))
        if (TouchPairs.kindB(key) == RIGID_BODY) stampBody(TouchPairs.b(key))
    }

    private fun stampBody(b: Int) {
        if (b >= touchedAt.size) {
            val old = touchedAt.size
            touchedAt = touchedAt.copyOf(maxOf(b + 1, 2 * old, 16))
            touchedAt.fill(-1, old)
        }
        touchedAt[b] = step
    }

    private var lastTouch = -1L
    private var isLastNew = false

    /** Records that [kind] [other] is in [sensor] this step. */
    internal fun sense(sensor: Int, kind: TouchKind, other: Int) {
        sensing.add(TouchPairs.key(TouchKind.RIGID_BODY.ordinal, sensor, kind.ordinal, other))
    }

    /** Records that the joint whose handle has [bits] broke. */
    internal fun jointBroke(bits: Long) {
        if (brokenJointCount == broken.size) broken = broken.copyOf(brokenJointCount * 2)
        broken[brokenJointCount++] = bits
    }

    /** Records that a floor carrying [tag] pushed particle [p]. */
    internal fun recordFloor(p: Int, tag: Int) {
        particles.contact[p] = particles.contact[p] or NOW
        particles.floorTag[p] = particles.floorTag[p] or tag
    }

    internal companion object {
        /**
         * Two things this close count as touching, pushing or not: things resting side by side are
         * pushed on now and then, and would touch and stop touching every few steps.
         */
        const val TOUCH_SLOP = 0.25f

        const val NOW = 1
        const val BEFORE = 2
        const val TOUCHING = 4

        // TouchKind's ordinals, as constants for [side]
        private const val RIGID_BODY = 0
        private const val SOFT_BODY = 1
        private const val PARTICLE = 2
    }
}
