package klyph.physics

import klyph.collision.CollisionLayers
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The soft bodies in a [PhysicsWorld]. A [SoftBody] handle names a group of the world's particles, a
 * ring and a core, held together by the world's constraints:
 * - an **edge** (distance) between each ring particle and the next: stiff, so the skin doesn't tear
 * - a **spoke** (distance) from each ring particle to the core: soft, so it squashes and springs back
 * - an **area** over the ring, so a squashed body bulges out elsewhere
 *
 * Its particles and constraints are ordinary ones: reach them with [particlesOf], [coreOf],
 * [edgeOf] and [spokeOf].
 *
 * A removed body's slot is handed out again by the next [add], but its handle is not: every call
 * here that takes a [SoftBody] throws [IllegalArgumentException] when the body has been removed or
 * belongs to another world. [isAlive] says which.
 *
 * [toString] gives how many soft bodies are alive, for example `SoftBodies(size=5)`.
 *
 * @sample samples.physics.SoftBodySamples.add
 */
public class SoftBodies internal constructor(private val world: PhysicsWorld) {
    internal val slots = Slots(world.number)
    internal var start = IntArray(8)
        private set
    internal var ringCounts = IntArray(8)
        private set
    private var linkStart = IntArray(8)
    private var areaOf = IntArray(8)
    private var tunings = arrayOfNulls<SoftBodyTuning>(8)
    private var rings = arrayOfNulls<BodyRing>(8)
    private var selfCollision = BooleanArray(8)
    private var thickness = FloatArray(8)
    internal var particlePool = IntArray(64)
        private set
    private var particleUsed = 0
    private var linkPool = IntArray(64)

    /** The handle bits of each link in [linkPool], so [edgeOf] and [spokeOf] return the link made, not one rebuilt from its slot. */
    private var linkBitsPool = LongArray(64)
    private var linkUsed = 0

    init {
        world.particles.register(
            object : ParticleHolder {
                override fun letGo(p: Int) = Unit

                override fun letGoAll() = clear()
            },
        )
    }

    internal fun clear() {
        world.events.letGoAll(TouchKind.SOFT_BODY)
        slots.clear()
        particleUsed = 0
        linkUsed = 0
    }

    /** Number of soft bodies alive. */
    public val size: Int get() = slots.count

    @PublishedApi
    internal val end: Int get() = slots.end

    /** Calls [action] with every soft body alive, in slot order. [action] may remove the body it is given, but must not add any. */
    public inline fun forEach(action: (SoftBody) -> Unit) {
        for (b in 0 until end) if (isAliveAt(b)) action(handle(b))
    }

    /**
     * Returns `true` if [body] is still in the world: it was made by this world and has not been
     * removed. A handle kept after [remove] returns `false`, even once a new body has the slot.
     */
    public fun isAlive(body: SoftBody): Boolean = slots.isCurrent(body.bits)

    internal fun isAlive(body: Int): Boolean = slots.isAlive(body)

    @PublishedApi
    internal fun isAliveAt(body: Int): Boolean = slots.isAlive(body)

    /**
     * Adds a body of [shape] with its middle at [centerX] and its bottom on [baseY], at rest, and
     * returns its handle. Each ring particle weighs [particleMass]; the core is [SoftBodyShape.coreMass]
     * times that. Pass the arguments after [baseY] by name.
     *
     * @throws IllegalArgumentException if [particleMass] is not more than 0, [centerX] or [baseY] is not
     * finite, or any placed edge or spoke has length not finite and more than 0.
     *
     * @sample samples.physics.SoftBodySamples.add
     */
    public fun add(
        shape: SoftBodyShape,
        centerX: Float,
        baseY: Float,
        tuning: SoftBodyTuning = SoftBodyTuning(),
        particleMass: Float = 1f,
        material: Material = Material.DEFAULT,
    ): SoftBody = handle(addAt(shape, centerX, baseY, tuning, particleMass, material))

