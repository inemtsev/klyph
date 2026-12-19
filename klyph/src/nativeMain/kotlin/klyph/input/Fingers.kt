package klyph.input

import klyph.platform.FingerId
import klyph.render.Camera

/**
 * Keeps the fingers of [Input.fingers] in a flat list, oldest touch first: every finger down, at
 * most [MAX_DOWN] of them, and every lifted finger until both a frame and a fixed step have seen
 * its lift. Only a new touch allocates.
 */
internal class Fingers(private val clock: StepClock) {
    private val all = ArrayList<Finger>(INITIAL_CAPACITY)

    /** The fingers, as the read-only view [Input.fingers] hands out. */
    val list: List<Finger> = all

    /** Number of fingers down now. */
    var downCount: Int = 0
        private set

    /** Returns the finger down now that the platform reports as [id], or `null` when none is. */
    fun downOrNull(id: FingerId): Finger? {
        for (i in 0 until all.size) {
            val finger = all[i]
            if (finger.isDown && finger.id == id) return finger
        }
        return null
    }

    /**
     * Adds a new finger [id] down at ([x], [y]) and returns it, or returns `null`, adding nothing,
     * when [MAX_DOWN] fingers are down already or [id] is down already.
     */
    fun pressOrNull(id: FingerId, x: Float, y: Float): Finger? {
        if (downCount >= MAX_DOWN || downOrNull(id) != null) return null
        val finger = Finger(id, clock, x, y)
        all.add(finger)
        downCount++
        return finger
    }

    /** Lifts [finger], which must be down, at ([x], [y]), as cancelled when [cancelled] is `true`. */
    fun lift(finger: Finger, x: Float, y: Float, cancelled: Boolean) {
        finger.lift(x, y, cancelled)
        downCount--
    }

    /**
     * Starts a frame: drops the lifted fingers whose lift the last frame and a fixed step have both
     * seen, and forgets the edges and movement of the rest. The engine calls it only after a frame
     * whose systems ran, so the last frame saw every lift taken in before this call.
     */
    fun beginFrame() {
        var i = 0
        while (i < all.size) {
            val finger = all[i]
            finger.beginFrame()
            if (finger.isLiftSeen) all.removeAt(i) else i++
        }
    }

    /** Computes the world position through [camera] of every listed finger that is down or lifted this frame. */
    fun endFrame(camera: Camera) {
        for (i in 0 until all.size) all[i].endFrame(camera)
    }

    override fun toString(): String = "Fingers(size=${all.size}, down=$downCount)"

    companion object {
        /** The most fingers tracked at once; a finger that touches while this many are down is ignored. */
        const val MAX_DOWN: Int = 10

        /** Room for every finger down and as many lifting, so the list does not grow in play. */
        private const val INITIAL_CAPACITY: Int = 2 * MAX_DOWN
    }
}
