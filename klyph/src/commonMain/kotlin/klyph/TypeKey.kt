package klyph

import kotlin.reflect.KClass

/**
 * Returns the key that `Resources` and `Events` file the class [T] under. On the JVM it is the Java
 * `Class`, which costs nothing to obtain, where `T::class` makes a new object on every use.
 */
@PublishedApi
internal expect inline fun <reified T : Any> typeKeyOf(): Any

/** Returns the key of the runtime class of [value], equal to the key of that class by name. */
internal expect fun runtimeTypeKeyOf(value: Any): Any

/** Returns the key of [type], for the calls that name a class with a [KClass]. */
internal expect fun typeKeyOf(type: KClass<*>): Any