    internal fun addAt(
        shape: SoftBodyShape,
        centerX: Float,
        baseY: Float,
        tuning: SoftBodyTuning = SoftBodyTuning(),
        particleMass: Float = 1f,
        material: Material = Material.DEFAULT,
    ): Int {
        require(centerX.isFinite() && baseY.isFinite()) { "Soft body position ($centerX, $baseY) is not finite." }
        require(particleMass > 0f) { "Particle mass $particleMass is not more than 0." }
        val n = shape.ringCount
        var minX = shape.ringX[0]
        var maxX = minX
        var maxY = shape.ringY[0]
        for (i in 1 until n) {
            minX = min(minX, shape.ringX[i])
            maxX = max(maxX, shape.ringX[i])
            maxY = max(maxY, shape.ringY[i])
        }
        val dx = centerX - (minX + maxX) / 2f
        val dy = baseY - maxY
        requirePlacement(shape, dx, dy)
        val body = slots.take()
        if (body == start.size) grow()
        ensurePools(body, n + 1, 2 * n)
        start[body] = particleUsed
        ringCounts[body] = n
        linkStart[body] = linkUsed
        tunings[body] = tuning
        if (rings[body] == null) rings[body] = BodyRing(body)
        val ps = world.particles
        for (i in 0 until n) particlePool[particleUsed + i] = ps.addAt(shape.ringX[i] + dx, shape.ringY[i] + dy, particleMass)
        val core = ps.addAt(shape.coreX + dx, shape.coreY + dy, particleMass * shape.coreMass)
        particlePool[particleUsed + n] = core
        for (i in 0..n) {
            val p = particlePool[particleUsed + i]
            ps.owner[p] = body
            ps.setMaterial(p, material)
        }
        selfCollision[body] = false
        var shortest = Float.MAX_VALUE
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ex = shape.ringX[j] - shape.ringX[i]
            val ey = shape.ringY[j] - shape.ringY[i]
            shortest = min(shortest, sqrt(ex * ex + ey * ey))
        }
        thickness[body] = shortest / 2f
        val cs = world.constraints
        for (i in 0 until n) {
            val a = particlePool[particleUsed + i]
            val b = particlePool[particleUsed + (i + 1) % n]
            val link = cs.distance(a, b, tuning.edgeCompliance)
            linkPool[linkUsed + i] = link
            linkBitsPool[linkUsed + i] = cs.linkHandle(link).bits
        }
        for (i in 0 until n) {
            val link = cs.distance(particlePool[particleUsed + i], core, tuning.spokeCompliance)
            linkPool[linkUsed + n + i] = link
            linkBitsPool[linkUsed + n + i] = cs.linkHandle(link).bits
        }
        areaOf[body] = cs.area(IntArray(n) { particlePool[particleUsed + it] }, tuning.areaCompliance)
        particleUsed += n + 1
        linkUsed += 2 * n
        return body
    }

    /**
     * Removes [body], its particles and its constraints. Its slot is reused, and its pool space is
     * reclaimed when the pools compact. From then on [isAlive] returns `false` for [body], and the
     * store rejects it.
     *
     * @throws IllegalArgumentException if [body] was already removed or belongs to another world.
     */
    public fun remove(body: SoftBody) {
        remove(slotOf(body))
    }

    internal fun remove(body: Int) {
        if (!isAlive(body)) return
        world.events.letGo(TouchKind.SOFT_BODY, body)
        for (i in 0..ringCounts[body]) world.particles.removeAt(particle(body, i))
        slots.remove(body)
    }

    /**
     * Returns whether [body]'s skin is kept from passing through itself: see [setSelfCollision].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun selfCollisionOf(body: SoftBody): SelfCollision =
        if (selfCollision[slotOf(body)]) SelfCollision.COLLIDE else SelfCollision.PASS

    internal fun hasSelfCollision(body: Int): Boolean = selfCollision[body]

    /**
     * Puts every particle of [body] on [layers], colliding with what is on a layer of [mask] and holds a
     * layer of [body]'s in its own mask: see [PhysicsLayers]. The layers say nothing about the solids:
     * see [setSolidCollision].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun setLayers(body: SoftBody, layers: CollisionLayers, mask: CollisionLayers) {
        setFilter(slotOf(body), layers.bits, mask.bits)
    }

    /**
     * Returns the layers [body] is on: see [setLayers].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun layersOf(body: SoftBody): CollisionLayers = CollisionLayers(category(slotOf(body)))

    /**
     * Returns the layers [body] collides with: see [setLayers].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun maskOf(body: SoftBody): CollisionLayers = CollisionLayers(mask(slotOf(body)))

    internal fun setFilter(body: Int, category: Int, mask: Int) {
        for (i in 0..ringCount(body)) world.particles.setFilter(particle(body, i), category, mask)
    }

    internal fun category(body: Int): Int = world.particles.category[core(body)]

    /**
     * Sets whether every particle of [body] is kept out of the solids, the [SolidGrid] and its moving
     * solids. It is [SolidCollision.COLLIDE] by default; a [SolidCollision.PASS] body falls through the
     * level.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.SoftBodySamples.setSolidCollision
     */
    public fun setSolidCollision(body: SoftBody, solidCollision: SolidCollision) {
        val passes = solidCollision == SolidCollision.PASS
        val b = slotOf(body)
        for (i in 0..ringCount(b)) world.particles.setPassesSolids(particle(b, i), passes)
    }

    /**
     * Returns whether [body] is kept out of the solids: see [setSolidCollision].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun solidCollisionOf(body: SoftBody): SolidCollision =
        if (world.particles.passesSolidsAt(core(slotOf(body)))) SolidCollision.PASS else SolidCollision.COLLIDE

    internal fun mask(body: Int): Int = world.particles.mask[core(body)]

    /**
     * Sets whether [body]'s skin is kept from passing through itself, as when it folds over. It is
     * [SelfCollision.PASS] by default: a body that does not fold does not need it, and it costs a check
     * of every ring particle against every edge.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.SoftBodySamples.setSelfCollision
     */
    public fun setSelfCollision(body: SoftBody, selfCollision: SelfCollision) {
        setSelfCollision(slotOf(body), selfCollision == SelfCollision.COLLIDE)
    }

    internal fun setSelfCollision(body: Int, on: Boolean) {
        selfCollision[body] = on
    }

    /** How close [body]'s skin may come to itself with [hasSelfCollision] on: half its shortest edge at rest. */
    internal fun selfThickness(body: Int): Float = thickness[body]

    /**
     * Returns the particles of [body], its ring in order and then its core, as a new list.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun particlesOf(body: SoftBody): List<Particle> {
        val b = slotOf(body)
        return List(ringCounts[b] + 1) { world.particles.handle(particle(b, it)) }
    }

    internal fun ringCount(body: Int): Int = ringCounts[body]

    internal fun particle(body: Int, i: Int): Int = particlePool[start[body] + i]

    /**
     * Returns [body]'s core: the particle in its middle.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun coreOf(body: SoftBody): Particle = world.particles.handle(core(slotOf(body)))

    internal fun core(body: Int): Int = particle(body, ringCounts[body])

    /**
     * Returns how soft [body] was made.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun tuningOf(body: SoftBody): SoftBodyTuning = tunings[slotOf(body)]!!

    internal fun tuning(body: Int): SoftBodyTuning = tunings[body]!!

    /**
     * Returns [body]'s outline, for [Outline] and for drawing. It is the same object every time and reads the particles as they are.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun ringOf(body: SoftBody): Ring = rings[slotOf(body)]!!

    internal fun ring(body: Int): Ring = rings[body]!!

    /**
     * Moves [body], at rest, so its middle is at [centerX] and its bottom on [baseY].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.SoftBodySamples.placeAt
     */
    public fun placeAt(body: SoftBody, centerX: Float, baseY: Float) {
        placeAt(slotOf(body), centerX, baseY)
    }

    internal fun placeAt(body: Int, centerX: Float, baseY: Float) {
        val dx = centerX - (minX(body) + maxX(body)) / 2f
        val dy = baseY - maxY(body)
        val ps = world.particles
        for (i in 0..ringCounts[body]) {
            val p = particle(body, i)
            ps.moveTo(p, ps.x(p) + dx, ps.y(p) + dy)
            world.setVelocity(p, 0f, 0f)
        }
    }

    /**
     * Turns [body], at rest, [radians] about its middle: clockwise on screen, where y grows down. A body
     * is always made upright; this is how to set one down on a slope, or on its side.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun rotate(body: SoftBody, radians: Float) {
        rotate(slotOf(body), radians)
    }

    internal fun rotate(body: Int, radians: Float) {
        val cx = centerX(body)
        val cy = centerY(body)
        val c = cos(radians)
        val s = sin(radians)
        val ps = world.particles
        for (i in 0..ringCounts[body]) {
            val p = particle(body, i)
            val dx = ps.x(p) - cx
            val dy = ps.y(p) - cy
            ps.moveTo(p, cx + dx * c - dy * s, cy + dx * s + dy * c)
            world.setVelocity(p, 0f, 0f)
        }
    }

    /**
     * Makes every particle of [body] grip and bounce like [material].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun setMaterial(body: SoftBody, material: Material) {
        setMaterial(slotOf(body), material)
    }

    internal fun setMaterial(body: Int, material: Material) {
        for (i in 0..ringCounts[body]) world.particles.setMaterial(particle(body, i), material)
    }

    /**
     * Adds ([vx], [vy]) units per second to the velocity of every particle of [body].
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     *
     * @sample samples.physics.SoftBodySamples.addVelocity
     */
    public fun addVelocity(body: SoftBody, vx: Float, vy: Float) {
        addVelocity(slotOf(body), vx, vy)
    }

    internal fun addVelocity(body: Int, vx: Float, vy: Float) {
        for (i in 0..ringCounts[body]) {
            val p = particle(body, i)
            world.setVelocity(p, world.velocityX(p) + vx, world.velocityY(p) + vy)
        }
    }

    internal fun centerX(body: Int): Float = ringMean(body) { world.particles.x(it) }

    internal fun centerY(body: Int): Float = ringMean(body) { world.particles.y(it) }

    internal fun meanVelocityX(body: Int): Float = ringMean(body) { world.velocityX(it) }

    internal fun meanVelocityY(body: Int): Float = ringMean(body) { world.velocityY(it) }

    internal fun minX(body: Int): Float = ringExtreme(body, -1f) { world.particles.x(it) }

    internal fun maxX(body: Int): Float = ringExtreme(body, 1f) { world.particles.x(it) }

    internal fun minY(body: Int): Float = ringExtreme(body, -1f) { world.particles.y(it) }

    internal fun maxY(body: Int): Float = ringExtreme(body, 1f) { world.particles.y(it) }

    /**
     * Returns the area inside [body]'s ring, in units squared.
     *
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun areaOf(body: SoftBody): Float = area(slotOf(body))

    internal fun area(body: Int): Float = world.constraints.currentArea(areaOf[body])

    internal fun maxEdgeStretch(body: Int): Float {
        var worst = 0f
        for (i in 0 until ringCounts[body]) worst = max(worst, 1f + world.constraints.strain(linkPool[linkStart[body] + i]))
        return worst
    }

    internal fun isFinite(body: Int): Boolean {
        val ps = world.particles
        for (i in 0..ringCounts[body]) {
            val p = particle(body, i)
            if (!ps.x(p).isFinite() || !ps.y(p).isFinite()) return false
        }
        return true
    }

    internal fun isOnFloor(body: Int): Boolean {
        for (i in 0..ringCounts[body]) if (world.events.isOnFloor(particle(body, i))) return true
        return false
    }

    internal fun floorContactCount(body: Int): Int {
        var n = 0
        for (i in 0..ringCounts[body]) if (world.events.isOnFloor(particle(body, i))) n++
        return n
    }

    internal fun floorTags(body: Int): Int {
        var tags = 0
        for (i in 0..ringCounts[body]) tags = tags or world.particles.floorTag[particle(body, i)]
        return tags
    }

    internal fun touched(body: Int, tag: Int): Boolean {
        for (i in 0..ringCounts[body]) if (world.particles.floorTag[particle(body, i)] and tag != 0) return true
        return false
    }

    /**
     * Returns the edge link of [body] from ring point [index] to the next.
     *
     * @throws IndexOutOfBoundsException if [index] is not in `0 until` the ring's size.
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun edgeOf(body: SoftBody, index: Int): Link {
        val b = checkRingIndex(body, index)
        return Link(linkBitsPool[linkStart[b] + index])
    }

    internal fun edge(body: Int, i: Int): Int = linkPool[linkStart[body] + i]

    /**
     * Returns the spoke link of [body] from ring point [index] to the core.
     *
     * @throws IndexOutOfBoundsException if [index] is not in `0 until` the ring's size.
     * @throws IllegalArgumentException if [body] was removed or belongs to another world.
     */
    public fun spokeOf(body: SoftBody, index: Int): Link {
        val b = checkRingIndex(body, index)
        return Link(linkBitsPool[linkStart[b] + ringCounts[b] + index])
    }

    /** Returns [body]'s slot, after checking it and that [index] is one of its ring points. */
    private fun checkRingIndex(body: SoftBody, index: Int): Int {
        val b = slotOf(body)
        val n = ringCounts[b]
        if (index !in 0 until n) throw IndexOutOfBoundsException("Index $index is out of bounds for size $n.")
        return b
    }

    override fun toString(): String = "SoftBodies(size=$size)"

    internal fun spoke(body: Int, i: Int): Int = linkPool[linkStart[body] + ringCounts[body] + i]

    private inline fun ringMean(body: Int, value: (Int) -> Float): Float {
        var sum = 0f
        val n = ringCounts[body]
        for (i in 0 until n) sum += value(particle(body, i))
        return sum / n
    }

    private inline fun ringExtreme(body: Int, direction: Float, value: (Int) -> Float): Float {
        var best = value(particle(body, 0))
        for (i in 1 until ringCounts[body]) {
            val v = value(particle(body, i))
            if (v * direction > best * direction) best = v
        }
        return best
    }

    private fun requirePlacement(shape: SoftBodyShape, dx: Float, dy: Float) {
        val cx = shape.coreX + dx
        val cy = shape.coreY + dy
        require(cx.isFinite() && cy.isFinite()) { "Soft body core ($cx, $cy) is not finite." }
        val n = shape.ringCount
        for (i in 0 until n) {
            val ax = shape.ringX[i] + dx
            val ay = shape.ringY[i] + dy
            val j = (i + 1) % n
            val bx = shape.ringX[j] + dx
            val by = shape.ringY[j] + dy
            require(ax.isFinite() && ay.isFinite()) { "Soft body point ($ax, $ay) is not finite." }
            val edge = sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
            require(edge > 0f && edge.isFinite()) { "Soft body edge $i has length $edge, not finite and more than 0." }
            val spoke = sqrt((ax - cx) * (ax - cx) + (ay - cy) * (ay - cy))
            require(spoke > 0f && spoke.isFinite()) { "Soft body spoke $i has length $spoke, not finite and more than 0." }
        }
    }

    private fun ensurePools(exclude: Int, particles: Int, links: Int) {
        if (particleUsed + particles > particlePool.size) compactParticles(exclude, particles)
        if (linkUsed + links > linkPool.size) compactLinks(exclude, links)
    }

    private fun compactParticles(exclude: Int, needed: Int) {
        var live = 0
        for (b in 0 until slots.end) if (b != exclude && slots.isAlive(b)) live += ringCounts[b] + 1
        val total = live + needed
        val next = IntArray(if (total <= particlePool.size) particlePool.size else max(particlePool.size * 2, total))
        var cursor = 0
        for (b in 0 until slots.end) {
            if (b != exclude && slots.isAlive(b)) {
                val count = ringCounts[b] + 1
                particlePool.copyInto(next, cursor, start[b], start[b] + count)
                start[b] = cursor
                cursor += count
            }
        }
        particlePool = next
        particleUsed = cursor
    }

    private fun compactLinks(exclude: Int, needed: Int) {
        var live = 0
        for (b in 0 until slots.end) if (b != exclude && slots.isAlive(b)) live += 2 * ringCounts[b]
        val total = live + needed
        val nextSize = if (total <= linkPool.size) linkPool.size else max(linkPool.size * 2, total)
        val nextLinks = IntArray(nextSize)
        val nextBits = LongArray(nextSize)
        var cursor = 0
        for (b in 0 until slots.end) {
            if (b != exclude && slots.isAlive(b)) {
                val count = 2 * ringCounts[b]
                linkPool.copyInto(nextLinks, cursor, linkStart[b], linkStart[b] + count)
                linkBitsPool.copyInto(nextBits, cursor, linkStart[b], linkStart[b] + count)
                linkStart[b] = cursor
                cursor += count
            }
        }
        linkPool = nextLinks
        linkBitsPool = nextBits
        linkUsed = cursor
    }

    private fun grow() {
        val size = start.size * 2
        start = start.copyOf(size)
        ringCounts = ringCounts.copyOf(size)
        linkStart = linkStart.copyOf(size)
        areaOf = areaOf.copyOf(size)
        tunings = tunings.copyOf(size)
        rings = rings.copyOf(size)
        selfCollision = selfCollision.copyOf(size)
        thickness = thickness.copyOf(size)
    }

    private inner class BodyRing(private val body: Int) : Ring {
        override val size: Int get() = ringCounts[body]

        override fun xAt(index: Int): Float = world.particles.x(particle(body, index))

        override fun yAt(index: Int): Float = world.particles.y(particle(body, index))

        override fun toString(): String = "Ring(size=$size)"
    }
}

