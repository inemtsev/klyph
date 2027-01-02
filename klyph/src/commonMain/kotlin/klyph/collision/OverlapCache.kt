package klyph.collision

import klyph.entity.Entity

/**
 * Whether detection publishes the [Overlap] of the detection before for a pair that still overlaps.
 * Only the JVM does, for the garbage an Android game would collect; Kotlin/Native makes a new one.
 */
internal expect val isReusingOverlaps: Boolean

/**
 * Hands out the [Overlap] of each pair of one detection, the instance of the detection before for a
 * pair that overlapped in it too, so that only a pair that has just started to overlap allocates.
 * An [Overlap] cannot change, so one a game kept still says what it said.
 */
internal class OverlapCache {
    private var previous = OverlapSet()
    private var current = OverlapSet()

    /** Returns the [Overlap] of [a] and [b] for the running detection. */
    fun overlapOf(a: Entity, b: Entity): Overlap {
        val overlap = previous.findOrNull(a, b) ?: Overlap(a, b)
        current.add(overlap)
        return overlap
    }

    /** Ends the running detection: its overlaps are the ones the next one finds, and no older ones. */
    fun endDetection() {
        val old = previous
        previous = current
        current = old
        current.clear()
    }

    override fun toString(): String = "OverlapCache(pairs=${previous.size})"
}

/**
 * A hash set of overlaps looked up by their pair, open-addressed so that adding and finding make no
 * object once it has grown.
 */
private class OverlapSet {
    // A power of two in size and at most half full. used lists the taken slots, so clearing costs by pair, not by slot.
    private var slots = arrayOfNulls<Overlap>(INITIAL_SLOTS)
    private var used = IntArray(INITIAL_SLOTS / 2)

    var size = 0
        private set

    fun findOrNull(a: Entity, b: Entity): Overlap? {
        var slot = homeOf(a, b)
        while (true) {
            val overlap = slots[slot] ?: return null
            if (overlap.a == a && overlap.b == b) return overlap
            slot = (slot + 1) and (slots.size - 1)
        }
    }

    fun add(overlap: Overlap) {
        if (size == used.size) grow()
        var slot = homeOf(overlap.a, overlap.b)
        while (slots[slot] != null) slot = (slot + 1) and (slots.size - 1)
        slots[slot] = overlap
        used[size++] = slot
    }

    fun clear() {
        for (i in 0 until size) slots[used[i]] = null
        size = 0
    }

    private fun homeOf(a: Entity, b: Entity): Int =
        (((a.raw * MIX + b.raw) * MIX) ushr 32).toInt() and (slots.size - 1)

    private fun grow() {
        val old = slots
        val taken = used.copyOf(size)
        slots = arrayOfNulls(old.size * 2)
        used = IntArray(old.size)
        size = 0
        for (slot in taken) add(checkNotNull(old[slot]))
    }

    override fun toString(): String = "OverlapSet(size=$size)"

    private companion object {
        const val INITIAL_SLOTS = 32

        /** An odd constant near 2^64 divided by the golden ratio, which spreads consecutive indices. */
        const val MIX = -7046029254386353131L
    }
}
