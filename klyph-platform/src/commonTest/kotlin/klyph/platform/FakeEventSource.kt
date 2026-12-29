package klyph.platform

/**
 * A platform for the pump made of lists: [send] queues a hand-filled record for a poll to take,
 * gamepads and windows are what a test puts in, and what the pump asks of them is kept.
 */
internal class FakeEventSource : EventSource {
    private val queue = ArrayDeque<EventRecord>()

    /** The names of the gamepads that can be opened, by id. A gamepad's address is its id plus [ADDRESS]. */
    val gamepadNames = HashMap<UInt, String>()

    /** The ids of the gamepads that have rumble motors. */
    val rumblingIds = HashSet<UInt>()

    /** The pixel density of each window there is. */
    val densities = HashMap<UInt, Float>()

    /** The safe area of each window whose safe area can be read, as x, y, width and height. */
    val safeAreas = HashMap<UInt, List<Int>>()

    /** What the pump did to the source and its gamepads, in order. */
    val calls = mutableListOf<String>()

    /** The milliseconds each [wait] was given. */
    val waits = mutableListOf<Int>()

    /** Run inside the next [poll] or [wait], as a signal that arrives while SDL pumps. */
    var duringNextPump: (() -> Unit)? = null

    /** The relay of the watch the pump added, or `null` without one. */
    var relay: LifecycleRelay? = null
        private set

    /** Queues an event of [type] filled by [fill]. */
    fun send(type: Int, timestamp: Long = 0L, fill: EventRecord.() -> Unit = {}) {
        val record = EventRecord()
        record.type = type
        record.timestamp = timestamp
        record.fill()
        queue.addLast(record)
    }

    override fun poll(record: EventRecord): Boolean {
        duringNextPump?.also { duringNextPump = null }?.invoke()
        val next = queue.removeFirstOrNull() ?: return false
        record.type = next.type
        record.timestamp = next.timestamp
        record.windowId = next.windowId
        record.which = next.which
        record.a = next.a
        record.b = next.b
        record.flag = next.flag
        record.touchId = next.touchId
        record.fingerId = next.fingerId
        record.x = next.x
        record.y = next.y
        record.dx = next.dx
        record.dy = next.dy
        return true
    }

    override fun wait(record: EventRecord, milliseconds: Int): Boolean {
        waits += milliseconds
        return poll(record)
    }

    override fun turnOffTouchEmulation() {
        calls += "turnOffTouchEmulation"
    }

    override fun openGamepad(id: UInt): Long {
        if (id !in gamepadNames) return 0L
        calls += "openGamepad $id"
        return ADDRESS + id.toLong()
    }

    override fun gamepadName(gamepad: Long): String = gamepadNames.getValue((gamepad - ADDRESS).toUInt())

    override fun gamepadRumbles(gamepad: Long): Boolean = (gamepad - ADDRESS).toUInt() in rumblingIds

    override fun closeGamepad(gamepad: Long) {
        calls += "closeGamepad ${gamepad - ADDRESS}"
    }

    override fun rumbleGamepad(gamepad: Long, speed: UShort, milliseconds: UInt) {
        calls += "rumbleGamepad ${gamepad - ADDRESS} $speed $milliseconds"
    }

    override fun pixelDensityOf(windowId: UInt): Float = densities[windowId] ?: 0f

    override fun readSafeArea(windowId: UInt, destination: IntArray): Boolean {
        val area = safeAreas[windowId] ?: return false
        area.forEachIndexed { index, value -> destination[index] = value }
        return true
    }

    override fun addLifecycleWatch(relay: LifecycleRelay): Boolean {
        calls += "addLifecycleWatch"
        this.relay = relay
        return true
    }

    override fun removeLifecycleWatch() {
        calls += "removeLifecycleWatch"
        relay = null
    }

    override fun queueWakeUp() {
        calls += "queueWakeUp"
        send(WAKE_UP)
    }

    override fun close() {
        calls += "close"
    }

    override fun toString(): String = "FakeEventSource(queued=${queue.size})"

    companion object {
        /** What a gamepad's address adds to its id, so the two are told apart. */
        const val ADDRESS: Long = 100L

        /** A type no poll models, as the wake-up event's is. */
        const val WAKE_UP: Int = 0x8000
    }
}
