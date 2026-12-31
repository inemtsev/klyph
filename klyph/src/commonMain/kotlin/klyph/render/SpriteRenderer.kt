package klyph.render

import klyph.entity.Entity
import klyph.entity.Interpolated
import klyph.entity.PreviousTransform
import klyph.entity.Transform
import klyph.entity.World
import klyph.entity.WorldTransform
import klyph.entity.drawnTransform
import klyph.particle.appendParticles
import klyph.particle.countVisibleParticles
import klyph.particle.placeParticles
import klyph.particle.scratchParticles
import klyph.platform.BlendMode
import klyph.platform.BufferUsage
import klyph.platform.CommandBuffer
import klyph.platform.Cycle
import klyph.platform.GpuBuffer
import klyph.platform.GpuDevice
import klyph.platform.GpuShader
import klyph.platform.GraphicsPipeline
import klyph.platform.MappedFloats
import klyph.platform.RenderPass
import klyph.platform.Sampler
import klyph.platform.SamplerAddress
import klyph.platform.SamplerFilter
import klyph.platform.TextureFormat
import klyph.platform.TransferBuffer
import klyph.platform.beginCopyPass
import klyph.platform.bind
import klyph.platform.bindFragmentSampler
import klyph.platform.bindVertexStorageBuffer
import klyph.platform.createBuffer
import klyph.platform.createGraphicsPipeline
import klyph.platform.createSampler
import klyph.platform.createShader
import klyph.platform.createTransferBuffer
import klyph.platform.draw
import klyph.platform.map
import klyph.platform.pushVertexUniformUInt
import klyph.platform.pushVertexUniforms
import klyph.platform.release
import klyph.platform.unmap
import klyph.platform.uploadToBuffer
import klyph.platform.write
import klyph.render.generated.SpriteFragmentShader
import klyph.render.generated.SpriteVertexShader

/**
 * Draws every entity that has a [Transform] and a visible [Sprite], with one draw call per run of
 * sprites that share a texture. An entity in a hierarchy is drawn at its [WorldTransform], an
 * [Interpolated] entity between its last two fixed steps, and any other entity at its [Transform].
 *
 * Each frame has three steps so callers can time them: [extract] sorts the sprites by layer and
 * texture and writes one 64-byte record per sprite into mapped staging memory, [upload] copies
 * the records to a GPU storage buffer, and [draw] issues one draw of six vertices per sprite for
 * each run. The vertex shader finds each record from the run's first sprite, passed as a
 * uniform, and the vertex index; there are no vertex buffers. The shaders come from
 * `src/shaders/sprite.*.hlsl`, compiled by the `compileShaders` task.
 *
 * Inside `runApp` the engine also feeds it the glyphs of `Text` components and the quads of
 * `App.canvas`, some of them in [DrawSpace.BACKGROUND] or [DrawSpace.SCREEN]; the first sort
 * before every [DrawSpace.WORLD] record, the second after it, and both are drawn with the screen
 * projection, in screen units. Entity sprites are always in [DrawSpace.WORLD], and a sprite with a
 * [ParallaxLayer] is drawn once for each copy the view needs.
 *
 * Each texture is sampled with its own [Texture.filter] and [Texture.address]. The renderer holds
 * one sampler per combination of [SamplerFilter] and [SamplerAddress], four in all, and binds the
 * matching one with each run's texture.
 *
 * At most [capacity] sprites are drawn per frame; extra sprites are skipped. [ensureCapacity]
 * grows it. The renderer starts with room for [initialCapacity] sprites.
 *
 * @throws IllegalArgumentException if [initialCapacity] is not positive or above [MAX_CAPACITY].
 */
