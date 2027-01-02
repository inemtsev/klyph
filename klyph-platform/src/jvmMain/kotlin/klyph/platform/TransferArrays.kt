package klyph.platform

/**
 * The arrays that stand in for the memory of mapped transfer buffers, since the JVM has no plain
 * store to native memory that is as fast on Android as one into an array.
 *
 * Each buffer keeps one array for its whole life, made at its first mapping, so mapping it every
 * frame allocates nothing. The renderer has a handful of transfer buffers, so a scan of a few
 * numbers finds one, with no map that would box its address.
 */
internal class TransferArrays {
    /** How many buffers there are; they fill the front of the arrays below. */
    private var size = 0
    private var buffers = LongArray(INITIAL_CAPACITY)
    private var byteCounts = IntArray(INITIAL_CAPACITY)
    private var floats = arrayOfNulls<FloatArray>(INITIAL_CAPACITY)

    /** Where SDL mapped each buffer, or 0 while it is not mapped. */
    private var memories = LongArray(INITIAL_CAPACITY)

    /** Adds the buffer at [buffer], of [sizeInBytes] bytes, in place of one that had the same address. */
    fun add(buffer: Long, sizeInBytes: Int) {
        remove(buffer)
        if (size == buffers.size) grow()
        buffers[size] = buffer
        byteCounts[size] = sizeInBytes
        size++
    }

    /** Forgets the buffer at [buffer] and its array. Does nothing for one that was not added, such as a download buffer. */
    fun remove(buffer: Long) {
        val index = indexOf(buffer)
        if (index < 0) return
        size--
        buffers[index] = buffers[size]
        byteCounts[index] = byteCounts[size]
        floats[index] = floats[size]
        memories[index] = memories[size]
        floats[size] = null
        memories[size] = 0L
    }

    /** Returns the array of the buffer at [buffer], as many floats as fit in it, with what was last stored there. */
    fun floatsOf(buffer: Long): FloatArray {
        val index = indexOfAdded(buffer)
        return floats[index] ?: FloatArray(byteCounts[index] / Float.SIZE_BYTES).also { floats[index] = it }
    }

    /** Keeps [memory], where SDL mapped the buffer at [buffer], for [takeMemory]. */
    fun setMemory(buffer: Long, memory: Long) {
        memories[indexOfAdded(buffer)] = memory
    }

    /** Returns where the buffer at [buffer] is mapped, or 0 when it is not, and forgets it. */
    fun takeMemory(buffer: Long): Long {
        val index = indexOfAdded(buffer)
        return memories[index].also { memories[index] = 0L }
    }

    private fun indexOfAdded(buffer: Long): Int = indexOf(buffer).also { check(it >= 0) { "The transfer buffer is not one to map." } }

    private fun indexOf(buffer: Long): Int {
        for (index in 0..<size) if (buffers[index] == buffer) return index
        return -1
    }

    private fun grow() {
        val capacity = size * 2
        buffers = buffers.copyOf(capacity)
        byteCounts = byteCounts.copyOf(capacity)
        floats = floats.copyOf(capacity)
        memories = memories.copyOf(capacity)
    }

    override fun toString(): String = "TransferArrays(size=$size)"

    private companion object {
        const val INITIAL_CAPACITY = 8
    }
}
