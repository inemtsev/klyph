package com.eventslooped.klyph.dokka

import org.jetbrains.dokka.base.transformers.documentables.SuppressedByConditionDocumentableFilterTransformer
import org.jetbrains.dokka.model.Documentable
import org.jetbrains.dokka.model.InheritedMember
import org.jetbrains.dokka.model.properties.WithExtraProperties
import org.jetbrains.dokka.plugability.DokkaContext

/**
 * Drops the members a type inherits, without overriding them, from the Kotlin standard library's
 * package `kotlin`, such as `name` and `ordinal` on every enum and `message` and `cause` on every
 * exception. The engine's modules are common code, so Dokka shows these as `expect val`, which
 * tells a reader nothing.
 *
 * Members a type declares or overrides stay, and so do members inherited from the project's own
 * types, which Dokka's `suppressInheritedMembers` would drop too. Members declared in subpackages
 * such as `kotlin.collections` also stay: on a type that is a collection they are how it is used.
 *
 * A member is dropped when both hold: Dokka records it as inherited, and its own declaration is in
 * `kotlin`. The package of the type it was inherited from cannot stand in for the second: for an
 * enum's `name` and `ordinal` Dokka records the enum itself as that type.
 */
class InheritedKotlinMembersFilter(context: DokkaContext) :
    SuppressedByConditionDocumentableFilterTransformer(context) {

    override fun shouldBeSuppressed(d: Documentable): Boolean {
        // Every documentable with extra properties keys them by a Documentable type.
        @Suppress("UNCHECKED_CAST")
        val extra = (d as? WithExtraProperties<Documentable>)?.extra ?: return false
        // Null for each source set in which the type declares the member itself.
        val inheritedFrom = extra[InheritedMember]?.inheritedFrom?.values.orEmpty()
        val isInherited = inheritedFrom.isNotEmpty() && inheritedFrom.all { it != null }
        return isInherited && d.dri.packageName == "kotlin"
    }
}
