package klyph.physics

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Where soft meets rigid: keeps particles and soft bodies out of rigid bodies, and rigid bodies out of
 * soft bodies, both sides moving.
 *
 * Once per step, [beginStep] files every rigid body, every soft body and every particle that
 * [Particles.collides] in a [Broadphase] of its own, each grown by how far it will move. Then every
 * pass of every substep, [solve] looks only at the pairs of a rigid body and something soft:
 * - a particle inside a rigid shape, or nearer it than its radius, is pushed out along the shape's
 *   surface, and the body is pushed back at that point, so it moves and turns. Who moves how far is
 *   split by the particle's inverse mass and how hard the body is to move there.
 * - a sharp corner of a rigid shape inside a soft body's outline is pushed out to the nearest edge,
 *   and the edge's two particles back, so a crate's corner can't slip between them.
 *
 * Every push on a particle is also remembered with its grip, against the point of the body it touched,
 * for [Particles.applyFriction]. A push that lifts a particle counts as standing on a floor.
 *
 * A particle [Attachments] holds to a body doesn't bump into that body.
 */
internal class Coupling(private val world: PhysicsWorld) {
    /** Every rigid body, soft body and colliding particle of this step, by box: see [id]. */
    val broadphase = Broadphase(world.config.cellSize, activeWithActive = false)
    private val ps = world.particles
    private val soft = world.softBodies
    private val bodies = world.rigidBodies
    // found a little apart too, as they touch for events: see [Events.TOUCH_SLOP]
    private val narrow = Narrowphase().apply { margin = Events.TOUCH_SLOP }
    private val manifold = Manifold()
    private var active = false

    // The body each particle is attached to, for this step, or -1: a particle doesn't bump into the
    // body it's tied to, or it would fight its own attachment.
    private var tiedTo = IntArray(0)
    private var hasAttachments = false

    // Broadphase pairs pre-split in [beginStep] into grain-rigid and soft-rigid lists, already filtered.
    private var grainParticles = IntArray(64)
    private var grainBodies = IntArray(64)
    private var grainPairCount = 0
    private var softBodies = IntArray(64)
    private var softRigidBodies = IntArray(64)
    private var softPairCount = 0

    // The nearest edge of a soft body's outline, from [nearestEdge].
    private var nearEdge = 0
    private var nearT = 0f
    private var nearX = 0f
    private var nearY = 0f
    private var nearDistanceSquared = 0f

    // Union box of every rigid body filed this step: soft bodies and grains outside it cannot overlap any.
    private var rigidLeft = 0f
    private var rigidTop = 0f
    private var rigidRight = 0f
    private var rigidBottom = 0f

    /** Files every rigid body and everything soft in the broadphase, grown by the [dt] seconds ahead. */
    fun beginStep(dt: Float) {
        val bp = broadphase
        bp.clear()
        active = false
        if (bodies.size == 0) return
        var rigid = 0
        var ul = Float.MAX_VALUE
        var ut = Float.MAX_VALUE
        var ur = -Float.MAX_VALUE
        var ub = -Float.MAX_VALUE
        for (b in 0 until bodies.end) {
            if (!bodies.isActive(b) || bodies.reach[b] == 0f) continue
            val bx = bodies.x[b]
            val by = bodies.y[b]
            val dx = bodies.vx[b] * dt
            val dy = bodies.vy[b] * dt
            val reach = bodies.reach[b] + MARGIN
            val bl = min(bx, bx + dx) - reach
            val bt = min(by, by + dy) - reach
            val br = max(bx, bx + dx) + reach
            val bb = max(by, by + dy) + reach
            bp.add(id(b, RIGID), bl, bt, br, bb)
            ul = min(ul, bl)
            ut = min(ut, bt)
            ur = max(ur, br)
            ub = max(ub, bb)
            rigid++
        }
        if (rigid == 0) return
        rigidLeft = ul
        rigidTop = ut
        rigidRight = ur
        rigidBottom = ub
        val ahead = dt / world.substepLength
        fileSoftBodies(ahead)
        fileGrains(ahead)
        grainPairCount = 0
        softPairCount = 0
        if (bp.count > 1) {
            bp.build()
            splitPairs()
        }
        active = grainPairCount > 0 || softPairCount > 0
        val tied = world.attachments
        hasAttachments = tied.size > 0
        if (hasAttachments) {
            if (tiedTo.size < ps.end) tiedTo = IntArray(max(ps.end, 2 * tiedTo.size))
            tiedTo.fill(-1, 0, ps.end)
            for (a in 0 until tied.end) {
                // a disabled body's attachment holds nothing, and must not hide an active one's on the same particle
                if (tied.isAlive(a) && tied.particle(a) < ps.end && bodies.isActive(tied.body(a))) {
                    tiedTo[tied.particle(a)] = tied.body(a)
                }
            }
        }
    }

