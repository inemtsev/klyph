package com.eventslooped.klyph.dokka

import org.jetbrains.dokka.base.DokkaBase
import org.jetbrains.dokka.plugability.DokkaPlugin
import org.jetbrains.dokka.plugability.DokkaPluginApiPreview
import org.jetbrains.dokka.plugability.PluginApiPreviewAcknowledgement

/**
 * klyph's Dokka plugin, which Dokka finds through `META-INF/services`.
 *
 * It registers [InheritedKotlinMembersFilter] before Dokka merges a module's source sets.
 */
class KlyphDokkaPlugin : DokkaPlugin() {
    val inheritedKotlinMembersFilter by extending {
        plugin<DokkaBase>().preMergeDocumentableTransformer providing ::InheritedKotlinMembersFilter
    }

    @DokkaPluginApiPreview
    override fun pluginApiPreviewAcknowledgement() = PluginApiPreviewAcknowledgement
}
