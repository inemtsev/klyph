package klyph

import kotlin.reflect.KClass

@PublishedApi
internal actual inline fun <reified T : Any> typeKeyOf(): Any = T::class

internal actual fun runtimeTypeKeyOf(value: Any): Any = value::class

internal actual fun typeKeyOf(type: KClass<*>): Any = type