    private fun splitPairs() {
        val pairs = broadphase.pairs
        val filtered = ps.anyFiltered || bodies.anyFiltered
        for (i in 0 until broadphase.pairCount) {
            val a = pairs[2 * i]
            val b = pairs[2 * i + 1]
            val kindA = a % KINDS
            if ((kindA == RIGID) == (b % KINDS == RIGID)) continue
            val body = if (kindA == RIGID) a / KINDS else b / KINDS
            val other = if (kindA == RIGID) b else a
            val isParticle = other % KINDS == PARTICLE
            val idx = other / KINDS
            val p = if (isParticle) idx else soft.core(idx)
            if (filtered && !PhysicsLayers.collides(ps.category[p], ps.mask[p], bodies.category[body], bodies.mask[body])) continue
            if (isParticle) {
                if (grainPairCount == grainParticles.size) {
                    grainParticles = grainParticles.copyOf(grainPairCount * 2)
                    grainBodies = grainBodies.copyOf(grainPairCount * 2)
                }
                grainParticles[grainPairCount] = idx
                grainBodies[grainPairCount++] = body
            } else {
                if (softPairCount == softBodies.size) {
                    softBodies = softBodies.copyOf(softPairCount * 2)
                    softRigidBodies = softRigidBodies.copyOf(softPairCount * 2)
                }
                softBodies[softPairCount] = idx
                softRigidBodies[softPairCount++] = body
            }
        }
    }

    /** Files every soft body whose swept box overlaps the rigid bodies' union box. */
    private fun fileSoftBodies(ahead: Float) {
        val bp = broadphase
        for (s in 0 until soft.end) {
            if (!soft.isAlive(s)) continue
            var l = Float.MAX_VALUE
            var t = Float.MAX_VALUE
            var r = -Float.MAX_VALUE
            var b = -Float.MAX_VALUE
            for (i in 0..soft.ringCount(s)) {
                val p = soft.particle(s, i)
                val x = ps.x[p]
                val y = ps.y[p]
                val toX = x + (x - ps.prevX[p]) * ahead
                val toY = y + (y - ps.prevY[p]) * ahead
                val grow = max(ps.radius[p], SKIN)
                l = min(l, min(x, toX) - grow)
                t = min(t, min(y, toY) - grow)
                r = max(r, max(x, toX) + grow)
                b = max(b, max(y, toY) + grow)
            }
            val bl = l - MARGIN
            val bt = t - MARGIN
            val br = r + MARGIN
            val bb = b + MARGIN
            val inX = bl <= rigidRight && br >= rigidLeft
            if (inX && bt <= rigidBottom && bb >= rigidTop) bp.add(id(s, SOFT), bl, bt, br, bb, passive = true)
        }
    }

