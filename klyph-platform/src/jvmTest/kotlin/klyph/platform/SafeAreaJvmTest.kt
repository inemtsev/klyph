package klyph.platform

import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SafeAreaJvmTest {
    private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

    /**
     * The engine reads the safe area in every frame. The bound is under a byte a read, where the
     * smallest object takes 16, because the JIT compiler may make a few objects once as it goes.
     */
    @Test
    fun readingTheSafeAreaAllocatesNothing() {
        selectDummyVideoDriver()
        Sdl.init(setOf(Subsystem.VIDEO))
        try {
            Window("safe area", width = 320, height = 200).use { window ->
                var sum = 0L
                repeat(WARM_UP_READS) { sum += window.safeAreaX + window.safeAreaY + window.safeAreaWidth + window.safeAreaHeight }
                val before = threads.currentThreadAllocatedBytes
                repeat(READS) { sum += window.safeAreaX + window.safeAreaY + window.safeAreaWidth + window.safeAreaHeight }
                val allocated = threads.currentThreadAllocatedBytes - before
                assertEquals((WARM_UP_READS + READS) * 520L, sum)
                assertTrue(allocated < READS, "$READS reads of the safe area allocated $allocated bytes.")
            }
        } finally {
            Sdl.quit()
            resetVideoDriver()
        }
    }

    private companion object {
        const val WARM_UP_READS = 20_000
        const val READS = 100_000
    }
}
