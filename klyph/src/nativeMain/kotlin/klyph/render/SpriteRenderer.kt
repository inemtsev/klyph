package klyph.render

import klyph.entity.Entity
import klyph.entity.Interpolated
import klyph.entity.PreviousTransform
import klyph.entity.Transform
import klyph.entity.World
import klyph.entity.WorldTransform
import klyph.entity.drawnTransform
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
import klyph.platform.pushVertexUniforms
import klyph.platform.release
import klyph.platform.unmap
import klyph.platform.uploadToBuffer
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
 * before every [DrawSpace.WORLD] record, the second after it, and both are drawn with a
 * projection in points. Entity sprites are always in [DrawSpace.WORLD], and a sprite with a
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

    /**
     * The vertex uniform block of `sprite.vert.hlsl`: the view-projection matrix in floats 0-15,
     * then the run's first sprite as the bits of a `uint` in float 16, then three floats of
     * padding to a multiple of 16 bytes.
     */
    private val uniforms = FloatArray(UNIFORM_FLOATS)
    private val order = SpriteOrder()

    /** The copies of the [ParallaxLayer] sprites of the frame being extracted, planned before any record is written. */
    private val parallax = ParallaxPlan()

    /** The cells in view of the `TileLayer`s of the frame being extracted, planned before any record is written. */
    private val tiles = TilePlan()

    /** Unsorted records of a frame whose guessed order was wrong; sized on first use. */
    private var scratch = FloatArray(0)

    /** The texture coordinates [tiledUv] computes for one sprite with a tile size, which [writeRecord] copies out. */
    private val tiledCoordinates = FloatArray(4)

    /**
     * Whether the last frame's sprites were already in draw order. If so, this frame is guessed
     * to be in order too; if not, it is guessed to have the last frame's groups.
     */
    private var expectSorted = true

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
    // One branch per kind of planned record keeps the walks below as fast as before: folding the parallax copies and
    // the tile cells into one call behind one flag made the 100000-sprite extract five times slower.
    @Suppress("CyclomaticComplexMethod")
    internal fun extract(world: World, camera: Camera, fixedStepAlpha: Float, first: QuadBuffer?, second: QuadBuffer?): Int {
        require(fixedStepAlpha >= 0f && fixedStepAlpha <= 1f) { "Fixed step alpha $fixedStepAlpha is not between 0 and 1." }
        prepare(world, camera, fixedStepAlpha, first, second)
        // One walk over the world finds each sprite's group and writes its record, using a guess
        // from the previous frame. If that frame came out in draw order, this one most likely is
        // too: records are written in storage order and no group is stored per sprite. Otherwise
        // the previous frame's groups most likely repeat, so each record goes straight to the
        // position it had in that frame's sort. A wrong guess costs a second walk that writes to
        // a scratch array, then a copy of each record to its sorted position.
        val limit = capacity
        val order = order
        val alpha = fixedStepAlpha
        order.begin()
        var count = 0
        val records = device.map(staging, Cycle.CYCLE)
        try {
            // The sprites with a ParallaxLayer go first, and only when there are some: a call here that found
            // nothing to do still made the optimizer slow the walks below by about 40% at 100000 sprites.
            val guessHeld = if (expectSorted) {
                if (parallax.layerCount > 0) count = appendLayers(world, records, count, limit)
                if (tiles.layerCount > 0) count = appendTiles(records, count, limit)
                forEachSprite(world) { local, hierarchy, previous, sprite ->
                    if (count < limit) {
                        order.addWithoutPosition(sprite.layer, sprite.region.texture)
                        writeRecord(
                            world, tiledCoordinates, count * SPRITE_RECORD_FLOATS, local, hierarchy, previous, alpha, sprite,
                        ) { index, value -> records.set(index, value) }
                        count++
                    }
                }
                if (first != null) count = appendInOrder(first, records, count, limit)
                if (second != null) count = appendInOrder(second, records, count, limit)
                order.finish()
                order.isSorted
            } else {
                if (parallax.layerCount > 0) count = placeLayers(world, records, count, limit)
                if (tiles.layerCount > 0) count = placeTiles(records, count, limit)
                forEachSprite(world) { local, hierarchy, previous, sprite ->
                    if (count < limit) {
                        val position = order.place(sprite.layer, sprite.region.texture)
                        // Out of range only when the guess is wrong, and then every record is rewritten.
                        if (position < limit) {
                            writeRecord(
                                world, tiledCoordinates, position * SPRITE_RECORD_FLOATS, local, hierarchy, previous, alpha, sprite,
                            ) { index, value -> records.set(index, value) }
                        }
                        count++
                    }
                }
                if (first != null) count = appendPlaced(first, records, count, limit)
                if (second != null) count = appendPlaced(second, records, count, limit)
                order.finish()
                order.predictionHeld
            }
            if (!guessHeld) {
                fillScratch(world, count, alpha, first, second)
                scatter(records, count)
            }
        } finally {
            device.unmap(staging)
        }
        expectSorted = order.isSorted
        spriteCount = count
        return count
    }

    /**
     * Plans the copies of the [ParallaxLayer] sprites seen through [camera] with sprites blended
     * [alpha] of the way between fixed steps, then grows [capacity] to hold every record the frame
     * writes: each sprite, each extra copy of a layer's sprite and the quads of [first] and [second].
     */
    private fun prepare(world: World, camera: Camera, alpha: Float, first: QuadBuffer?, second: QuadBuffer?) {
        parallax.update(world, camera, alpha)
        tiles.update(world, camera, alpha)
        val wanted = world.count(Sprite).toLong() + parallax.extraRecords + tiles.cellsInView + (first?.count ?: 0) + (second?.count ?: 0)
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
                copyRecord(plan.template, 0, written * SPRITE_RECORD_FLOATS) { index, value -> records.set(index, value) }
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
    private fun placeLayers(world: World, records: MappedFloats, count: Int, limit: Int): Int {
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
                    copyRecord(plan.template, 0, position * SPRITE_RECORD_FLOATS) { index, value -> records.set(index, value) }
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

    /** Writes the `TileLayer` cells in view as [appendLayers] writes the parallax copies, and returns the new count. */
    private fun appendTiles(records: MappedFloats, count: Int, limit: Int): Int =
        writeTiles(records, count, limit) { group, index ->
            order.addGroupWithoutPosition(group)
            index
        }

    /** Writes the `TileLayer` cells in view as [placeLayers] writes the parallax copies, and returns the new count. */
    private fun placeTiles(records: MappedFloats, count: Int, limit: Int): Int =
        writeTiles(records, count, limit) { group, _ -> order.placeGroup(group) }

    /**
     * Writes the records of the `TileLayer` cells in view at the positions [positionOf] gives, from
     * [count] up to [limit] records in all, and returns the new count. [positionOf] adds each cell
     * to the order with its group and returns where its record goes, given the next index in
     * storage order; a position past [limit] is skipped, as only a wrong guess makes one.
     */
    private inline fun writeTiles(records: MappedFloats, count: Int, limit: Int, positionOf: (group: Int, index: Int) -> Int): Int {
        val plan = tiles
        var written = count
        for (slot in 0 until plan.layerCount) {
            if (written >= limit) break
            val layer = plan.layerOf(slot)
            val group = order.groupFor(layer.layer, layer.tileSet.sheet.texture)
            plan.begin(slot)
            while (written < limit && plan.next()) {
                val position = positionOf(group, written)
                if (position < limit) {
                    copyRecord(plan.template, 0, position * SPRITE_RECORD_FLOATS) { index, value -> records.set(index, value) }
                }
                written++
            }
        }
        return written
    }

    /**
     * Adds the `TileLayer` cells in view to the order with positions and copies their records into
     * [scratch] from record [index] on, stopping at [count] records in all. Returns the next index.
     */
    private fun scratchTiles(scratch: FloatArray, index: Int, count: Int): Int {
        val plan = tiles
        var next = index
        for (slot in 0 until plan.layerCount) {
            if (next >= count) break
            val layer = plan.layerOf(slot)
            val group = order.groupFor(layer.layer, layer.tileSet.sheet.texture)
            plan.begin(slot)
            while (next < count && plan.next()) {
                order.addGroup(group)
                plan.template.copyInto(scratch, next * SPRITE_RECORD_FLOATS)
                next++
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
        val order = order
        val source = quads.records
        var written = count
        for (quad in 0 until quads.count) {
            if (written >= limit) break
            order.addGroupWithoutPosition(order.groupFor(quads.layers[quad], quads.textureAt(quad), quads.spaceAt(quad)))
            copyRecord(source, quad * SPRITE_RECORD_FLOATS, written * SPRITE_RECORD_FLOATS) { index, value -> records.set(index, value) }
            written++
        }
        return written
    }

    /**
     * Adds the quads of [quads] to the order as a frame expected to repeat the last one's groups and
     * writes each at its predicted position in [records], from [count] up to [limit] records in
     * all. Returns the new count.
     */
    private fun appendPlaced(quads: QuadBuffer, records: MappedFloats, count: Int, limit: Int): Int {
        val order = order
        val source = quads.records
        var written = count
        for (quad in 0 until quads.count) {
            if (written >= limit) break
            val position = order.placeGroup(order.groupFor(quads.layers[quad], quads.textureAt(quad), quads.spaceAt(quad)))
            // Out of range only when the guess is wrong, and then every record is rewritten.
            if (position < limit) {
                copyRecord(source, quad * SPRITE_RECORD_FLOATS, position * SPRITE_RECORD_FLOATS) { index, value -> records.set(index, value) }
            }
            written++
        }
        return written
    }

    /** Copies the record at float [from] of [source] through [set], starting at float [to]. */
    private inline fun copyRecord(source: FloatArray, from: Int, to: Int, set: (Int, Float) -> Unit) {
        for (k in 0 until SPRITE_RECORD_FLOATS) set(to + k, source[from + k])
    }

    /**
     * Sorts the first [count] sprites of [world], then the quads of [first] and [second], again,
     * this time recording positions, and writes them to the scratch array in that order, blending
     * interpolated sprites by [alpha].
     */
    private fun fillScratch(world: World, count: Int, alpha: Float, first: QuadBuffer?, second: QuadBuffer?) {
        val scratch = scratchFor(capacity)
        val order = order
        order.begin()
        var index = 0
        if (parallax.layerCount > 0) index = scratchLayers(world, scratch, index, count)
        if (tiles.layerCount > 0) index = scratchTiles(scratch, index, count)
        forEachSprite(world) { local, hierarchy, previous, sprite ->
            if (index < count) {
                order.add(sprite.layer, sprite.region.texture)
                writeRecord(world, tiledCoordinates, index * SPRITE_RECORD_FLOATS, local, hierarchy, previous, alpha, sprite) { i, value ->
                    scratch[i] = value
                }
                index++
            }
        }
        if (first != null) index = scratchQuads(first, scratch, index, count)
        if (second != null) scratchQuads(second, scratch, index, count)
        order.finish()
    }

    /**
     * Adds the quads of [quads] to the order with positions and copies them into [scratch] from
     * record [index] on, stopping at [count] records in all. Returns the next record index.
     */
    private fun scratchQuads(quads: QuadBuffer, scratch: FloatArray, index: Int, count: Int): Int {
        val order = order
        val source = quads.records
        var next = index
        for (quad in 0 until quads.count) {
            if (next >= count) break
            order.addGroup(order.groupFor(quads.layers[quad], quads.textureAt(quad), quads.spaceAt(quad)))
            source.copyInto(scratch, next * SPRITE_RECORD_FLOATS, quad * SPRITE_RECORD_FLOATS, (quad + 1) * SPRITE_RECORD_FLOATS)
            next++
        }
        return next
    }

    /** Copies the first [count] records of the scratch array to their sorted positions in [records]. */
    private fun scatter(records: MappedFloats, count: Int) {
        val scratch = scratch
        val order = order
        for (sprite in 0 until count) {
            val from = sprite * SPRITE_RECORD_FLOATS
            val to = order.claimPosition(sprite) * SPRITE_RECORD_FLOATS
            for (k in 0 until SPRITE_RECORD_FLOATS) records.set(to + k, scratch[from + k])
        }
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

    /** Records the copy of the extracted records into GPU memory. Call before any render pass. */
    public fun upload(commands: CommandBuffer) {
        if (spriteCount == 0) return
        val pass = commands.beginCopyPass()
        pass.uploadToBuffer(staging, storage, spriteCount * SPRITE_RECORD_BYTES, Cycle.CYCLE)
        pass.end()
    }

    /**
     * Draws the uploaded records into the current [pass]: one draw call per run of sprites that
     * share a texture, each with that texture bound with the sampler for its [Texture.filter] and
     * [Texture.address].
     * The [DrawSpace.BACKGROUND] runs come first, through a projection that maps [screenWidth] by
     * [screenHeight] points onto the target, origin top-left, then the [DrawSpace.WORLD] runs
     * through [camera], then the [DrawSpace.SCREEN] runs through the screen projection again. All
     * projections end in clip space, so the pass's viewport, the whole target in pixels, turns
     * points into pixels. Returns the number of draw calls issued, one per run, and draws nothing
     * if the last [extract] found no sprites.
     */
    internal fun draw(commands: CommandBuffer, pass: RenderPass, camera: Camera, screenWidth: Float, screenHeight: Float): Int {
        if (spriteCount == 0) return 0
        val order = order
        val uniforms = uniforms
        pass.bind(pipeline)
        pass.bindVertexStorageBuffer(0, storage)
        val firstWorld = order.firstWorldRun
        val firstScreen = order.firstScreenRun
        if (firstWorld > 0) {
            writeScreenProjection(uniforms, screenWidth, screenHeight)
            drawRuns(commands, pass, 0, firstWorld)
        }
        if (firstWorld < firstScreen) {
            camera.writeProjection(uniforms)
            drawRuns(commands, pass, firstWorld, firstScreen)
        }
        if (firstScreen < order.runCount) {
            writeScreenProjection(uniforms, screenWidth, screenHeight)
            drawRuns(commands, pass, firstScreen, order.runCount)
        }
        return order.runCount
    }

    /** Issues one draw call for each run from [from] until [until] with the matrix already in the uniforms. */
    private fun drawRuns(commands: CommandBuffer, pass: RenderPass, from: Int, until: Int) {
        val order = order
        val uniforms = uniforms
        // Each run draws from vertex 0 and passes its first sprite as a uniform: SDL_GPU does not
        // promise that a draw's first vertex reaches SV_VertexID on every backend (D3D12 drops it).
        for (run in from until until) {
            uniforms[FIRST_SPRITE_FLOAT] = Float.fromBits(order.runFirst(run))
            commands.pushVertexUniforms(0, uniforms)
            val texture = order.runTexture(run)
            pass.bindFragmentSampler(0, texture.handle, samplerFor(texture))
            pass.draw(order.runSize(run) * 6)
        }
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

        /** Floats in the vertex uniform block: a 4x4 matrix, the first sprite, three of padding. */
        private const val UNIFORM_FLOATS = 20

        /** Index of the run's first sprite in the vertex uniform block. */
        private const val FIRST_SPRITE_FLOAT = 16
    }
}

/**
 * Writes the record of [sprite], a sprite of [world], through [set], starting at float [base], placed
 * where [drawnTransform] puts an entity with these [local], [hierarchy] and [previous] transforms at
 * [alpha]. A sprite with a tile size takes its texture coordinates from [tiledUv] through the
 * scratch [tiledCoordinates]. The sprite's origin goes into the last two floats of the size row,
 * mirrored on an axis the sprite flips, so that a flip mirrors the picture about the origin. An
 * origin that is infinite or not a number fails through [checkOrigin].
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
        val region = sprite.region
        // Read once, before the first store: the compiler cannot keep a field in a register across a
        // store through the mapped pointer, so each later use would read it again, which the
        // 100000-sprite benchmark shows.
        val isFlippedX = sprite.isFlippedX
        val isFlippedY = sprite.isFlippedY
        val originX = sprite.originX
        val originY = sprite.originY
        set(base, x)
        set(base + 1, y)
        set(base + 2, rotation)
        set(base + 3, 0f)
        set(base + 4, sprite.width * scaleX)
        set(base + 5, sprite.height * scaleY)
        if (!(originX.isFinite() && originY.isFinite())) sprite.checkOrigin(world)
        // A flip swaps the texture coordinates of the corners, which mirrors the picture inside the quad.
        // For it to mirror about the origin and not about the middle of the quad, the quad has to sit
        // mirrored too, so a flipped axis records 1 minus its origin.
        set(base + 6, if (isFlippedX) 1f - originX else originX)
        set(base + 7, if (isFlippedY) 1f - originY else originY)
        if (sprite.tileWidth == 0f && sprite.tileHeight == 0f) {
            if (isFlippedX) {
                set(base + 8, region.u1)
                set(base + 10, region.u0)
            } else {
                set(base + 8, region.u0)
                set(base + 10, region.u1)
            }
            if (isFlippedY) {
                set(base + 9, region.v1)
                set(base + 11, region.v0)
            } else {
                set(base + 9, region.v0)
                set(base + 11, region.v1)
            }
        } else {
            // A sprite with a tile size is rare, so its coordinates come from a call and the path above stays as it was.
            sprite.tiledUv(world, tiledCoordinates)
            for (k in 0 until 4) set(base + 8 + k, tiledCoordinates[k])
        }
        val color = sprite.color
        set(base + 12, color.red)
        set(base + 13, color.green)
        set(base + 14, color.blue)
        set(base + 15, color.alpha)
    }
}