    /** Files every colliding grain whose swept box overlaps the rigid bodies' union box. */
    private fun fileGrains(ahead: Float) {
        val bp = broadphase
        for (p in 0 until ps.end) {
            if (!ps.isGrain(p)) continue
            val gx = ps.x[p]
            val gy = ps.y[p]
            val mx = (gx - ps.prevX[p]) * ahead
            val my = (gy - ps.prevY[p]) * ahead
            val grow = max(ps.radius[p], SKIN) + MARGIN
            val gl = min(gx, gx + mx) - grow
            val gt = min(gy, gy + my) - grow
            val gr = max(gx, gx + mx) + grow
            val gb = max(gy, gy + my) + grow
            val inX = gl <= rigidRight && gr >= rigidLeft
            if (inX && gt <= rigidBottom && gb >= rigidTop) bp.add(id(p, PARTICLE), gl, gt, gr, gb, passive = true)
        }
    }

    /** One pass over every pair of a rigid body and something soft that the broadphase found this step. */
    fun solve() {
        if (!active) return
        val gp = grainParticles
        val gb = grainBodies
        for (i in 0 until grainPairCount) particleAgainstBody(gp[i], gb[i])
        val sb = softBodies
        val sr = softRigidBodies
        for (i in 0 until softPairCount) {
            val s = sb[i]
            val body = sr[i]
            for (k in 0..soft.ringCount(s)) particleAgainstBody(soft.particle(s, k), body)
            cornersAgainstSoftBody(body, s)
        }
    }

    /**
     * Pushes particle [p] out of every shape of rigid [body] it is inside, or nearer than its radius,
     * and the body back at the point it touched.
     */
    private fun particleAgainstBody(p: Int, body: Int) {
        if (bodies.sensor[body]) {
            senseParticle(p, body)
            return
        }
        val wp = ps.invMass[p]
        if (wp == 0f && bodies.invMass[body] == 0f) return
        if (hasAttachments && tiedTo[p] == body) return
        val x = ps.x[p]
        val y = ps.y[p]
        val radius = max(ps.radius[p], SKIN)
        val bx = bodies.x[body]
        val by = bodies.y[body]
        val reach = bodies.reach[body] + radius + Events.TOUCH_SLOP
        if (x < bx - reach || x > bx + reach || y < by - reach || y > by + reach) return
        val shapes = bodies.shapes[body]!!
        val m = manifold
        for (si in shapes.indices) {
            // a body of many shapes, such as a drum, has most of them far from any one particle
            val shape = shapes[si]
            val cx = bx + bodies.cos[body] * shape.boundX - bodies.sin[body] * shape.boundY
            val cy = by + bodies.sin[body] * shape.boundX + bodies.cos[body] * shape.boundY
            val near = shape.boundRadius + radius + Events.TOUCH_SLOP
            if ((ps.x[p] - cx) * (ps.x[p] - cx) + (ps.y[p] - cy) * (ps.y[p] - cy) > near * near) continue
            if (!narrow.collidePoint(ps.x[p], ps.y[p], radius, shape, bx, by, bodies.cos[body], bodies.sin[body], m)) continue
            val depth = -m.separation(0)
            // a push is a touch in any pass, measured before it moves the particle; a near miss in the last only
            val owner = ps.owner[p]
            val touches = owner >= 0 && depth > 0f || depth > -Events.TOUCH_SLOP && world.events.records(owner)
            if (touches) {
                // how fast the particle closes on the body's point, along the normal that points into the body
                val tx = m.pointBX(0) - bodies.x[body]
                val ty = m.pointBY(0) - bodies.y[body]
                val h = world.substepLength
                val closing = (ps.movedX(p) / h - bodies.vx[body] + bodies.omega[body] * ty) * m.normalX +
                    (ps.movedY(p) / h - bodies.vy[body] - bodies.omega[body] * tx) * m.normalY
                world.events.touch(TouchKind.RIGID_BODY, body, TouchKind.SOFT_BODY, owner, max(0f, closing))
            }
            if (depth <= 0f) continue
            disturb(body, p)
            // the normal points from the particle into the body: the particle goes back along it
            val nx = m.normalX
            val ny = m.normalY
            val rx = m.pointBX(0) - bodies.x[body]
            val ry = m.pointBY(0) - bodies.y[body]
            val w = wp + bodies.inverseMassAt(body, rx, ry, nx, ny)
            if (w == 0f) continue
            val push = depth / w
            ps.x[p] -= wp * push * nx
            ps.y[p] -= wp * push * ny
            bodies.shove(body, push * nx, push * ny, rx, ry)
            if (-ny < MIN_FLOOR_NORMAL_Y) world.events.recordFloor(p, 0)
            // where on the body it touched, in the body's own frame, for its grip
            val c = bodies.cos[body]
            val s = bodies.sin[body]
            val grip = Material.mixFriction(ps.friction[p], bodies.friction[body])
            val hold = Material.mixFriction(ps.staticFriction[p], bodies.staticFriction[body])
            ps.touchBody(p, -nx, -ny, depth, grip, hold, body, c * rx + s * ry, -s * rx + c * ry)
        }
    }

