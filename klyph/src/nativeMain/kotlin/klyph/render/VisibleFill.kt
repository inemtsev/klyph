package klyph.render

import klyph.math.Rect
import klyph.platform.BufferUsage
import klyph.platform.CommandBuffer
import klyph.platform.CopyPass
import klyph.platform.Cycle
import klyph.platform.GpuBuffer
import klyph.platform.GpuDevice
import klyph.platform.RenderPass
import klyph.platform.Sampler
import klyph.platform.TransferBuffer
import klyph.platform.bindFragmentSampler
import klyph.platform.bindVertexStorageBuffer
import klyph.platform.createBuffer
import klyph.platform.createTransferBuffer
import klyph.platform.draw
import klyph.platform.pushVertexUniformUInt
import klyph.platform.release
import klyph.platform.uploadToBuffer
import klyph.platform.write
import klyph.platform.Color

/**
 * The quad that paints the clear color over the part of the window a game sees when black bars
 * cover the rest, as with [ScaleMode.FIT] and [ScaleMode.INTEGER]. The frame clears to black, and
 * this quad, drawn first under the scissor of the visible area, gives that area the game's color.
 *
 * It keeps its one sprite record in a GPU buffer of its own and uploads it only when the area, the
 * color or the white texel changes, so a steady frame costs one draw and no copy.
 */
internal class VisibleFill(private val device: GpuDevice) : AutoCloseable {
    private val record = FloatArray(SPRITE_RECORD_FLOATS)
    private var staging: TransferBuffer? = null
    private var storage: GpuBuffer? = null

    /** Whether [record] has changed since it was last uploaded. */
    private var isStale = true

    /** Whether [upload] has a changed record to copy, which is so only after a [set] that changed it. */
    val hasChanges: Boolean
        get() = isStale && staging != null

    /** The texture of the white texel the quad shows, set by [set]. */
    var texture: Texture? = null
        private set

    /**
     * Makes the quad cover [area], in screen units, with a margin the scissor cuts off, showing
     * [region], one white texel, tinted by [color] made opaque, and writes the record into the
     * staging buffer when it changed. Call it before the frame's copy pass.
     */
    fun set(area: Rect, color: Color, region: TextureRegion) {
        if (texture !== region.texture) {
            texture = region.texture
            isStale = true
        }
        put(0, area.x - MARGIN)
        put(1, area.y - MARGIN)
        put(INDEX_WIDTH, area.width + 2f * MARGIN)
        put(INDEX_HEIGHT, area.height + 2f * MARGIN)
        put(INDEX_U0, region.u0)
        put(INDEX_U0 + 1, region.v0)
        put(INDEX_U0 + 2, region.u1)
        put(INDEX_U0 + 3, region.v1)
        put(INDEX_COLOR, color.red)
        put(INDEX_COLOR + 1, color.green)
        put(INDEX_COLOR + 2, color.blue)
        put(INDEX_COLOR + 3, 1f)
        if (!isStale) return
        val buffer = staging ?: device.createTransferBuffer(SPRITE_RECORD_BYTES).also { staging = it }
        device.write(buffer, record, SPRITE_RECORD_FLOATS)
    }

    /** Records the copy of a changed record into its GPU buffer in [pass]; does nothing when it has not changed. */
    fun upload(pass: CopyPass) {
        if (!isStale) return
        val source = staging ?: return
        val destination = storage ?: device.createBuffer(BufferUsage.STORAGE_READ, SPRITE_RECORD_BYTES).also { storage = it }
        pass.uploadToBuffer(source, destination, SPRITE_RECORD_BYTES, Cycle.CYCLE)
        isStale = false
    }

    /**
     * Draws the quad into [pass] with the sprite pipeline already bound and the screen projection
     * already pushed, sampling [texture] through [sampler]. It binds its own buffer as vertex
     * storage buffer 0, so the caller binds the sprite records again afterwards. Does nothing before
     * the first [upload].
     */
    fun draw(commands: CommandBuffer, pass: RenderPass, sampler: Sampler) {
        val buffer = storage ?: return
        val white = texture ?: return
        pass.bindVertexStorageBuffer(0, buffer)
        commands.pushVertexUniformUInt(1, 0)
        pass.bindFragmentSampler(0, white.handle, sampler)
        pass.draw(QUAD_VERTICES)
    }

    /** Sets float [index] of the record to [value], noting a change. */
    private fun put(index: Int, value: Float) {
        if (record[index] != value) {
            record[index] = value
            isStale = true
        }
    }

    override fun close() {
        staging?.let { device.release(it) }
        storage?.let { device.release(it) }
        staging = null
        storage = null
    }

    override fun toString(): String =
        "VisibleFill(x=${record[0]}, y=${record[1]}, width=${record[INDEX_WIDTH]}, height=${record[INDEX_HEIGHT]})"

    private companion object {
        /** How far past the visible area the quad reaches on each side, in screen units, so no edge pixel is left uncovered. */
        const val MARGIN = 1f
        const val INDEX_WIDTH = 4
        const val INDEX_HEIGHT = 5
        const val INDEX_U0 = 8
        const val INDEX_COLOR = 12
        const val QUAD_VERTICES = 6
    }
}
