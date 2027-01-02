package klyph.collision

import klyph.entity.Entity
import klyph.entity.World
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class OverlapCacheTest {
    private val world = World()
    private val cache = OverlapCache()

    /** Returns the overlaps of one detection that finds [pairs]. */
    private fun detection(vararg pairs: Pair<Entity, Entity>): List<Overlap> =
        pairs.map { (a, b) -> cache.overlapOf(a, b) }.also { cache.endDetection() }

    @Test
    fun aPairThatKeepsOverlappingGetsTheSameOverlap() {
        val a = world.create()
        val b = world.create()
        val c = world.create()
        val first = detection(a to b, a to c).first()
        assertEquals(Overlap(a, b), first)
        // Found again whatever else is reported, and in whatever order.
        assertSame(first, detection(b to c, a to b).last())
        assertSame(first, detection(a to b).single())
    }

    @Test
    fun aPairThatPartedGetsANewOverlap() {
        val a = world.create()
        val b = world.create()
        val first = detection(a to b).single()
        detection()
        val again = detection(a to b).single()
        assertEquals(first, again)
        assertNotSame(first, again)
    }

    @Test
    fun everyPairOfALargeDetectionIsFoundInTheNext() {
        val entities = List(50) { world.create() }
        val pairs = buildList { for (i in entities.indices) for (j in i + 1 until entities.size) add(entities[i] to entities[j]) }
        val first = detection(*pairs.toTypedArray())
        val second = detection(*pairs.reversed().toTypedArray()).reversed()
        assertEquals(pairs.map { (a, b) -> Overlap(a, b) }, first)
        for (i in pairs.indices) assertSame(first[i], second[i])
    }
}