internal class SpriteRenderer(
    private val device: GpuDevice,
    colorFormat: TextureFormat,
    initialCapacity: Int = 1024,
) : AutoCloseable {
    init {
        require(initialCapacity > 0) { "Sprite capacity $initialCapacity is not positive." }
        require(initialCapacity <= MAX_CAPACITY) { "Sprite capacity $initialCapacity is above the maximum of $MAX_CAPACITY." }
    }

    /** Number of sprites [extract] writes at most. Grows through [ensureCapacity], which [extract] calls for each frame. */
    public var capacity: Int = initialCapacity
        private set

    private var storage: GpuBuffer = device.createBuffer(BufferUsage.STORAGE_READ, capacity * SPRITE_RECORD_BYTES)
    private var staging: TransferBuffer = device.createTransferBuffer(capacity * SPRITE_RECORD_BYTES)
    private val vertexShader: GpuShader = device.createShader(SpriteVertexShader)
    private val fragmentShader: GpuShader = device.createShader(SpriteFragmentShader)
    private val pipeline: GraphicsPipeline =
        device.createGraphicsPipeline(vertexShader, fragmentShader, colorFormat, BlendMode.ALPHA)
    private val linearClampSampler: Sampler = device.createSampler(SamplerFilter.LINEAR, SamplerAddress.CLAMP)
    private val nearestClampSampler: Sampler = device.createSampler(SamplerFilter.NEAREST, SamplerAddress.CLAMP)
    private val linearRepeatSampler: Sampler = device.createSampler(SamplerFilter.LINEAR, SamplerAddress.REPEAT)
    private val nearestRepeatSampler: Sampler = device.createSampler(SamplerFilter.NEAREST, SamplerAddress.REPEAT)

    private val order = SpriteOrder()

    /** The copies of the [ParallaxLayer] sprites of the frame being extracted, planned before any record is written. */
    private val parallax = ParallaxPlan()

    /** The cells in view of the `TileLayer`s of the frame being extracted, planned before any record is written. */
    private val tiles = TilePlan()

    /** CPU-side record buffer for scattered placement, flushed to [staging] in one sequential copy. */
    private var staged = FloatArray(0)

    /** Unsorted records of a frame whose guessed order was wrong; sized on first use. */
    private var scratch = FloatArray(0)

    /** The texture coordinates [tiledUv] computes for one sprite with a tile size, which [writeRecord] copies out. */
    private val tiledCoordinates = FloatArray(4)

    /** Live particles across visible emitters found by [prepare]. */
    private var visibleParticles = 0

    /** Extraction mode chosen from previous frames. */
    private val mode = SpriteExtractMode()

    /** Current extraction mode, exposed for tests. */
    internal val extractMode: Int get() = mode.current

    /** Number of sprites written by the last [extract]. */
    public var spriteCount: Int = 0
        private set

    /**
     * Grows [capacity] to at least [spriteCount] by doubling it, replacing the record buffers.
     * Does nothing if [spriteCount] already fits. The pipeline, shaders and samplers are kept.
     *
     * Work already submitted may still read the old buffers; the GPU device defers their release
     * until it is done with them.
     *
     * @throws IllegalArgumentException if [spriteCount] is negative or above [MAX_CAPACITY].
     */
    public fun ensureCapacity(spriteCount: Int) {
        require(spriteCount >= 0) { "Sprite count $spriteCount is less than zero." }
        require(spriteCount <= MAX_CAPACITY) { "Sprite count $spriteCount is above the maximum of $MAX_CAPACITY." }
        if (spriteCount <= capacity) return
        var grown = capacity
        while (grown < spriteCount) grown = if (grown > MAX_CAPACITY / 2) MAX_CAPACITY else grown * 2
        val newStorage = device.createBuffer(BufferUsage.STORAGE_READ, grown * SPRITE_RECORD_BYTES)
        val newStaging = try {
            device.createTransferBuffer(grown * SPRITE_RECORD_BYTES)
        } catch (e: Throwable) {
            device.release(newStorage)
            throw e
        }
        device.release(staging)
        device.release(storage)
        storage = newStorage
        staging = newStaging
        capacity = grown
    }

    /**
     * Writes a record for every visible sprite in [world] into staging memory, in draw order, and
     * returns how many were written. Sprites whose [Sprite.isVisible] is `false` are skipped.
     * Allocates nothing once its buffers have grown to the sprite count.
     *
     * Draw order is by [Sprite.layer], lowest first; within a layer, sprites are grouped by
     * texture, and keep their storage order inside a group, after the sprites that have a
     * [ParallaxLayer], which come first. Positions, rotations and scales come
     * from each entity's [WorldTransform] if it has one, which only entities with a parent do,
     * and from its [Transform] otherwise. Run [klyph.entity.propagateTransforms] first so the
     * world transforms are current; the engine does that before rendering.
     *
     * An [Interpolated] entity without a parent that has been through two fixed steps since it was
     * marked is drawn [fixedStepAlpha] of the way from its transform at the start of the last
     * fixed step to its current [Transform]: position and scale linearly, rotation the shorter
     * way round the circle. [fixedStepAlpha] is normally `Time.fixedStepAlpha`; the default of 1
     * draws the current transforms. It must be between 0 and 1.
     *
     * A sprite with a [Sprite.tileWidth] or [Sprite.tileHeight] gets texture coordinates that run
     * past 1, which its texture's repeating sampler wraps; see [Sprite].
     *
     * A sprite with a [ParallaxLayer] is placed as that component says, from [camera] as it is now,
     * clamped to its bounds and with its offset, and gets one record for each copy of it that
     * touches the view; the copies sort with the sprite, in its layer. Their records are written
     * before those of the ordinary sprites. Grows [capacity] first, to hold every sprite and copy,
     * so none is skipped unless there are more than [MAX_CAPACITY].
     *
     * Each visible `TileLayer` on an entity with a [Transform] gets one record for each non-empty
     * cell that touches [camera]'s view, written after the parallax copies and before the ordinary
     * sprites; the cells sort in the layer's sprite layer with its tile set's texture, so a layer
     * is one run when nothing else of its texture shares that sprite layer.
     *
     * @throws IllegalArgumentException if [fixedStepAlpha] is below 0 or above 1.
     * @throws IllegalStateException if a sprite with a tile size has a texture that does not repeat
     *   or a region that does not cover its whole texture, or a tile size is negative, or if a
     *   sprite's origin is infinite or not a number, or if a [ParallaxLayer] has a parent, a factor
     *   or repeat that is negative, infinite or not a number, or an anchor that is infinite or not a
     *   number, or if a `TileLayer` has a parent, a rotation or a scale that is not positive and
     *   finite. The message names the entity.
     */
    public fun extract(world: World, camera: Camera, fixedStepAlpha: Float = 1f): Int =
        extract(world, camera, fixedStepAlpha, null, null)

    /**
     * Writes the records of [world]'s sprites as the public [extract] does, followed by the quads
     * of [first] and then [second] when they are not `null`, all sorted together by space, layer
     * and texture, and returns how many were written in total.
     */
    internal fun extract(world: World, camera: Camera, fixedStepAlpha: Float, first: QuadBuffer?, second: QuadBuffer?): Int {
        require(fixedStepAlpha >= 0f && fixedStepAlpha <= 1f) { "Fixed step alpha $fixedStepAlpha is not between 0 and 1." }
        prepare(world, camera, fixedStepAlpha, first, second)
        val count = when (mode.current) {
            SpriteExtractMode.MODE_SORTED -> extractSorted(world, fixedStepAlpha, first, second)
            SpriteExtractMode.MODE_PLACED -> extractPlaced(world, fixedStepAlpha, first, second)
            else -> extractDirectScratch(world, fixedStepAlpha, first, second)
        }
        spriteCount = count
        return count
    }

    // Separate sorted and placed walks keep each function well below LLVM's inlining cutoff.
    private fun extractSorted(
        world: World,
        alpha: Float,
        first: QuadBuffer?,
        second: QuadBuffer?,
    ): Int {
        val limit = capacity
        val order = order
        order.begin()
        var count = 0
        val records = device.map(staging, Cycle.CYCLE)
        try {
            if (parallax.layerCount > 0) count = appendLayers(world, records, count, limit)
            if (tiles.layerCount > 0) count = appendTiles(records, count, limit)
            count = appendSpritesSorted(world, records, count, limit, alpha)
            if (first != null && first.count > 0) count = appendInOrder(first, records, count, limit)
            if (visibleParticles > 0) count = appendParticles(world, records, count, limit)
            if (second != null && second.count > 0) count = appendInOrder(second, records, count, limit)
            order.finish()
            if (!order.isSorted) {
                fillScratch(world, count, alpha, first, second)
                val staged = stagedFor(limit)
                scatter(staged, count)
                records.copyFrom(staged, 0, 0, count * SPRITE_RECORD_FLOATS)
            }
        } finally {
            device.unmap(staging, floatCount = count * SPRITE_RECORD_FLOATS)
        }
        mode.update(order.isSorted, predictionHeld = false)
        return count
    }

    /** Writes ordinary sprites straight into mapped staging memory in storage order. */
    private fun appendSpritesSorted(
        world: World,
        records: MappedFloats,
        count: Int,
        limit: Int,
        alpha: Float,
    ): Int {
        val order = order
        var written = count
        forEachSprite(world) { local, hierarchy, previous, sprite ->
            if (written < limit) {
                order.addWithoutPosition(sprite.layer, sprite.region.texture)
                writeRecord(
                    world, tiledCoordinates, written * SPRITE_RECORD_FLOATS, local, hierarchy, previous, alpha, sprite,
                ) { index, value -> records[index] = value }
                written++
            }
        }
        return written
    }

    private fun extractPlaced(
        world: World,
        alpha: Float,
        first: QuadBuffer?,
        second: QuadBuffer?,
    ): Int {
        val limit = capacity
        val records = stagedFor(limit)
        val order = order
        order.begin()
        var count = 0
        if (parallax.layerCount > 0) count = placeLayers(world, records, count, limit)
        if (tiles.layerCount > 0) count = placeTiles(records, count, limit)
        forEachSprite(world) { local, hierarchy, previous, sprite ->
            if (count < limit) {
                val position = order.place(sprite.layer, sprite.region.texture)
                // Out of range only when the guess is wrong, and then every record is rewritten.
                if (position < limit) {
                    writeRecord(
                        world, tiledCoordinates, position * SPRITE_RECORD_FLOATS, local, hierarchy, previous, alpha, sprite,
                    ) { index, value -> records[index] = value }
                }
                count++
            }
        }
        if (first != null && first.count > 0) count = appendPlaced(first, records, count, limit)
        if (visibleParticles > 0) count = world.placeParticles(order, records, count, limit)
        if (second != null && second.count > 0) count = appendPlaced(second, records, count, limit)
        order.finish()
        val held = order.predictionHeld
        if (!held) {
            fillScratch(world, count, alpha, first, second)
            scatter(records, count)
        }
        if (count > 0) device.write(staging, records, count * SPRITE_RECORD_FLOATS, Cycle.CYCLE)
        mode.update(order.isSorted, held)
        return count
    }

    private fun extractDirectScratch(
        world: World,
        alpha: Float,
        first: QuadBuffer?,
        second: QuadBuffer?,
    ): Int {
        val count = fillScratch(world, capacity, alpha, first, second)
        if (count > 0) {
            if (order.isSorted) {
                device.write(staging, scratch, count * SPRITE_RECORD_FLOATS, Cycle.CYCLE)
            } else {
                val records = stagedFor(capacity)
                scatter(records, count)
                device.write(staging, records, count * SPRITE_RECORD_FLOATS, Cycle.CYCLE)
            }
        }
        mode.update(order.isSorted, order.predictionHeld)
        return count
    }

    /**
     * Plans the copies of the [ParallaxLayer] sprites seen through [camera] with sprites blended
     * [alpha] of the way between fixed steps, then grows [capacity] to hold every record the frame
     * writes: each sprite, each extra copy of a layer's sprite, live particles and the quads of
     * [first] and [second].
     */
    private fun prepare(world: World, camera: Camera, alpha: Float, first: QuadBuffer?, second: QuadBuffer?) {
        parallax.update(world, camera, alpha)
        tiles.update(world, camera, alpha)
        visibleParticles = world.countVisibleParticles()
        val wanted = world.count(Sprite).toLong() + parallax.extraRecords + tiles.cellsInView +
            visibleParticles + (first?.count ?: 0) + (second?.count ?: 0)
        ensureCapacity(wanted.coerceAtMost(MAX_CAPACITY.toLong()).toInt())
    }

    /**
     * Adds the sprites of the [ParallaxLayer] entities, every copy, to the order as a frame
     * expected to be sorted and writes them at the next positions of [records], from [count] up
     * to [limit] records in all. Returns the new count. The ordinary sprites come after them.
     */
    private fun appendLayers(world: World, records: MappedFloats, count: Int, limit: Int): Int {
        val plan = parallax
        var written = count
        for (slot in 0 until plan.layerCount) {
            val copies = plan.copiesOf(slot)
            if (copies == 0 || written >= limit) continue
            val sprite = plan.fill(world, slot)
            val group = order.groupFor(sprite.layer, sprite.region.texture)
            for (copy in 0 until copies) {
                if (written >= limit) break
                order.addGroupWithoutPosition(group)
                plan.placeCopy(slot, copy)
                records.copyFrom(plan.template, written * SPRITE_RECORD_FLOATS, 0, SPRITE_RECORD_FLOATS)
                written++
            }
        }
        return written
    }

    /**
     * Adds the sprites of the [ParallaxLayer] entities, every copy, to the order as a frame
     * expected to repeat the last one's groups and writes each at its predicted position in
     * [records], from [count] up to [limit] records in all. Returns the new count.
     */
    private fun placeLayers(world: World, records: FloatArray, count: Int, limit: Int): Int {
        val plan = parallax
        var written = count
        for (slot in 0 until plan.layerCount) {
            val copies = plan.copiesOf(slot)
            if (copies == 0 || written >= limit) continue
            val sprite = plan.fill(world, slot)
            val group = order.groupFor(sprite.layer, sprite.region.texture)
            for (copy in 0 until copies) {
                if (written >= limit) break
                val position = order.placeGroup(group)
                plan.placeCopy(slot, copy)
                // Out of range only when the guess is wrong, and then every record is rewritten.
                if (position < limit) {
                    plan.template.copyInto(records, position * SPRITE_RECORD_FLOATS)
                }
                written++
            }
        }
        return written
    }

    /**
     * Adds the sprites of the [ParallaxLayer] entities, every copy, to the order with positions and
     * copies them into [scratch] from record [index] on, stopping at [count] records in all.
     * Returns the next record index.
     */
    private fun scratchLayers(world: World, scratch: FloatArray, index: Int, count: Int): Int {
        val plan = parallax
        var next = index
        for (slot in 0 until plan.layerCount) {
            val copies = plan.copiesOf(slot)
            if (copies == 0 || next >= count) continue
            val sprite = plan.fill(world, slot)
            val group = order.groupFor(sprite.layer, sprite.region.texture)
            for (copy in 0 until copies) {
                if (next >= count) break
                order.addGroup(group)
                plan.placeCopy(slot, copy)
                plan.template.copyInto(scratch, next * SPRITE_RECORD_FLOATS)
                next++
            }
        }
        return next
    }

    /** Writes the `TileLayer` cells in view into [records] in storage order via a contiguous staged copy. */
    private fun appendTiles(records: MappedFloats, count: Int, limit: Int): Int {
        val staged = stagedFor(limit)
        val plan = tiles
        val order = order
        var written = count
        for (slot in 0 until plan.layerCount) {
            if (written >= limit) break
            val layer = plan.layerOf(slot)
            val group = order.groupFor(layer.layer, layer.tileSet.sheet.texture)
            written = plan.writeLayer(slot, staged, written, limit) { index ->
                order.addGroupWithoutPosition(group)
                index
            }
        }
        if (written > count) {
            val start = count * SPRITE_RECORD_FLOATS
            records.copyFrom(staged, start, start, (written - count) * SPRITE_RECORD_FLOATS)
        }
        return written
    }

    /** Writes live particles into [records] in storage order via a contiguous staged copy. */
    private fun appendParticles(world: World, records: MappedFloats, count: Int, limit: Int): Int {
        val staged = stagedFor(limit)
        val written = world.appendParticles(order, staged, count, limit)
        if (written > count) {
            val start = count * SPRITE_RECORD_FLOATS
            records.copyFrom(staged, start, start, (written - count) * SPRITE_RECORD_FLOATS)
        }
        return written
    }

    /** Writes the `TileLayer` cells in view directly into [records] at their predicted positions. */
    private fun placeTiles(records: FloatArray, count: Int, limit: Int): Int {
        val plan = tiles
        val order = order
        var written = count
        for (slot in 0 until plan.layerCount) {
            if (written >= limit) break
            val layer = plan.layerOf(slot)
            val group = order.groupFor(layer.layer, layer.tileSet.sheet.texture)
            written = plan.writeLayer(slot, records, written, limit) { _ -> order.placeGroup(group) }
        }
        return written
    }

    /**
     * Adds the `TileLayer` cells in view to the order with positions and writes their records
     * directly into [scratch] from record [index] on, stopping at [count] records in all.
     */
    private fun scratchTiles(scratch: FloatArray, index: Int, count: Int): Int {
        val plan = tiles
        val order = order
        var next = index
        for (slot in 0 until plan.layerCount) {
            if (next >= count) break
            val layer = plan.layerOf(slot)
            val group = order.groupFor(layer.layer, layer.tileSet.sheet.texture)
            next = plan.writeLayer(slot, scratch, next, count) { current ->
                order.addGroup(group)
                current
            }
        }
        return next
    }

    /**
     * Adds the quads of [quads] to the order as a frame expected to be sorted and writes them at
     * the next positions of [records], from [count] up to [limit] records in all. Returns the new
     * count.
     */
    private fun appendInOrder(quads: QuadBuffer, records: MappedFloats, count: Int, limit: Int): Int {
        val take = minOf(quads.count, limit - count)
        if (take <= 0) return count
        val order = order
        var lastLayer = 0
        var lastTexture: Texture? = null
        var lastSpace: DrawSpace? = null
        var lastGroup = -1
        for (quad in 0 until take) {
            val layer = quads.layers[quad]
            val texture = quads.textureAt(quad)
            val space = quads.spaceAt(quad)
            if (texture !== lastTexture || layer != lastLayer || space !== lastSpace) {
                lastLayer = layer
                lastTexture = texture
                lastSpace = space
                lastGroup = order.groupFor(layer, texture, space)
            }
            order.addGroupWithoutPosition(lastGroup)
        }
        records.copyFrom(quads.records, count * SPRITE_RECORD_FLOATS, 0, take * SPRITE_RECORD_FLOATS)
        return count + take
    }

    /**
     * Adds the quads of [quads] to the order as a frame expected to repeat the last one's groups and
     * writes each at its predicted position in [records], from [count] up to [limit] records in
     * all. Returns the new count.
     */
    private fun appendPlaced(quads: QuadBuffer, records: FloatArray, count: Int, limit: Int): Int {
        val order = order
        val source = quads.records
        var written = count
        var lastLayer = 0
        var lastTexture: Texture? = null
        var lastSpace: DrawSpace? = null
        var lastGroup = -1
        for (quad in 0 until quads.count) {
            if (written >= limit) break
            val layer = quads.layers[quad]
            val texture = quads.textureAt(quad)
            val space = quads.spaceAt(quad)
            if (texture !== lastTexture || layer != lastLayer || space !== lastSpace) {
                lastLayer = layer
                lastTexture = texture
                lastSpace = space
                lastGroup = order.groupFor(layer, texture, space)
            }
            val position = order.placeGroup(lastGroup)
            // Out of range only when the guess is wrong, and then every record is rewritten.
            if (position < limit) {
                val from = quad * SPRITE_RECORD_FLOATS
                source.copyInto(records, position * SPRITE_RECORD_FLOATS, from, from + SPRITE_RECORD_FLOATS)
            }
            written++
        }
        return written
    }

    /**
     * Sorts up to [count] sprites of [world], then the quads of [first], particles and [second],
     * recording positions, and writes them to the scratch array in that order, blending
     * interpolated sprites by [alpha]. Returns the total number of records written.
     */
    private fun fillScratch(world: World, count: Int, alpha: Float, first: QuadBuffer?, second: QuadBuffer?): Int {
        val scratch = scratchFor(capacity)
        val order = order
        order.begin()
        var index = 0
        if (parallax.layerCount > 0) index = scratchLayers(world, scratch, index, count)
        if (tiles.layerCount > 0) index = scratchTiles(scratch, index, count)
        forEachSprite(world) { local, hierarchy, previous, sprite ->
            if (index < count) {
                order.add(sprite.layer, sprite.region.texture)
                writeRecord(
                    world, tiledCoordinates, index * SPRITE_RECORD_FLOATS, local, hierarchy, previous, alpha, sprite,
                ) { i, value -> scratch[i] = value }
                index++
            }
        }
        if (first != null && first.count > 0) index = scratchQuads(first, scratch, index, count)
        if (visibleParticles > 0) index = world.scratchParticles(order, scratch, index, count)
        if (second != null && second.count > 0) index = scratchQuads(second, scratch, index, count)
        order.finish()
        return index
    }

    /**
     * Adds the quads of [quads] to the order with positions and copies them into [scratch] from
     * record [index] on, stopping at [count] records in all. Returns the next record index.
     */
    private fun scratchQuads(quads: QuadBuffer, scratch: FloatArray, index: Int, count: Int): Int {
        val order = order
        val source = quads.records
        var next = index
        var lastLayer = 0
        var lastTexture: Texture? = null
        var lastSpace: DrawSpace? = null
        var lastGroup = -1
        for (quad in 0 until quads.count) {
            if (next >= count) break
            val layer = quads.layers[quad]
            val texture = quads.textureAt(quad)
            val space = quads.spaceAt(quad)
            if (texture !== lastTexture || layer != lastLayer || space !== lastSpace) {
                lastLayer = layer
                lastTexture = texture
                lastSpace = space
                lastGroup = order.groupFor(layer, texture, space)
            }
            order.addGroup(lastGroup)
            val from = quad * SPRITE_RECORD_FLOATS
            source.copyInto(scratch, next * SPRITE_RECORD_FLOATS, from, from + SPRITE_RECORD_FLOATS)
            next++
        }
        return next
    }

    /** Copies the first [count] records of the scratch array to their sorted positions in [records]. */
    private fun scatter(records: FloatArray, count: Int) {
        val scratch = scratch
        val order = order
        for (sprite in 0 until count) {
            val from = sprite * SPRITE_RECORD_FLOATS
            val to = order.claimPosition(sprite) * SPRITE_RECORD_FLOATS
            scratch.copyInto(records, to, from, from + SPRITE_RECORD_FLOATS)
        }
    }

    private fun stagedFor(sprites: Int): FloatArray {
        if (staged.size < sprites * SPRITE_RECORD_FLOATS) staged = FloatArray(sprites * SPRITE_RECORD_FLOATS)
        return staged
    }

    private fun scratchFor(sprites: Int): FloatArray {
        if (scratch.size < sprites * SPRITE_RECORD_FLOATS) scratch = FloatArray(sprites * SPRITE_RECORD_FLOATS)
        return scratch
    }

    /**
     * Calls [action] for every entity with a [Transform] and a visible [Sprite] that has no
     * [ParallaxLayer], in [Transform] storage order, with its [WorldTransform] or `null` if it has
     * none, and, only when it has no world transform, its [PreviousTransform] or `null` if it has
     * none. [appendLayers] and its two siblings write the entities that have a layer. Each of the
     * three lookups costs one sparse-array read per sprite, and none in a world with no component
     * of that type.
     */
    private inline fun forEachSprite(world: World, action: (Transform, WorldTransform?, PreviousTransform?, Sprite) -> Unit) {
        val worlds = world.storeOrNull(WorldTransform)?.takeIf { it.size > 0 }
        val previous = world.storeOrNull(PreviousTransform)?.takeIf { it.size > 0 }
        val layers = parallax.layerSlots
        if (previous == null) {
            if (worlds == null) {
                world.forEach(Transform, Sprite) { entity, local, sprite ->
                    if (sprite.isVisible && !hasLayer(layers, entity)) action(local, null, null, sprite)
                }
                return
            }
            val worldSparse = worlds.sparse
            val worldItems = worlds.items
            world.forEach(Transform, Sprite) { entity, local, sprite ->
                if (sprite.isVisible && !hasLayer(layers, entity)) {
                    val slot = worldSparse[entity.index]
                    action(local, if (slot >= 0) worldItems.itemAt<WorldTransform>(slot) else null, null, sprite)
                }
            }
            return
        }
        val previousSparse = previous.sparse
        val previousItems = previous.items
        if (worlds == null) {
            world.forEach(Transform, Sprite) { entity, local, sprite ->
                if (sprite.isVisible && !hasLayer(layers, entity)) {
                    val slot = previousSparse[entity.index]
                    action(local, null, if (slot >= 0) previousItems.itemAt<PreviousTransform>(slot) else null, sprite)
                }
            }
            return
        }
        val worldSparse = worlds.sparse
        val worldItems = worlds.items
        world.forEach(Transform, Sprite) { entity, local, sprite ->
            if (sprite.isVisible && !hasLayer(layers, entity)) {
                val index = entity.index
                val worldSlot = worldSparse[index]
                if (worldSlot >= 0) {
                    action(local, worldItems.itemAt<WorldTransform>(worldSlot), null, sprite)
                } else {
                    val slot = previousSparse[index]
                    action(local, null, if (slot >= 0) previousItems.itemAt<PreviousTransform>(slot) else null, sprite)
                }
            }
        }
    }

    /** Returns `true` if [entity] has a [ParallaxLayer], given the plan's map of them in [layers]; `null` means there are none. */
    @Suppress("NOTHING_TO_INLINE")
    private inline fun hasLayer(layers: IntArray?, entity: Entity): Boolean = layers != null && layers[entity.index] >= 0

    /**
     * Reads a store item without a type check. A non-reified cast is erased, so this skips the
     * check that `as WorldTransform` would emit on every sprite.
     */
    @Suppress("UNCHECKED_CAST", "NOTHING_TO_INLINE")
    private inline fun <T> Array<Any?>.itemAt(slot: Int): T = this[slot] as T

    /**
     * Records the copy of the extracted records into GPU memory, and of [fill]'s record when it
     * changed. Call before any render pass. Records no copy pass when there is nothing to copy.
     */
    public fun upload(commands: CommandBuffer, fill: VisibleFill? = null) {
        if (spriteCount == 0 && (fill == null || !fill.hasChanges)) return
        val pass = commands.beginCopyPass()
        if (spriteCount > 0) pass.uploadToBuffer(staging, storage, spriteCount * SPRITE_RECORD_BYTES, Cycle.CYCLE)
        fill?.upload(pass)
        pass.end()
    }

    /**
     * Draws the uploaded records into the current [pass]: one draw call per run of sprites that
     * share a texture, each with that texture bound with the sampler for its [Texture.filter] and
     * [Texture.address].
     * [fill], when given, is drawn first, through [screenProjection]. Then the
     * [DrawSpace.BACKGROUND] runs come, through [screenProjection], which maps screen units onto
     * the target, then the [DrawSpace.WORLD] runs through [worldProjection], the camera's, then the
     * [DrawSpace.SCREEN] runs through [screenProjection] again. All projections end in clip space,
     * so the pass's viewport, the whole target in pixels, turns them into pixels. Returns the number
     * of draw calls issued, one per run and one for [fill], and draws nothing if the last [extract]
     * found no sprites and there is no [fill].
     */
    internal fun draw(
        commands: CommandBuffer,
        pass: RenderPass,
        screenProjection: FloatArray,
        worldProjection: FloatArray,
        fill: VisibleFill?,
    ): Int {
        if (spriteCount == 0 && fill == null) return 0
        val order = order
        pass.bind(pipeline)
        var calls = 0
        val fillTexture = fill?.texture
        if (fill != null && fillTexture != null) {
            commands.pushVertexUniforms(0, screenProjection)
            fill.draw(commands, pass, samplerFor(fillTexture))
            calls = 1
        }
        if (spriteCount > 0) {
            pass.bindVertexStorageBuffer(0, storage)
            val firstWorld = order.firstWorldRun
            val firstScreen = order.firstScreenRun
            var boundTexture: Texture? = null
            if (firstWorld > 0) {
                commands.pushVertexUniforms(0, screenProjection)
                boundTexture = drawRuns(commands, pass, 0, firstWorld, boundTexture)
            }
            if (firstWorld < firstScreen) {
                commands.pushVertexUniforms(0, worldProjection)
                boundTexture = drawRuns(commands, pass, firstWorld, firstScreen, boundTexture)
            }
            if (firstScreen < order.runCount) {
                commands.pushVertexUniforms(0, screenProjection)
                drawRuns(commands, pass, firstScreen, order.runCount, boundTexture)
            }
            calls += order.runCount
        }
        return calls
    }

    /** Issues one draw call for each run from [from] until [until] with the matrix already pushed to slot 0. */
    private fun drawRuns(
        commands: CommandBuffer,
        pass: RenderPass,
        from: Int,
        until: Int,
        initialTexture: Texture?,
    ): Texture? {
        val order = order
        var boundTexture = initialTexture
        // Each run draws from vertex 0 and passes its first sprite as a uniform: SDL_GPU does not
        // promise that a draw's first vertex reaches SV_VertexID on every backend (D3D12 drops it).
        for (run in from until until) {
            commands.pushVertexUniformUInt(1, order.runFirst(run))
            val texture = order.runTexture(run)
            if (texture !== boundTexture) {
                pass.bindFragmentSampler(0, texture.handle, samplerFor(texture))
                boundTexture = texture
            }
            pass.draw(order.runSize(run) * 6)
        }
        return boundTexture
    }

    /** Returns the sampler for [texture]'s [Texture.filter] and [Texture.address]. */
    private fun samplerFor(texture: Texture): Sampler = when (texture.address) {
        SamplerAddress.CLAMP -> if (texture.filter == SamplerFilter.NEAREST) nearestClampSampler else linearClampSampler
        SamplerAddress.REPEAT -> if (texture.filter == SamplerFilter.NEAREST) nearestRepeatSampler else linearRepeatSampler
    }

    override fun close() {
        device.release(pipeline)
        device.release(vertexShader)
        device.release(fragmentShader)
        device.release(linearClampSampler)
        device.release(nearestClampSampler)
        device.release(linearRepeatSampler)
        device.release(nearestRepeatSampler)
        device.release(staging)
        device.release(storage)
    }

    /** Returns `SpriteRenderer(capacity=1024, sprites=100, runs=2)`. The format may change. */
    override fun toString(): String = "SpriteRenderer(capacity=$capacity, sprites=$spriteCount, runs=${order.runCount})"

    /** Holds [MAX_CAPACITY]. */
    public companion object {
        /** The largest [capacity] a renderer supports: the most records whose bytes fit in an `Int`. */
        public const val MAX_CAPACITY: Int = Int.MAX_VALUE / SPRITE_RECORD_BYTES
    }
}

