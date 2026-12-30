package klyph.physics

import klyph.collision.CollisionLayers
import kotlin.jvm.JvmInline

/**
 * How physics reads klyph's [CollisionLayers]. Everything that collides is on some layers and has a
 * mask of the layers it collides with, and two things collide only when each one's mask holds a
 * layer of the other, so either one can refuse the other. By default everything is on
 * [CollisionLayers.DEFAULT] with the mask [CollisionLayers.ALL], so everything collides with
 * everything. All 32 layers are the game's own.
 *
 * A klyph [klyph.collision.Collider] reads the same layers with another rule: `Collisions` reports a
 * pair when either one's mask holds a layer of the other, as it only says what overlaps.
 *
 * The layers say nothing about the level: whether a thing is kept out of the [SolidGrid] is its
 * [SolidCollision], set with [RigidBodies.setSolidCollision], [SoftBodies.setSolidCollision] and
 * [Particles.setSolidCollision]. A wall that stops only some layers is a static rigid body on a layer.
 *
 * @sample samples.physics.LayerSamples.layers
 */
public object PhysicsLayers {
    /** Returns `true` if [layersA] with [maskA] and [layersB] with [maskB] collide, as described on [PhysicsLayers]. */
    public fun collide(layersA: CollisionLayers, maskA: CollisionLayers, layersB: CollisionLayers, maskB: CollisionLayers): Boolean =
        collides(layersA.bits, maskA.bits, layersB.bits, maskB.bits)

    internal fun collides(categoryA: Int, maskA: Int, categoryB: Int, maskB: Int): Boolean =
        categoryA and maskB != 0 && categoryB and maskA != 0
}

/** What one side of a [Touch] is. */
public enum class TouchKind {
    /** A [RigidBody]. */
    RIGID_BODY,

    /** A [SoftBody]. */
    SOFT_BODY,

    /** A [Particle] that is not part of a soft body, such as a grain of sand. */
    PARTICLE,

    /** The level: the [PhysicsWorld.solids]. */
    SOLIDS,
}

/**
 * One side of a [Touch]: a rigid body, a soft body, a particle or the level, as [kind] says. It is a
 * value that is safe to keep, and two sides are equal when they name the same thing: a handle of a
 * body that was removed is not equal to the side of the body that took its slot.
 *
 * [toString] gives the kind and the handle, for example `TouchSide(RigidBody(slot=3, generation=0))`
 * or `TouchSide(SOLIDS)`.
 */
@JvmInline
public value class TouchSide internal constructor(internal val packed: Long) {
    /** What this side is. */
    public val kind: TouchKind get() = TouchKind.entries[(packed ushr KIND_SHIFT).toInt()]

    internal val bits: Long get() = packed and HandleBits.MASK

    /**
     * Returns this side as the rigid body it is.
     *
     * @throws IllegalStateException if [kind] is not [TouchKind.RIGID_BODY].
     */
    public fun toRigidBody(): RigidBody {
        check(kind == TouchKind.RIGID_BODY) { "Touch side $this is not a rigid body." }
        return RigidBody(bits)
    }

    /**
     * Returns this side as the soft body it is.
     *
     * @throws IllegalStateException if [kind] is not [TouchKind.SOFT_BODY].
     */
    public fun toSoftBody(): SoftBody {
        check(kind == TouchKind.SOFT_BODY) { "Touch side $this is not a soft body." }
        return SoftBody(bits)
    }

    /**
     * Returns this side as the particle it is.
     *
     * @throws IllegalStateException if [kind] is not [TouchKind.PARTICLE].
     */
    public fun toParticle(): Particle {
        check(kind == TouchKind.PARTICLE) { "Touch side $this is not a particle." }
        return Particle(bits)
    }

    override fun toString(): String = when (kind) {
        TouchKind.RIGID_BODY -> "TouchSide(${RigidBody(bits)})"
        TouchKind.SOFT_BODY -> "TouchSide(${SoftBody(bits)})"
        TouchKind.PARTICLE -> "TouchSide(${Particle(bits)})"
        TouchKind.SOLIDS -> "TouchSide(SOLIDS)"
    }

    /** Builds the side a body, a particle or the level is in a touch. */
    public companion object {
        /** The level as a side of a touch. */
        public val SOLIDS: TouchSide = TouchSide(TouchKind.SOLIDS.ordinal.toLong() shl KIND_SHIFT)

        /** Returns [body] as a side of a touch. */
        public fun of(body: RigidBody): TouchSide = of(TouchKind.RIGID_BODY, body.bits)

        /** Returns [body] as a side of a touch. */
        public fun of(body: SoftBody): TouchSide = of(TouchKind.SOFT_BODY, body.bits)

        /** Returns [particle] as a side of a touch. */
        public fun of(particle: Particle): TouchSide = of(TouchKind.PARTICLE, particle.bits)

        /** Returns the side of [kind] whose handle has [bits]; the solids' are 0. */
        internal fun of(kind: TouchKind, bits: Long): TouchSide = TouchSide((kind.ordinal.toLong() shl KIND_SHIFT) or bits)

        /** Where a side keeps its kind: above the handle's bits, see [HandleBits]. */
        internal const val KIND_SHIFT: Int = 62
    }
}

