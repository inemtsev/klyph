package klyph.input

import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

/**
 * Returns how many objects [block] allocates, counted with the garbage collector's statistics: the
 * collector is kept from running by itself meanwhile, and the objects swept and kept by a
 * collection after the block are compared with those kept by one before it. The collector's own
 * bookkeeping may add a few, so compare with an empty block's count where an exact number matters.
 * Fails when a collection runs while the block does.
 */
@OptIn(NativeRuntimeApi::class, ExperimentalStdlibApi::class)
internal fun allocationsOf(block: () -> Unit): Long {
    val interval = GC.regularGCInterval
    val target = GC.targetHeapBytes
    val autotune = GC.autotune
    GC.autotune = false
    GC.regularGCInterval = 24.hours
    GC.targetHeapBytes = 1L shl 34
    try {
        GC.collect()
        val before = checkNotNull(GC.lastGCInfo)
        val keptBefore = before.sweepStatistics.values.sumOf { it.keptCount }
        block()
        GC.collect()
        val after = checkNotNull(GC.lastGCInfo)
        assertTrue(after.epoch == before.epoch + 1, "A collection ran while the block did, so it allocated.")
        val swept = after.sweepStatistics.values.sumOf { it.sweptCount }
        val keptAfter = after.sweepStatistics.values.sumOf { it.keptCount }
        return swept + (keptAfter - keptBefore)
    } finally {
        GC.regularGCInterval = interval
        GC.targetHeapBytes = target
        GC.autotune = autotune
    }
}