/** Returns the handle of the soft body in slot [b] now. */
@PublishedApi
internal fun SoftBodies.handle(b: Int): SoftBody = SoftBody(slots.bits(b))

/**
 * Returns [body]'s slot, after checking that it is a soft body of this world that has not been
 * removed: the check every public call that takes a soft body makes.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
@Suppress("NOTHING_TO_INLINE")
internal inline fun SoftBodies.slotOf(body: SoftBody): Int {
    require(slots.isCurrent(body.bits)) { slots.problem(body, body.bits) }
    return body.index
}


/**
 * Returns the mean position of [body]'s ring particles, across.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.centerXOf(body: SoftBody): Float = centerX(slotOf(body))

/**
 * Returns the mean position of [body]'s ring particles, down.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.centerYOf(body: SoftBody): Float = centerY(slotOf(body))

/**
 * Returns the mean velocity of [body]'s ring particles across, in units per second.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.meanVelocityXOf(body: SoftBody): Float = meanVelocityX(slotOf(body))

/**
 * Returns the mean velocity of [body]'s ring particles down, in units per second.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.meanVelocityYOf(body: SoftBody): Float = meanVelocityY(slotOf(body))

/**
 * Returns the left edge of [body]'s ring.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.minXOf(body: SoftBody): Float = minX(slotOf(body))

/**
 * Returns the right edge of [body]'s ring.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.maxXOf(body: SoftBody): Float = maxX(slotOf(body))

/**
 * Returns the top edge of [body]'s ring.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.minYOf(body: SoftBody): Float = minY(slotOf(body))

/**
 * Returns the bottom edge of [body]'s ring.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.maxYOf(body: SoftBody): Float = maxY(slotOf(body))

/**
 * Returns the longest edge of [body]'s ring as a multiple of its rest length: 1 at rest, large when it is tearing.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.maxEdgeStretchOf(body: SoftBody): Float = maxEdgeStretch(slotOf(body))

/**
 * Returns `true` if every coordinate of [body]'s particles is a real number.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.isFinite(body: SoftBody): Boolean = isFinite(slotOf(body))

/**
 * Returns `true` if any particle of [body] stood on a floor during the last step.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.isOnFloor(body: SoftBody): Boolean = isOnFloor(slotOf(body))

/**
 * Returns how many particles of [body] stood on a floor during the last step.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 */
public fun SoftBodies.floorContactCountOf(body: SoftBody): Int = floorContactCount(slotOf(body))

/**
 * Returns the tags of every floor a particle of [body] stood on during the last step, together;
 * [SolidTags.NONE] for none.
 *
 * @throws IllegalArgumentException if [body] was removed or belongs to another world.
 *
 * @sample samples.physics.SoftBodySamples.floorTagsOf
 */
public fun SoftBodies.floorTagsOf(body: SoftBody): SolidTags = SolidTags(floorTags(slotOf(body)))