/**
 * One touch between two things, [a] and [b]. Which one is [a] is not specified, except that a
 * sensor's touch has the sensor as [a]: to get the other side of a touch whose one side you hold,
 * use [otherThan]. Two touches are equal when their sides are.
 *
 * The [Touches] list that holds it owns it and fills it in again at the next step, so a list allocates
 * nothing once it has grown: read a touch in the step's systems, and do not keep it or put it in a set
 * or a map. Its sides are values: keep [a] and [b] instead.
 *
 * [toString] gives both sides, for example
 * `Touch(TouchSide(RigidBody(slot=3, generation=0)), TouchSide(SOLIDS))`.
 *
 * @sample samples.physics.EventSamples.contactsBegun
 */
public class Touch internal constructor() {
    /** The first side. */
    public var a: TouchSide = TouchSide.SOLIDS
        private set

    /** The second side. */
    public var b: TouchSide = TouchSide.SOLIDS
        private set

    /**
     * The speed, in units per second, at which the two sides were closing along the contact normal
     * when they began to touch: the fastest over the contact points, spin included, in the substep
     * they first touched, measured before the solver pushed them apart. It suits the loudness of a
     * hit or the size of a shake. It is 0 for a touch in [Events.contactsEnded] or a sensor's list.
     * A rigid body's touch with a soft body is a rough estimate, and a soft body's touch with the
     * solids or with another soft body is 0.
     *
     * @sample samples.physics.EventSamples.approachSpeed
     */
    public var approachSpeed: Float = 0f
        private set

    /** Returns `true` if [side] is either side of this touch. */
    public fun involves(side: TouchSide): Boolean = a == side || b == side

    internal fun set(a: TouchSide, b: TouchSide, approachSpeed: Float = 0f) {
        this.a = a
        this.b = b
        this.approachSpeed = approachSpeed
    }

    override fun equals(other: Any?): Boolean = other is Touch && a == other.a && b == other.b

    override fun hashCode(): Int = 31 * a.hashCode() + b.hashCode()

    override fun toString(): String = "Touch($a, $b)"
}

/**
 * Returns the side of the touch that is not [side]: [Touch.b] when [side] is [Touch.a] and [Touch.a]
 * when it is [Touch.b], so a handler that found its ball in the touch gets the thing it hit without
 * checking which slot is which. A touch of a side with itself returns [side].
 *
 * @throws IllegalArgumentException if [side] is neither side of the touch.
 *
 * @sample samples.physics.EventSamples.otherThan
 */
public fun Touch.otherThan(side: TouchSide): TouchSide = when (side) {
    a -> b
    b -> a
    else -> throw IllegalArgumentException("Side $side is in neither slot of $this.")
}

/**
 * The touches of one kind that one step reported, filled in by [Events]. Read it in the step's
 * systems and do not keep it: the next step writes over it, and over the [Touch] objects it holds.
 * Reading allocates nothing.
 *
 * [toString] gives how many touches it holds, for example `Touches(size=2)`.
 *
 * @sample samples.physics.EventSamples.contactsBegun
 */
public class Touches internal constructor() {
    private var touches = Array(16) { Touch() }

    /** Number of touches. */
    public var size: Int = 0
        private set

    /**
     * Returns touch [index]: an object this list reuses, so read it now and keep its sides, not it.
     *
     * @throws IndexOutOfBoundsException if [index] is not in `0 until size`.
     */
    public operator fun get(index: Int): Touch {
        if (index !in 0 until size) throw IndexOutOfBoundsException("Index $index is out of bounds for size $size.")
        return touches[index]
    }

    /** Returns `true` if any touch has [side] on either side. */
    public fun involves(side: TouchSide): Boolean {
        for (i in 0 until size) if (touches[i].involves(side)) return true
        return false
    }

    /** Returns `true` if there is a touch between [a] and [b], either way round. */
    public fun has(a: TouchSide, b: TouchSide): Boolean {
        for (i in 0 until size) {
            val touch = touches[i]
            val forward = touch.a == a && touch.b == b
            if (forward || touch.a == b && touch.b == a) return true
        }
        return false
    }

    override fun toString(): String = "Touches(size=$size)"

    internal fun clear() {
        size = 0
    }

    internal fun add(a: TouchSide, b: TouchSide, approachSpeed: Float = 0f) {
        if (size == touches.size) {
            val old = touches
            touches = Array(size * 2) { if (it < old.size) old[it] else Touch() }
        }
        touches[size++].set(a, b, approachSpeed)
    }
}

/**
 * A set of touches, each packed into a `Long`: an open-addressed hash table plus the order they came
 * in, so adding is cheap however often the same touch is seen in a step, and clearing costs only
 * what was added. Each touch also keeps the approach speed it was added with, in the order they came.
 */
internal class TouchPairs {
    private var table = LongArray(64) { EMPTY }

    private var keys = LongArray(32)
    private var speeds = FloatArray(32)

    var count = 0
        private set