/**
 * Tracks which extraction path [SpriteRenderer] uses on the next frame: [MODE_SORTED] when
 * sprites arrived in draw order, [MODE_PLACED] when group starts repeat across frames, or
 * [MODE_SCRATCH] when group starts shift every frame so speculative placement would miss.
 */
internal class SpriteExtractMode {
    var current: Int = MODE_SORTED
        private set
    private var placeMisses = 0

    fun update(isSorted: Boolean, predictionHeld: Boolean) {
        when {
            isSorted -> {
                current = MODE_SORTED
                placeMisses = 0
            }
            current == MODE_SORTED -> {
                current = MODE_PLACED
                placeMisses = 0
            }
            predictionHeld -> {
                current = MODE_PLACED
                placeMisses = 0
            }
            current == MODE_PLACED -> {
                if (++placeMisses >= SCRATCH_FALLBACK_MISSES) current = MODE_SCRATCH
            }
        }
    }

    override fun toString(): String = "SpriteExtractMode(current=$current, placeMisses=$placeMisses)"

    internal companion object {
        const val MODE_SORTED = 0
        const val MODE_PLACED = 1
        const val MODE_SCRATCH = 2
        const val SCRATCH_FALLBACK_MISSES = 2
    }
}

/**
 * Writes the record of [sprite], a sprite of [world], through [set] and [setBits], starting at
 * slot [base], placed where [drawnTransform] puts an entity with these [local], [hierarchy] and
 * [previous] transforms at [alpha]. A sprite with a tile size takes its texture coordinates from
 * [tiledUv] through the scratch [tiledCoordinates]. The sprite's origin goes into the last two
 * floats of the size row, mirrored on an axis the sprite flips, so that a flip mirrors the picture
 * about the origin. An origin that is infinite or not a number fails through [checkOrigin].
 */
