package klyph.physics

/**
 * What [RigidContacts] remembers about each broadphase pair it looked at closely, from one substep
 * to the next: where its contacts start and how many there are, and where the second body was from
 * the first when the pair was last found by the narrowphase, across, down and turned.
 *
 * Indexed directly by the broadphase pair index, which stays fixed for the whole step, with a
 * substep stamp so recalling a pair is a single array read with no hash table. None are kept from
 * one step to the next: see [forgetAll]. It never allocates once it has grown to the pairs a scene
 * has.
 */
internal class PairMemory {
    @PublishedApi internal var first = IntArray(INITIAL)
    @PublishedApi internal var n = IntArray(INITIAL)
    @PublishedApi internal var x = FloatArray(INITIAL)
    @PublishedApi internal var y = FloatArray(INITIAL)
    @PublishedApi internal var turn = FloatArray(INITIAL)
    @PublishedApi internal var stamp = IntArray(INITIAL)
    @PublishedApi internal var lastStamp = -1
    @PublishedApi internal var currentStamp = 0
    private var newStep = true

    /** Ensures room for [pairCount] broadphase pairs before a step's substeps run. */
    fun ensureCapacity(pairCount: Int) {
        if (pairCount <= stamp.size) return
        var size = stamp.size
        while (size < pairCount) size *= 2
        first = IntArray(size)
        n = IntArray(size)
        x = FloatArray(size)
        y = FloatArray(size)
        turn = FloatArray(size)
        stamp = IntArray(size)
        currentStamp = 0
        lastStamp = -1
    }

    /** Forgets every pair, the last substep's too: a new step begins, and the bodies have moved. */
    fun forgetAll() {
        newStep = true
    }

    /** Advances the substep stamp so pairs written in the previous substep match [lastStamp]. */
    fun nextSubstep() {
        if (currentStamp >= Int.MAX_VALUE - 2) {
            stamp.fill(0)
            currentStamp = 0
            lastStamp = -1
        }
        if (newStep) {
            newStep = false
            currentStamp += 2
            lastStamp = currentStamp - 1
        } else {
            lastStamp = currentStamp
            currentStamp += 1
        }
    }

    /** Returns `true` if broadphase pair [pairIndex] was recorded in the previous substep. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun has(pairIndex: Int): Boolean = stamp[pairIndex] == lastStamp

    /** Records the relative pose anchor of broadphase pair [pairIndex]. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun recordAnchor(pairIndex: Int, relX: Float, relY: Float, relTurn: Float) {
        x[pairIndex] = relX
        y[pairIndex] = relY
        turn[pairIndex] = relTurn
    }

    /** Updates broadphase pair [pairIndex]'s contact range and stamps it for this substep. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun keep(pairIndex: Int, firstContact: Int, contacts: Int) {
        first[pairIndex] = firstContact
        n[pairIndex] = contacts
        stamp[pairIndex] = currentStamp
    }

    /** Returns where the contacts of pair [pairIndex] started in the last substep. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun firstContactOf(pairIndex: Int): Int = first[pairIndex]

    /** Returns how many contacts pair [pairIndex] had in the last substep. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun contactsOf(pairIndex: Int): Int = n[pairIndex]

    /** Returns where the second body of pair [pairIndex] was from the first, across, when last found. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun relXOf(pairIndex: Int): Float = x[pairIndex]

    /** Returns where the second body of pair [pairIndex] was from the first, down, when last found. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun relYOf(pairIndex: Int): Float = y[pairIndex]

    /** Returns how far the second body of pair [pairIndex] was turned from the first when last found. */
    @Suppress("NOTHING_TO_INLINE")
    inline fun relTurnOf(pairIndex: Int): Float = turn[pairIndex]

    private companion object {
        const val INITIAL = 64
    }
}

/** Hashes what makes a contact the same from one substep to the next: its two bodies, their shapes and the feature. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun keyHash(p: Int, q: Int, shapes: Int, id: Int): Int =
    (p * 73_856_093) xor (q * 19_349_663) xor (shapes * 83_492_791) xor (id * -1_640_531_535)
