package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Holds the shrinker rules in the jar to the names they protect, since a rule for a class that was
 * renamed keeps nothing and says nothing. Whether a shrinker reads them needs an Android build.
 */
class KeepRulesTest {
    private val rules = assertNotNull(javaClass.getResource("/META-INF/proguard/klyph-platform.pro")).readText()

    /** The members each `-keep class` rule names, by class. */
    private val kept: Map<String, String> =
        Regex("""^-keep class (\S+) \{ (.*) }$""", RegexOption.MULTILINE).findAll(rules)
            .associate { it.groupValues[1] to it.groupValues[2] }

    @Test
    fun theFunctionsOfJniAreKept() {
        assertEquals("native <methods>;", kept[Jni::class.java.name])
    }

    @Test
    fun theMethodsCalledFromCExistAndAreKept() {
        assertEquals("void render(int);", kept[AudioCallback::class.java.name])
        assertEquals(Void.TYPE, AudioCallback::class.java.getMethod("render", Integer.TYPE).returnType)
        assertEquals("void deliver(int);", kept[LifecycleWatch::class.java.name])
        assertEquals(Void.TYPE, LifecycleWatch::class.java.getMethod("deliver", Integer.TYPE).returnType)
    }

    /** RegisterNatives compares whole signatures, so a class of klyph's in one, or in an array in one, must keep its name. */
    @Test
    fun everyClassInASignatureIsKept() {
        val named = Class.forName("klyph.platform.Jni", false, javaClass.classLoader).declaredMethods
            .filter { java.lang.reflect.Modifier.isNative(it.modifiers) }
            .flatMap { it.parameterTypes.toList() + it.returnType }
            .map { type -> generateSequence(type) { it.componentType }.last() }
            .filter { it.name.startsWith("klyph.") }
        assertTrue(named.isNotEmpty())
        for (type in named) assertTrue(type.name in kept, "No rule keeps ${type.name}.")
    }
}
