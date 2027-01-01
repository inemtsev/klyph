package com.eventslooped.klyph.dokka

import org.jetbrains.dokka.base.testApi.testRunner.BaseAbstractTest
import org.jetbrains.dokka.model.DClasslike
import org.jetbrains.dokka.model.DEnum
import org.jetbrains.dokka.model.DModule
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Runs Dokka over a few lines of Kotlin. Dokka finds the plugin on the test classpath through
 * `META-INF/services`, as it finds it on the dokkaPlugin classpath, so these tests also fail if
 * that registration is lost.
 */
class InheritedKotlinMembersFilterTest : BaseAbstractTest() {
    private val configuration = dokkaConfiguration {
        sourceSets {
            sourceSet {
                sourceRoots = listOf("src/main/kotlin")
                // The standard library the sources are read against.
                classpath = listOf(File(Unit::class.java.protectionDomain.codeSource.location.toURI()).path)
            }
        }
    }

    private val sources = """
        /src/main/kotlin/Sources.kt
        package example

        enum class Side(val sign: Int) { LEFT(-1), RIGHT(1) }

        interface Labelled {
            val label: String get() = "label"
        }

        class Sign : Labelled {
            override fun toString(): String = "Sign"
        }

        class SignException(message: String) : RuntimeException(message)

        class LabelledException(override val message: String) : RuntimeException()

        class Signs : AbstractList<Sign>() {
            override val size: Int get() = 0

            override fun get(index: Int): Sign = throw IndexOutOfBoundsException("Index ${'$'}index is out of bounds for size 0.")
        }
    """.trimIndent()

    @Test
    fun `drops an enum's inherited name and ordinal and keeps its own property`() = documented { module ->
        val side = module.classlike("Side") as DEnum
        // entries is the enum's own, which Kotlin generates.
        assertEquals(listOf("entries", "sign"), side.propertyNames())
        assertEquals(listOf("LEFT", "RIGHT"), side.entries.map { it.name })
        for (entry in side.entries) {
            assertEquals(listOf("sign"), entry.properties.map { it.name }.sorted())
        }
    }

    @Test
    fun `drops an exception's inherited message and cause`() = documented { module ->
        assertEquals(emptyList(), module.classlike("SignException").propertyNames())
    }

    @Test
    fun `keeps an exception's overridden message and drops its inherited cause`() = documented { module ->
        assertEquals(listOf("message"), module.classlike("LabelledException").propertyNames())
    }

    @Test
    fun `keeps the members a list inherits from kotlin collections`() = documented { module ->
        val signs = module.classlike("Signs")
        assertEquals(listOf("size"), signs.propertyNames())
        val functions = signs.functions.map { it.name }
        for (inherited in listOf("contains", "indexOf", "isEmpty")) {
            assertEquals(true, inherited in functions, "$inherited is missing from $functions.")
        }
    }

    @Test
    fun `keeps a member inherited from the project's own interface`() = documented { module ->
        assertEquals(listOf("label"), module.classlike("Sign").propertyNames())
    }

    @Test
    fun `keeps an overridden toString`() = documented { module ->
        assertEquals(listOf("toString"), module.classlike("Sign").functions.map { it.name })
    }

    private fun documented(assertions: (DModule) -> Unit) {
        var ran = false
        testInline(sources, configuration) {
            documentablesTransformationStage = { module ->
                assertions(module)
                ran = true
            }
        }
        assertEquals(true, ran, "Dokka never reached the transformed documentables.")
    }

    private fun DModule.classlike(name: String): DClasslike =
        packages.flatMap { it.classlikes }.single { it.name == name }

    private fun DClasslike.propertyNames(): List<String> = properties.map { it.name }.sorted()
}