    /** Notes that particle [p], or the soft body it's part of, is in sensor [body], if it is. */
    private fun senseParticle(p: Int, body: Int) {
        val radius = max(ps.radius[p], SKIN)
        val bx = bodies.x[body]
        val by = bodies.y[body]
        for (shape in bodies.shapes[body]!!) {
            if (!narrow.collidePoint(ps.x[p], ps.y[p], radius, shape, bx, by, bodies.cos[body], bodies.sin[body], manifold)) continue
            if (manifold.separation(0) >= 0f) continue
            val owner = ps.owner[p]
            if (owner >= 0) world.events.sense(body, TouchKind.SOFT_BODY, owner) else world.events.sense(body, TouchKind.PARTICLE, p)
            return
        }
    }

    /**
     * Pushes every sharp corner of rigid [body] that is inside soft body [s]'s outline out to the
     * outline's nearest edge, and that edge's two particles back.
     */
    private fun cornersAgainstSoftBody(body: Int, s: Int) {
        if ((ps.anyFiltered || bodies.anyFiltered) && !PhysicsLayers.collides(soft.category(s), soft.mask(s), bodies.category[body], bodies.mask[body])) return
        val shapes = bodies.shapes[body]!!
        val ring = soft.ring(s)
        val c = bodies.cos[body]
        val sn = bodies.sin[body]
        // the outline's box: a corner outside it isn't inside the outline, and needn't be looked for
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (k in 0 until soft.ringCount(s)) {
            val p = soft.particle(s, k)
            left = min(left, ps.x[p])
            top = min(top, ps.y[p])
            right = max(right, ps.x[p])
            bottom = max(bottom, ps.y[p])
        }
        for (si in shapes.indices) {
            val shape = shapes[si]
            if (shape.radius > 0f || shape.vertexCount < 3) continue
            for (k in 0 until shape.vertexCount) {
                val rx = c * shape.vx[k] - sn * shape.vy[k]
                val ry = sn * shape.vx[k] + c * shape.vy[k]
                val x = bodies.x[body] + rx
                val y = bodies.y[body] + ry
                if (x < left || x > right || y < top || y > bottom || !Outline.contains(ring, x, y)) continue
                // a sensor's corner in a soft body has it in the sensor, even with none of its particles in
                if (bodies.sensor[body]) {
                    world.events.sense(body, TouchKind.SOFT_BODY, s)
                    return
                }
                nearestEdge(s, x, y)
                val distance = sqrt(nearDistanceSquared)
                if (distance < TOUCHING) continue
                val nx = (nearX - x) / distance
                val ny = (nearY - y) / distance
                val n = soft.ringCount(s)
                val a = soft.particle(s, nearEdge)
                val b = soft.particle(s, if (nearEdge + 1 == n) 0 else nearEdge + 1)
                val t = nearT
                disturb(body, a)
                disturb(body, b)
                val wa = ps.invMass[a] * (1f - t)
                val wb = ps.invMass[b] * t
                val w = bodies.inverseMassAt(body, rx, ry, nx, ny) + wa * (1f - t) + wb * t
                if (w == 0f) continue
                // how fast the corner sinks in: the normal points from the corner out to the edge, so
                // a corner going deeper moves against it, relative to the edge
                val h = world.substepLength
                val edgeVx = ((1f - t) * ps.movedX(a) + t * ps.movedX(b)) / h
                val edgeVy = ((1f - t) * ps.movedY(a) + t * ps.movedY(b)) / h
                val closing = (edgeVx - bodies.vx[body] + bodies.omega[body] * ry) * nx +
                    (edgeVy - bodies.vy[body] - bodies.omega[body] * rx) * ny
                val push = (distance + SKIN) / w
                bodies.shove(body, push * nx, push * ny, rx, ry)
                ps.x[a] -= wa * push * nx
                ps.y[a] -= wa * push * ny
                ps.x[b] -= wb * push * nx
                ps.y[b] -= wb * push * ny
                world.events.touch(TouchKind.RIGID_BODY, body, TouchKind.SOFT_BODY, s, max(0f, closing))
            }
        }
    }

