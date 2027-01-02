package klyph

import kotlin.reflect.KClass

@PublishedApi
internal actual inline fun <reified T : Any> typeKeyOf(): Any = T::class.java

internal actual fun runtimeTypeKeyOf(value: Any): Any = value.javaClass

// The boxed class, which a value's own class and a reified T are: Int::class.java alone is the primitive int.
internal actual fun typeKeyOf(type: KClass<*>): Any = type.javaObjectType
