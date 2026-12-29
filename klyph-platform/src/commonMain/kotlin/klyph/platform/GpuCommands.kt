package klyph.platform

import kotlin.jvm.JvmInline

/**
 * A copy pass that is being recorded. Uploads go here, before any render pass of the frame.
 */
@KlyphPlatformApi
@JvmInline
public value class CopyPass internal constructor(
    /** The address of the native pass. */
    internal val address: Long,
) {
    /** Finishes the pass. */
    public fun end() {
        platformEndCopyPass(address)
    }

    override fun toString(): String = "CopyPass"
}

/**
 * A render pass that is being recorded. Call [end] before recording anything else.
 */
@KlyphPlatformApi
@JvmInline
public value class RenderPass internal constructor(
    /** The address of the native pass. */
    internal val address: Long,
) {
    /** Finishes the pass. */
    public fun end() {
        platformEndRenderPass(address)
    }

    override fun toString(): String = "RenderPass"
}

/** Ends the copy pass at [pass]. */
internal expect fun platformEndCopyPass(pass: Long)

/** Ends the render pass at [pass]. */
internal expect fun platformEndRenderPass(pass: Long)