    /**
     * Particle [p] is touching [body]: if it's moving, faster than a body counts as still, the body
     * wakes, or doesn't fall asleep. Particles aren't in any island, so this is how a blob pulled out
     * from under a sleeping crate lets it fall.
     */
    private fun disturb(body: Int, p: Int) {
        val dx = ps.x[p] - ps.prevX[p]
        val dy = ps.y[p] - ps.prevY[p]
        val still = world.config.sleepSpeed * world.substepLength
        if (dx * dx + dy * dy <= still * still) return
        bodies.wake(body)
        bodies.stillFor[body] = 0f
    }

    /** Finds the edge of soft body [s]'s outline nearest ([x], [y]), into the near- fields. */
    private fun nearestEdge(s: Int, x: Float, y: Float) {
        val n = soft.ringCount(s)
        nearDistanceSquared = Float.MAX_VALUE
        for (e in 0 until n) {
            val a = soft.particle(s, e)
            val b = soft.particle(s, if (e + 1 == n) 0 else e + 1)
            val ax = ps.x[a]
            val ay = ps.y[a]
            val bx = ps.x[b]
            val by = ps.y[b]
            val ex = bx - ax
            val ey = by - ay
            val dot = (x - ax) * ex + (y - ay) * ey
            val t: Float
            val qx: Float
            val qy: Float
            if (dot <= 0f) {
                t = 0f
                qx = ax
                qy = ay
            } else {
                val lengthSquared = ex * ex + ey * ey
                if (dot >= lengthSquared) {
                    t = 1f
                    qx = bx
                    qy = by
                } else {
                    t = dot / lengthSquared
                    qx = ax + ex * t
                    qy = ay + ey * t
                }
            }
            val d = (x - qx) * (x - qx) + (y - qy) * (y - qy)
            if (d < nearDistanceSquared) {
                nearDistanceSquared = d
                nearEdge = e
                nearT = t
                nearX = qx
                nearY = qy
            }
        }
    }

    private fun id(index: Int, kind: Int) = KINDS * index + kind

    private companion object {
        const val PARTICLE = 0
        const val SOFT = 1
        const val RIGID = 2
        const val KINDS = 3

        /** Slack around every box, so what drifts a little further than its velocity said is still found. */
        const val MARGIN = 1f

        /** How far a particle of no radius keeps from a rigid body's surface, as from a soft body's skin. */
        const val SKIN = 0.5f

        /** Closer than this is touching, with no direction to push in. */
        const val TOUCHING = 0.0001f

        /** A push this far upward or more lifts what it pushes: the same 60 degrees as the solids' floors. */
        const val MIN_FLOOR_NORMAL_Y = -0.5f
    }
}
