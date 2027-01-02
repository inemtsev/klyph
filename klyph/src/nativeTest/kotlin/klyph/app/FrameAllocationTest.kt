package klyph.app

import klyph.input.allocationsOf
import kotlin.test.Test
import kotlin.test.assertTrue

class FrameAllocationTest {
    /**
     * Kotlin/Native does not allocate nothing here, so the bound is what the scene is known to make:
     * the `Overlap` of each of its ten pairs in every frame, and a `KClass` for each of the 3.2 events
     * and resources a frame files by `value::class`.
     */
    @Test
    fun aSceneAllocatesOnlyItsOverlapsAndRuntimeClasses() {
        val game = HeadlessFrames()
        game.run(WARM_UP_FRAMES)
        val empty = allocationsOf {}
        val allocated = allocationsOf { game.run(FRAMES) } - empty
        val known = FRAMES * OVERLAPS_PER_FRAME + FRAMES * CLASSES_PER_FIVE_FRAMES / 5
        assertTrue(allocated - known < SLACK, "$FRAMES frames allocated $allocated objects, where $known are known.")
    }

    private companion object {
        const val WARM_UP_FRAMES = 2_000
        const val FRAMES = 1_000
        const val OVERLAPS_PER_FRAME = 10

        /** Five inserts, five events from UPDATE and six from the fixed steps. */
        const val CLASSES_PER_FIVE_FRAMES = 16

        /** For what starting the loop and counting take; one object more in every tenth frame passes it. */
        const val SLACK = 100
    }
}
