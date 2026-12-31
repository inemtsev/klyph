package klyph.platform

import java.lang.reflect.Modifier
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * RegisterNatives, when the library loads, fails for a line of the C table that [Jni] has no
 * `external fun` for, but not for an `external fun` that the table lacks: that one would fail at
 * its first call. This test compares the two, so it fails for either.
 */
class JniRegistrationTest {
    @Test
    fun theTableAndTheExternalFunctionsAreTheSame() {
        val declared = Jni::class.java.declaredMethods
            .filter { Modifier.isNative(it.modifiers) }
            .map { method ->
                val parameters = method.parameterTypes.joinToString("", "(", ")") { signature(it) }
                method.name + parameters + signature(method.returnType)
            }
        val registered = Jni.registeredMethods().decodeToString().lines().filter { it.isNotEmpty() }
        assertEquals(emptyList(), declared - registered.toSet(), "External functions of Jni with no line in methods.h")
        assertEquals(emptyList(), registered - declared.toSet(), "Lines of methods.h with no external function in Jni")
    }

    /** Returns [type] as a JNI signature writes it, such as `[B` for a `ByteArray`. */
    private fun signature(type: Class<*>): String = when {
        type == Void.TYPE -> "V"
        type == java.lang.Boolean.TYPE -> "Z"
        type == Integer.TYPE -> "I"
        type == java.lang.Long.TYPE -> "J"
        type == java.lang.Float.TYPE -> "F"
        type == java.lang.Byte.TYPE -> "B"
        type.isArray -> "[" + signature(type.componentType)
        else -> "L" + type.name.replace('.', '/') + ";"
    }
}