internal inline fun writeRecord(
    world: World,
    tiledCoordinates: FloatArray,
    base: Int,
    local: Transform,
    hierarchy: WorldTransform?,
    previous: PreviousTransform?,
    alpha: Float,
    sprite: Sprite,
    set: (Int, Float) -> Unit,
) {
    drawnTransform(local, hierarchy, previous, alpha) { x, y, rotation, scaleX, scaleY ->
        val originX = sprite.originX
        val originY = sprite.originY
        if (!(originX.isFinite() && originY.isFinite())) sprite.checkOrigin(world)
        val isFlippedX = sprite.isFlippedX
        val isFlippedY = sprite.isFlippedY
        val u0: Float
        val v0: Float
        val u1: Float
        val v1: Float
        if (sprite.tileWidth == 0f && sprite.tileHeight == 0f) {
            val region = sprite.region
            if (isFlippedX) {
                u0 = region.u1
                u1 = region.u0
            } else {
                u0 = region.u0
                u1 = region.u1
            }
            if (isFlippedY) {
                v0 = region.v1
                v1 = region.v0
            } else {
                v0 = region.v0
                v1 = region.v1
            }
        } else {
            // A sprite with a tile size is rare, so its coordinates come from a call and the path above stays as it was.
            sprite.tiledUv(world, tiledCoordinates)
            u0 = tiledCoordinates[0]
            v0 = tiledCoordinates[1]
            u1 = tiledCoordinates[2]
            v1 = tiledCoordinates[3]
        }
        val width = sprite.width * scaleX
        val height = sprite.height * scaleY
        val color = sprite.color
        val red = color.red
        val green = color.green
        val blue = color.blue
        val colorAlpha = color.alpha
        set(base, x)
        set(base + 1, y)
        set(base + 2, rotation)
        set(base + 3, 0f)
        set(base + 4, width)
        set(base + 5, height)
        // A flip swaps the texture coordinates of the corners, which mirrors the picture inside the quad.
        // For it to mirror about the origin and not about the middle of the quad, the quad has to sit
        // mirrored too, so a flipped axis records 1 minus its origin.
        set(base + 6, if (isFlippedX) 1f - originX else originX)
        set(base + 7, if (isFlippedY) 1f - originY else originY)
        set(base + 8, u0)
        set(base + 9, v0)
        set(base + 10, u1)
        set(base + 11, v1)
        set(base + 12, red)
        set(base + 13, green)
        set(base + 14, blue)
        set(base + 15, colorAlpha)
    }
}
