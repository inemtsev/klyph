package klyph.physics

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.jvm.JvmInline

/**
 * Identifies one particle of a [PhysicsWorld], as returned by [Particles.add]. Pass it to the
 * world's stores, such as [Particles.xOf] and [Constraints.distance].
 *
 * A handle names its particle and nothing else: once the particle is removed, [Particles.isAlive]
 * returns `false` for it and the stores reject it, even when a new particle has taken its slot.
 *
 * [toString] gives the slot and how many times it had been reused when the particle was added, for
 * example `Particle(slot=12, generation=0)`.
 */
@JvmInline
public value class Particle @PublishedApi internal constructor(internal val bits: Long) : JointEnd {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("Particle", bits)
}

/**
 * Identifies one rigid body of a [PhysicsWorld], as returned by [PhysicsWorld.rigidBody]. Pass it
 * to [RigidBodies], such as [RigidBodies.xOf] and [RigidBodies.setVelocity], and to [Joints].
 *
 * A handle names its body and nothing else: once the body is removed, [RigidBodies.isAlive] returns
 * `false` for it and the stores reject it, even when a new body has taken its slot.
 *
 * [toString] gives the slot and how many times it had been reused when the body was added, for
 * example `RigidBody(slot=3, generation=0)`.
 */
@JvmInline
public value class RigidBody @PublishedApi internal constructor(internal val bits: Long) : JointEnd {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("RigidBody", bits)
}

/**
 * Identifies one soft body of a [PhysicsWorld], as returned by [PhysicsWorld.softBody]. Pass it to
 * [SoftBodies], such as [SoftBodies.centerXOf] and [SoftBodies.addVelocity].
 *
 * A handle names its soft body and nothing else: once the body is removed, [SoftBodies.isAlive]
 * returns `false` for it and the stores reject it, even when a new body has taken its slot.
 *
 * [toString] gives the slot and how many times it had been reused when the body was added, for
 * example `SoftBody(slot=0, generation=0)`.
 */
@JvmInline
public value class SoftBody @PublishedApi internal constructor(internal val bits: Long) {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("SoftBody", bits)
}

/**
 * Identifies one distance constraint between two particles, a stick or a rope, as returned by
 * [Constraints.distance] and [Constraints.rope]. Once it is removed or torn, [Constraints.isAlive]
 * returns `false` for it and the stores reject it.
 *
 * [toString] gives the slot and its generation, for example `Link(slot=40, generation=0)`.
 */
@JvmInline
public value class Link @PublishedApi internal constructor(internal val bits: Long) {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("Link", bits)
}

/**
 * Identifies one pin, which holds a particle at a point of the world, as returned by
 * [Constraints.pin]. Once it is removed, [Constraints.isAlive] returns `false` for it and the stores
 * reject it.
 *
 * [toString] gives the slot and its generation, for example `Pin(slot=2, generation=0)`.
 */
@JvmInline
public value class Pin @PublishedApi internal constructor(internal val bits: Long) {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("Pin", bits)
}

/**
 * Identifies one area constraint, which keeps a ring of particles covering the same area, as
 * returned by [Constraints.area]. Once it is removed, [Constraints.isAlive] returns `false` for it
 * and the stores reject it.
 *
 * [toString] gives the slot and its generation, for example `Area(slot=5, generation=0)`.
 */
@JvmInline
public value class Area @PublishedApi internal constructor(internal val bits: Long) {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("Area", bits)
}

/**
 * Identifies one bend, which keeps the angle at the middle of three particles, as returned by
 * [Constraints.bend]. Once it is removed or broken, [Constraints.isAlive] returns `false` for it and
 * the stores reject it.
 *
 * [toString] gives the slot and its generation, for example `Bend(slot=17, generation=0)`.
 */
@JvmInline
public value class Bend @PublishedApi internal constructor(internal val bits: Long) {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("Bend", bits)
}

/**
 * Identifies one joint between rigid bodies, as returned by [Joints.hinge], [Joints.slider],
 * [Joints.weld] and [Joints.distance]. Once it is removed or broken, [Joints.isAlive] returns
 * `false` for it and the stores reject it; a broken joint that [Events.brokenJointAt] reports is
 * equal to the handle the joint was made with.
 *
 * [toString] gives the slot and its generation, for example `Joint(slot=1, generation=0)`.
 */
