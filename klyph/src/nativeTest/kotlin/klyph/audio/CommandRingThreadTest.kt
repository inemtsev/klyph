@file:OptIn(ObsoleteWorkersApi::class)

package klyph.audio

import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.test.Test
import kotlin.test.assertEquals

/** The part of [CommandRingTest] that needs a second thread, which it starts as a Kotlin/Native `Worker`. */
class CommandRingThreadTest {
    @Test
    fun anotherThreadPushesAMillionCommandsInOrder() {
        val ring = CommandRing()
        val worker = Worker.start(name = "ring producer")
        try {
            val done = worker.execute(TransferMode.SAFE, { ring }) { producer ->
                var sequence = 0
                var refused = 0L
                while (sequence < STRESS_COUNT) {
                    if (producer.push(1, int0 = sequence, float0 = sequence.toFloat(), reference = producer)) {
                        sequence++
                    } else {
                        refused++
                    }
                }
                refused
            }
            var expected = 0
            var mismatches = 0
            val consumer = CommandConsumer { r, row ->
                if (r.int0At(row) != expected || r.referenceAt(row) !== r) mismatches++
                expected++
            }
            while (expected < STRESS_COUNT) ring.drain(consumer)
            done.result
            assertEquals(0, mismatches)
            assertEquals(STRESS_COUNT, expected)
            assertEquals(0, ring.size)
        } finally {
            worker.requestTermination().result
        }
    }

    private companion object {
        const val STRESS_COUNT = 1_000_000
    }
}