    fun key(i: Int): Long = keys[i]

    /** Returns the approach speed of touch [i]. */
    fun speed(i: Int): Float = speeds[i]

    /** Raises the approach speed of touch [i] to [speed], if that is more. */
    fun raise(i: Int, speed: Float) {
        if (speed > speeds[i]) speeds[i] = speed
    }

    /**
     * Adds [key] with approach [speed] and returns `true`, or returns `false` when it is already
     * there, keeping the speed it came with: a touch's speed is how fast it began.
     */
    fun add(key: Long, speed: Float = 0f): Boolean {
        if (2 * (count + 1) > table.size) grow()
        val mask = table.size - 1
        var slot = hash(key) and mask
        while (true) {
            val k = table[slot]
            if (k == key) return false
            if (k == EMPTY) break
            slot = (slot + 1) and mask
        }
        if (count == keys.size) {
            keys = keys.copyOf(count * 2)
            speeds = speeds.copyOf(count * 2)
        }
        table[slot] = key
        keys[count] = key
        speeds[count++] = speed
        return true
    }

    fun contains(key: Long): Boolean {
        val mask = table.size - 1
        var slot = hash(key) and mask
        while (true) {
            val k = table[slot]
            if (k == key) return true
            if (k == EMPTY) return false
            slot = (slot + 1) and mask
        }
    }

    fun clear() {
        if (count == 0) return
        val mask = table.size - 1
        // only the slots that were used, found as they were filled
        for (i in 0 until count) {
            var slot = hash(keys[i]) and mask
            while (table[slot] != EMPTY) {
                table[slot] = EMPTY
                slot = (slot + 1) and mask
            }
        }
        count = 0
    }

    /**
     * Drops every touch involving [kind] and [index] (or any handle of [kind] when [index] is
     * negative). Removed keys are added to [removed] if given. Allocates nothing.
     */
    fun removeInvolving(kind: Int, index: Int, removed: TouchPairs? = null) {
        if (count == 0) return
        var any = false
        for (i in 0 until count) {
            if (involves(keys[i], kind, index)) {
                any = true
                break
            }
        }
        if (!any) return
        val mask = table.size - 1
        for (i in 0 until count) {
            var slot = hash(keys[i]) and mask
            while (table[slot] != EMPTY) {
                table[slot] = EMPTY
                slot = (slot + 1) and mask
            }
        }
        var kept = 0
        for (i in 0 until count) {
            val k = keys[i]
            if (involves(k, kind, index)) {
                removed?.add(k)
            } else {
                var slot = hash(k) and mask
                while (table[slot] != EMPTY) slot = (slot + 1) and mask
                table[slot] = k
                speeds[kept] = speeds[i]
                keys[kept++] = k
            }
        }
        count = kept
    }

    private fun involves(key: Long, kind: Int, index: Int): Boolean =
        matchesSide(kindA(key), a(key), kind, index) || matchesSide(kindB(key), b(key), kind, index)

    private fun matchesSide(sideKind: Int, sideIndex: Int, kind: Int, index: Int): Boolean =
        sideKind == kind && (index < 0 || sideIndex == index)

    private fun grow() {
        val oldKeys = keys
        val oldSpeeds = speeds
        val n = count
        table = LongArray(table.size * 2) { EMPTY }
        count = 0
        for (i in 0 until n) add(oldKeys[i], oldSpeeds[i])
    }

    companion object {
        private const val EMPTY = -1L

        /**
         * Mixes every bit of [key] into the low ones, which pick the slot: a touch with the solids has
         * the same low 29 bits as every other, so a plain multiply crowds them all into a few slots.
         * MurmurHash3's finaliser.
         */
        private fun hash(key: Long): Int {
            var h = key
            h = (h xor (h ushr 33)) * -49_064_778_989_728_563L
            h = (h xor (h ushr 33)) * -4_265_267_296_055_464_877L
            return (h xor (h ushr 33)).toInt()
        }

        /**
         * Packs a touch: each side is a kind (two bits) and a handle slot (29 bits), the first side's in
         * the high half and the second's in the low half of the key, with the kind above the slot in
         * each. The solids' slot is 0.
         */
        fun key(kindA: Int, a: Int, kindB: Int, b: Int): Long =
            (kindA.toLong() shl 61) or ((a.toLong() and HANDLE) shl 32) or (kindB.toLong() shl 29) or (b.toLong() and HANDLE)

        /** The same touch whichever side comes first: the lower kind first, then the lower handle. */
        fun ordered(kindA: Int, a: Int, kindB: Int, b: Int): Long =
            if (kindA < kindB || kindA == kindB && a <= b) key(kindA, a, kindB, b) else key(kindB, b, kindA, a)

        fun kindA(key: Long): Int = (key ushr 61).toInt() and 3

        fun a(key: Long): Int = ((key ushr 32) and HANDLE).toInt()

        fun kindB(key: Long): Int = (key ushr 29).toInt() and 3

        fun b(key: Long): Int = (key and HANDLE).toInt()

        private const val HANDLE = (1L shl 29) - 1
    }
}
