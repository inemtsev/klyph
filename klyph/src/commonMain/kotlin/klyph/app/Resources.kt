package klyph.app

import klyph.runtimeTypeKeyOf
import klyph.typeKeyOf
import kotlin.reflect.KClass

/**
 * Holds at most one value per class, such as a score, a settings object or a level, so systems
 * can share state that belongs to no entity.
 *
 * Resources are matched by their exact runtime class: a resource inserted as an instance of a
 * subclass is found by that subclass, not by one of its supertypes or interfaces.
 *
 * The constructor is public so resources can be used without an app, for example in tests.
 * [toString] gives the number of resources, for example `Resources(size=2)`.
 *
 * Not thread-safe.
 */
// The functions the inline ones call, by key and by KClass, are members because the map is private.
@Suppress("TooManyFunctions")
public class Resources {
    // Keyed by typeKeyOf, so that a lookup allocates nothing on the JVM.
    private val values = HashMap<Any, Any>()

    /** Number of resources held. */
    public val size: Int get() = values.size

    /**
     * Stores [resource] under its runtime class, replacing the resource of that class if there is
     * one.
     *
     * @sample samples.app.GameResources.insert
     */
    public fun <T : Any> insert(resource: T) {
        values[runtimeTypeKeyOf(resource)] = resource
    }

    /**
     * Returns the resource of class [T].
     *
     * @throws NoSuchElementException if no resource of exactly class [T] is held.
     *
     * @sample samples.app.GameResources.insert
     */
    public inline fun <reified T : Any> get(): T =
        getOrNull<T>() ?: throw NoSuchElementException("No resource of type ${T::class.simpleName} is registered.")

    /**
     * Returns the resource of class [T], or `null` if none is held.
     *
     * @sample samples.app.GameResources.getOrNull
     */
    public inline fun <reified T : Any> getOrNull(): T? = valueOfKey(typeKeyOf<T>()) as T?

    /**
     * Removes the resource of class [T] and returns it, or returns `null` if none was held.
     *
     * @sample samples.app.GameResources.getOrNull
     */
    public inline fun <reified T : Any> remove(): T? = removeValueOfKey(typeKeyOf<T>()) as T?

    /**
     * Returns `true` if a resource of class [T] is held.
     *
     * @sample samples.app.GameResources.getOrNull
     */
    public inline fun <reified T : Any> has(): Boolean = hasValueOfKey(typeKeyOf<T>())

    // The inline functions above go through these, so the map stays out of the published ABI.

    /** Returns the resource stored under [key], a [typeKeyOf] result, or `null`. */
    @PublishedApi
    internal fun valueOfKey(key: Any): Any? = values[key]

    /** Removes the resource stored under [key] and returns it, or returns `null`. */
    @PublishedApi
    internal fun removeValueOfKey(key: Any): Any? = values.remove(key)

    /** Returns `true` if a resource is stored under [key]. */
    @PublishedApi
    internal fun hasValueOfKey(key: Any): Boolean = values.containsKey(key)

    // Code compiled against an earlier klyph has the inline functions of then in it, which call these.

    /** Returns the resource stored under exactly [type], or `null`. */
    @PublishedApi
    internal fun valueOrNull(type: KClass<*>): Any? = valueOfKey(typeKeyOf(type))

    /** Removes the resource stored under exactly [type] and returns it, or returns `null`. */
    @PublishedApi
    internal fun removeValue(type: KClass<*>): Any? = removeValueOfKey(typeKeyOf(type))

    /** Returns `true` if a resource is stored under exactly [type]. */
    @PublishedApi
    internal fun hasValue(type: KClass<*>): Boolean = hasValueOfKey(typeKeyOf(type))

    override fun toString(): String = "Resources(size=$size)"
}