@JvmInline
public value class Joint @PublishedApi internal constructor(internal val bits: Long) {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("Joint", bits)
}

/**
 * Identifies one attachment, which ties a particle to a point on a rigid body, as returned by
 * [PhysicsWorld.attach]. Once it is removed, [Attachments.isAlive] returns `false` for it and the
 * stores reject it.
 *
 * [toString] gives the slot and its generation, for example `Attachment(slot=0, generation=0)`.
 */
@JvmInline
public value class Attachment @PublishedApi internal constructor(internal val bits: Long) {
    internal val index: Int get() = HandleBits.index(bits)

    override fun toString(): String = HandleBits.format("Attachment", bits)
}

/**
 * The bits of a handle, in a `Long`: the slot in bits 0 to 21, the slot's generation, how many times
 * it had been freed when the handle was made, in bits 22 to 47, and the number of the world in bits
 * 48 to 61. Bits 62 and 63 stay clear, for [TouchSide]'s kind.
 */
internal object HandleBits {
    const val INDEX_BITS: Int = 22
    const val GENERATION_BITS: Int = 26
    const val WORLD_BITS: Int = 14

    /** How many slots a store can hand out. */
    const val MAX_SLOTS: Int = 1 shl INDEX_BITS
    const val GENERATION_MASK: Int = (1 shl GENERATION_BITS) - 1
    const val WORLD_MASK: Int = (1 shl WORLD_BITS) - 1
    private const val INDEX_MASK: Int = MAX_SLOTS - 1
    private const val GENERATION_SHIFT: Int = INDEX_BITS
    private const val WORLD_SHIFT: Int = INDEX_BITS + GENERATION_BITS

    /** All the bits a handle uses: [TouchSide] keeps its kind above them. */
    const val MASK: Long = (1L shl (WORLD_SHIFT + WORLD_BITS)) - 1

    @Suppress("NOTHING_TO_INLINE")
    inline fun pack(index: Int, generation: Int, world: Int): Long =
        (world.toLong() shl WORLD_SHIFT) or (generation.toLong() shl GENERATION_SHIFT) or index.toLong()

    @Suppress("NOTHING_TO_INLINE")
    inline fun index(bits: Long): Int = bits.toInt() and INDEX_MASK

    @Suppress("NOTHING_TO_INLINE")
    inline fun generation(bits: Long): Int = (bits ushr GENERATION_SHIFT).toInt() and GENERATION_MASK

    @Suppress("NOTHING_TO_INLINE")
    inline fun world(bits: Long): Int = (bits ushr WORLD_SHIFT).toInt() and WORLD_MASK

    /** The generation after [generation], wrapping to 0 past the largest. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun next(generation: Int): Int = (generation + 1) and GENERATION_MASK

    /** How a handle of [type] prints: its slot and generation. The world's number is internal bookkeeping. */
    fun format(type: String, bits: Long): String = "$type(slot=${index(bits)}, generation=${generation(bits)})"
}

/**
 * Hands out the numbers of [PhysicsWorld]s, one each, so a handle can tell which world it belongs
 * to. Internal bookkeeping, not state a game sees: it counts up from 1 and wraps within
 * [HandleBits.WORLD_BITS] bits, so after 16 383 more worlds a number comes round again. Stores made on
 * their own, outside a world, use 0.
 */
@OptIn(ExperimentalAtomicApi::class)
internal object WorldNumbers {
    private val last = AtomicInt(0)

    /** Returns the next world's number, never 0. */
    fun next(): Int {
        while (true) {
            val current = last.load()
            var next = (current + 1) and HandleBits.WORLD_MASK
            if (next == 0) next = 1
            if (last.compareAndSet(current, next)) return next
        }
    }
}

/**
 * The generation of each slot of one store, and the number of the world the store belongs to:
 * what a handle's bits are made of, and what tells a current handle from one whose thing was
 * removed, or that belongs to another world. A slot's generation goes up by one each time its thing
 * is removed, so the next thing in the slot gets a handle of its own.
 */
internal class Generations(val world: Int) {
    internal var generation = IntArray(16)

