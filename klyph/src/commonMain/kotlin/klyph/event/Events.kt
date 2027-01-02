package klyph.event

import klyph.runtimeTypeKeyOf
import klyph.typeKeyOf
import kotlin.reflect.KClass

/**
 * Carries events from the code that publishes them to every reader of the same event class.
 *
 * Events are matched by their exact runtime class: an event reaches [forEach] and [any] called
 * with that class, not with one of its supertypes.
 *
 * An event lives for the rest of the frame it was published in and is dropped when the next
 * frame begins. Every system that runs after the publisher in that frame sees it exactly once;
 * a system that runs before the publisher never sees it. The engine publishes its own events
 * at the start of input handling, so every user system sees them. For events between user
 * systems, register the reader in a later phase than the publisher, or later in the same phase.
 * The engine marks the frame boundary by calling the internal `endFrame` function once per frame;
 * users do not call it. A bus created with the public constructor, for example in a test, keeps
 * every event because nothing ends its frame.
 *
 * Not thread-safe.
 */
public class Events {
    // Keyed by typeKeyOf, so that a lookup allocates nothing on the JVM.
    private val channels = HashMap<Any, Channel>()
    private val channelList = ArrayList<Channel>()

    /**
     * Adds [event] to the bus. Readers of its class see it from now until the end of the frame,
     * after the events of that class published before it.
     *
     * Publishing from inside [forEach] is allowed: the running iteration does not see the new
     * event, the next one does.
     *
     * @sample samples.event.EventBus.publish
     */
    public fun <T : Any> publish(event: T) {
        channelOfKey(runtimeTypeKeyOf(event)).add(event)
    }

    /**
     * Calls [action] on every event of class [T] published so far this frame, in publish order.
     *
     * The events to visit are fixed when the call starts. Events that [action] publishes are kept
     * and delivered by the next call, so a handler that publishes its own event class cannot loop
     * forever.
     *
     * @sample samples.event.EventBus.publish
     */
    public inline fun <reified T : Any> forEach(action: (T) -> Unit) {
        val current = eventsOfKey(typeKeyOf<T>())
        val size = current.size
        for (i in 0 until size) action(current[i] as T)
    }

    /**
     * Returns `true` if at least one event of class [T] was published this frame.
     *
     * @sample samples.event.EventBus.any
     */
    public inline fun <reified T : Any> any(): Boolean = eventsOfKey(typeKeyOf<T>()).isNotEmpty()

    /**
     * Returns the events of the class with [key], a [typeKeyOf] result, published this frame, in
     * publish order: the channel's own list, or the shared empty list if no event of that class was
     * ever published, so the inline readers allocate nothing. The channels stay out of the
     * published ABI.
     */
    @PublishedApi
    internal fun eventsOfKey(key: Any): List<Any> = channels[key]?.current ?: emptyList()

    /**
     * Returns the events of class [type] published this frame, as [eventsOfKey] does. Code compiled
     * against an earlier klyph has the inline readers of then in it, which call this.
     */
    @PublishedApi
    internal fun eventsOf(type: KClass<*>): List<Any> = eventsOfKey(typeKeyOf(type))

    /**
     * Returns the channel of events of class [T], creating it if needed, so an engine step that
     * publishes many events of one class looks the class up once. Adding to the channel is the
     * same as [publish]; the caller must add only events of exactly class [T].
     */
    internal inline fun <reified T : Any> channelOf(): Channel = channelOfKey(typeKeyOf<T>())

    /** Returns the channel of the events of the class with [key], creating it if needed. */
    internal fun channelOfKey(key: Any): Channel = channels.getOrPut(key) {
        Channel().also { channelList.add(it) }
    }

    /**
     * Marks the frame boundary: drops every event of the frame that just ended. The engine calls
     * it once per frame, before input handling. Must not be called from inside [forEach].
     */
    internal fun endFrame() {
        for (i in 0 until channelList.size) channelList[i].clear()
    }

    /**
     * Returns `Events(types=<t>, pending=<p>)`, where `t` is the number of event classes with at
     * least one event this frame and `p` is the total number of events this frame.
     */
    override fun toString(): String {
        var types = 0
        var pending = 0
        for (channel in channels.values) {
            val size = channel.current.size
            if (size > 0) types++
            pending += size
        }
        return "Events(types=$types, pending=$pending)"
    }

    /** Holds the events of one class published during the current frame. */
    internal class Channel {
        private val events = ArrayList<Any>()

        /** Events published this frame, in publish order. */
        val current: List<Any> get() = events

        /** Appends [event] to this frame's events. */
        fun add(event: Any) {
            events.add(event)
        }

        /** Drops this frame's events, keeping the list's capacity for the next frame. */
        fun clear() {
            events.clear()
        }

        /** Returns `Channel(current=<n>)` with the number of events this frame. */
        override fun toString(): String = "Channel(current=${events.size})"
    }
}
