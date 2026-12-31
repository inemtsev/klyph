package klyph.platform

import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

/**
 * Returns how many objects [block] allocates, counted with the garbage collector's statistics as in
 * klyph-physics' `AllocationTest`: collect, run the block, collect again, and every object it made
 * was either freed or kept by the second collection. The collector is kept from running by itself
 * meanwhile. Reading the statistics makes a few dozen objects of its own, so compare with a bound
 * or with another block's count. Fails when a collection runs while the block does.
 */
@OptIn(NativeRuntimeApi::class, ExperimentalStdlibApi::class)
internal actual fun allocationsOf(block: () -> Unit): Long {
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