    /** Returns the bits of the handle of what is in [slot] now. */
    fun bits(slot: Int): Long {
        if (slot >= generation.size) grow(slot)
        return HandleBits.pack(slot, generation[slot], world)
    }

    /**
     * Whether [bits] is the handle of what is in its slot now, a slot below [end] of this world's store
     * that [isLive] says holds something, as a removed slot whose generation came round again does not.
     */
    @Suppress("NOTHING_TO_INLINE")
    inline fun isCurrent(bits: Long, end: Int, isLive: (slot: Int) -> Boolean): Boolean {
        val slot = HandleBits.index(bits)
        return slot < end && slot < generation.size && bits == HandleBits.pack(slot, generation[slot], world) && isLive(slot)
    }

    /** Frees [slot]: every handle made before names a thing that is gone. */
    fun bump(slot: Int) {
        if (slot >= generation.size) grow(slot)
        generation[slot] = HandleBits.next(generation[slot])
    }

    /** Frees every slot below [end], as a store's clear does. */
    fun bumpAll(end: Int) {
        for (slot in 0 until minOf(end, generation.size)) generation[slot] = HandleBits.next(generation[slot])
    }

    /**
     * Returns why [handle], whose bits are [bits] and which [isCurrent] turned down, is not one of this
     * store's: it belongs to another world, or what it named was removed.
     */
    fun problem(handle: Any, bits: Long): String =
        if (HandleBits.world(bits) != world) "$handle belongs to another world." else "$handle was removed."

    private fun grow(slot: Int) {
        check(slot < HandleBits.MAX_SLOTS) { "Slot $slot is past the ${HandleBits.MAX_SLOTS} a store can hold." }
        generation = generation.copyOf(maxOf(slot + 1, generation.size * 2))
    }

    override fun toString(): String = "Generations(world=$world, slots=${generation.size})"
}

/**
 * What the second end of a joint holds on to: another [RigidBody], a [Particle], or the world
 * itself, [JointEnd.WORLD], which never moves.
 */
public sealed interface JointEnd {
    /** Holds the end that is the world. */
    public companion object {
        /** The world as a joint's end: a point that never moves. */
        public val WORLD: JointEnd = TheWorld
    }
}

/** The world as a joint's end. */
internal object TheWorld : JointEnd {
    override fun toString(): String = "JointEnd.WORLD"
}

/** Whether a particle collides with bodies and other particles: see [Particles.add]. */
public enum class BodyCollision {
    /**
     * It passes through rigid bodies, soft bodies and other particles, such as a spark or a drop of a
     * fountain: the default, and the cheaper.
     */
    PASS,

    /** It is kept out of rigid bodies, soft bodies and every other particle that collides with bodies, like a grain of sand. */
    COLLIDE,
}

/**
 * Whether a body or a particle is kept out of the level, the [SolidGrid] and its moving solids: see
 * [RigidBodies.setSolidCollision], [SoftBodies.setSolidCollision] and [Particles.setSolidCollision].
 */
public enum class SolidCollision {
    /** It is kept out of the solids: the default. */
    COLLIDE,

    /** It passes through the solids, as a ghost does. */
    PASS,
}

/** How a particle or a rigid body moves each substep: see [Particles.setMotion] and [RigidBodies.setMotion]. */
public enum class Motion {
    /** Held to [PhysicsConfig.maxStep] a substep, which keeps it out of thin walls at ordinary speeds. */
    NORMAL,

    /** Swept from where it was to where it went each substep, so it can go as fast as it likes and never passes through a wall. */
    BULLET,
}

/** What a rigid body does to what it overlaps: see [RigidBodies.setResponse]. */
public enum class ContactResponse {
    /** Pushes and is pushed: an ordinary body. */
    PUSH,

    /** Neither pushes nor is pushed, and only notices what is in it: a sensor. */
    SENSE,
}

/** Whether a soft body's skin is kept from passing through itself: see [SoftBodies.setSelfCollision]. */
public enum class SelfCollision {
    /** The skin may pass through itself: the default, and the cheaper. */
    PASS,

    /** The skin is kept from passing through itself, as when the body folds over. */
    COLLIDE,
}
