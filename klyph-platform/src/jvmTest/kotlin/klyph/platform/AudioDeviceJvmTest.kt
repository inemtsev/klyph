package klyph.platform

import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What [AudioDevice] does with the JVM's own things: threads, errors, garbage collections and the
 * heap. SDL's audio thread is a plain native thread here, which the JNI library attaches; on Android
 * SDL has attached it already.
 */
class AudioDeviceJvmTest {
    private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

    @Test
    fun theAudioThreadIsAttachedOnceAndDetachedAsItEnds() = withDummyAudio {
        repeat(10) {
            val first = AtomicReference<Thread?>()
            val blocks = AtomicInteger()
            val others = AtomicInteger()
            val device = AudioDevice.open(sampleRate = 48000, bufferFrames = 64) { output, frames ->
                output.fill(0f, 0, frames * 2)
                val thread = Thread.currentThread()
                // A thread attached again for each block would have a new Thread each time.
                if (!first.compareAndSet(null, thread) && first.get() !== thread) others.incrementAndGet()
                blocks.incrementAndGet()
            }
            waitFor { blocks.get() >= 20 }
            val thread = assertNotNull(first.get())
            assertTrue(thread.isAlive && thread.isDaemon, "$thread")
            assertEquals("klyph audio", thread.name)
            device.close()
            assertTrue(blocks.get() >= 20, "Only ${blocks.get()} blocks were played.")
            assertEquals(0, others.get())
            // SDL has joined its thread, whose end detaches it.
            assertFalse(thread.isAlive)
        }
        assertEquals(emptyList(), Thread.getAllStackTraces().keys.filter { it.name == "klyph audio" })
    }

    @Test
    fun errorsOfTheVirtualMachineAreKeptAsTheFailure() = withDummyAudio {
        fun failureOf(fail: () -> Unit): Throwable {
            val calls = AtomicInteger()
            return AudioDevice.open(sampleRate = 48000, bufferFrames = 64) { _, _ ->
                calls.incrementAndGet()
                fail()
            }.use { device ->
                waitFor { device.failureOrNull() != null }
                Sdl.delay(20)
                assertEquals(1, calls.get())
                assertNotNull(device.failureOrNull())
            }
        }
        assertIs<StackOverflowError>(failureOf { recurse(0) })
        assertIs<OutOfMemoryError>(failureOf { LongArray(Int.MAX_VALUE) })
    }

    private fun recurse(depth: Int): Int = 1 + recurse(depth + 1)

    @Test
    fun closeDoesNotHoldUpACollectionTheRendererWaitsFor() = withDummyAudio {
        val closed = AtomicInteger()
        val ended = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        // On a thread of its own, so that a deadlock fails the test and does not hang it.
        val closer = Thread {
            try {
                repeat(20) {
                    val entered = CountDownLatch(1)
                    val device = AudioDevice.open(sampleRate = 48000, bufferFrames = 64) { output, frames ->
                        entered.countDown()
                        Sdl.delay(2)
                        System.gc()
                        output.fill(0f, 0, frames * 2)
                    }
                    entered.await()
                    device.close()
                    closed.incrementAndGet()
                }
            } catch (e: Throwable) {
                // Kept for the test's thread, which would otherwise wait the whole minute and not know why.
                failure.set(e)
            } finally {
                ended.countDown()
            }
        }
        closer.isDaemon = true
        closer.start()
        assertTrue(ended.await(60, TimeUnit.SECONDS), "${20 - closed.get()} of 20 devices were not closed.")
        failure.get()?.let { throw AssertionError("Device ${closed.get() + 1} of 20 could not be opened and closed.", it) }
        assertEquals(20, closed.get())
        closer.join()
    }

    /**
     * Counts the bytes of Java heap that SDL's audio thread allocates over [BLOCKS] blocks that each
     * read music too, whether Kotlin or JNI makes the objects. Memory that C allocates is not in it,
     * nor a local reference, which takes no Java heap. The bound is under a byte a block, where the
     * smallest object takes 16, because the JIT compiler may make a few objects once as it goes.
     */
    @Test
    fun aBlockWithAMusicReadAllocatesNothing() = withDummyAudio {
        VorbisStream.open(TestSounds.STEREO_TONE_OGG).use { music ->
            val renderer = AudioRenderer { output, frames ->
                val read = music.read(output, frames)
                if (read < frames) {
                    music.rewind()
                    output.fill(0f, read * 2, frames * 2)
                }
            }
            val allocated = bytesAllocatedByBlocks(renderer)
            println("AudioDeviceJvmTest: $allocated bytes over $BLOCKS blocks, each with a music read.")
            assertTrue(allocated in 0..<BLOCKS, "$allocated bytes over $BLOCKS blocks.")
        }
        // The count sees what a block allocates: an array of eight floats takes 48 bytes.
        val kept = arrayOfNulls<Any>(1)
        val wasteful = bytesAllocatedByBlocks { output, frames ->
            kept[0] = FloatArray(8)
            output.fill(0f, 0, frames * 2)
        }
        assertTrue(wasteful >= 48L * BLOCKS, "$wasteful bytes over $BLOCKS blocks of 48.")
    }

    /** Returns what the audio thread allocates from the start of one block of [renderer]'s to the start of the block [BLOCKS] later. */
    private fun bytesAllocatedByBlocks(renderer: AudioRenderer): Long {
        val block = AtomicInteger()
        val bytes = LongArray(2)
        AudioDevice.open(sampleRate = 48000, bufferFrames = 64) { output, frames ->
            when (block.getAndIncrement()) {
                WARM_UP_BLOCKS -> bytes[0] = threads.currentThreadAllocatedBytes
                WARM_UP_BLOCKS + BLOCKS -> bytes[1] = threads.currentThreadAllocatedBytes
            }
            renderer.render(output, frames)
        }.use { device ->
            waitFor(seconds = 60) { block.get() > WARM_UP_BLOCKS + BLOCKS }
            assertEquals(null, device.failureOrNull())
        }
        assertTrue(block.get() > WARM_UP_BLOCKS + BLOCKS, "Only ${block.get()} blocks were played.")
        return bytes[1] - bytes[0]
    }

    /** Counts as [aBlockWithAMusicReadAllocatesNothing] does, on the calling thread and over many more reads. */
    @Test
    fun readingMusicAllocatesNothing() {
        VorbisStream.open(TestSounds.STEREO_TONE_OGG).use { music ->
            val output = FloatArray(512 * 2)
            var frames = 0L
            fun read(times: Int) = repeat(times) {
                val read = music.read(output, 512)
                frames += read
                if (read < 512) music.rewind()
            }
            read(WARM_UP_BLOCKS)
            val before = threads.currentThreadAllocatedBytes
            read(READS)
            val allocated = threads.currentThreadAllocatedBytes - before
            println("AudioDeviceJvmTest: $allocated bytes over $READS reads, $frames frames with the warm-up.")
            assertTrue(frames > READS * 256L, "Only $frames frames were read.")
            assertTrue(allocated in 0..<READS, "$allocated bytes over $READS reads.")
        }
    }

    private inline fun waitFor(seconds: Int = 2, condition: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!condition() && System.nanoTime() < end) Thread.sleep(1)
    }

    private companion object {
        const val WARM_UP_BLOCKS = 100
        const val BLOCKS = 2_000
        const val READS = 20_000
    }
}
