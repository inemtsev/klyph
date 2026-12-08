package klyph.physics.demo

import klyph.math.Rect
import klyph.physics.Attachment
import klyph.physics.BodyCollision
import klyph.physics.PhysicsWorld
import klyph.physics.PinnedEnds
import klyph.physics.RigidBody
import klyph.physics.Shape
import klyph.physics.SoftBody
import klyph.physics.SoftBodyShape
import klyph.physics.Strand
import klyph.physics.DebugDraw
import klyph.physics.rope
import klyph.physics.attach
import klyph.physics.rigidBody
import klyph.physics.softBody
import klyph.platform.Color
import klyph.render.Canvas
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Soft meets rigid. On the left, a crate rests on two blobs and squashes them a little, and they
 * hold it up. In the middle, after a second, a blob is thrown at a tower of crates and knocks it
 * down. On the right, a heavy crate tied to a rope swings down through three blobs and scatters them.
 * Up on the left, a trampoline: a stretchy strand of round particles pinned at both ends, and a crate
 * dropped on it bounces. Each side moves the other: a crate is pushed back by what it hits, and
 * turned when it's hit off its middle. A right click drops another blob.
 */
object CratesAndBlobsScene : Scene {
    override val name = "Crates and Blobs"
    override val blurb = "soft meets rigid: crates squash blobs, blobs knock crates over"

    /** The two blobs a crate sits between, and the crate. */
    const val CUSHION_X = 56f
    const val CUSHION_SPAN = 18f
    const val CUSHION_RADIUS = 22f
    const val CRATE = 28f

    /** The tower: how many crates, how big, and where. */
    const val TOWER = 4
    const val TOWER_CRATE = 20f
    const val TOWER_X = 210f

    /** The blob thrown at the tower: from where, when, and how fast. */
    const val THROW_X = 120f
    const val THROW_AT = 1f
    const val THROW_SPEED_X = 650f
    const val THROW_SPEED_Y = -200f

    /** The swinging crate: where its rope hangs from, how long it is, and how far it starts pulled back: 50°, so it clears the tower. */
    const val PIVOT_X = 500f
    const val PIVOT_Y = 20f
    const val ROPE = 280f
    const val ROPE_SEGMENTS = 14
    const val PULLED_BACK = (PI * 5 / 18).toFloat()
    const val SWINGER = 30f

    /** How heavy it is for its size: five times a crate, a wrecking ball of a crate. */
    const val SWINGER_DENSITY = 0.25f

    /**
     * The trampoline: its two pinned ends, how many links, how round its particles are, and how
     * stretchy each link is, the inverse of its stiffness. And the crate dropped on it: from where, and when.
     */
    const val TRAMPOLINE_LEFT = 100f
    const val TRAMPOLINE_RIGHT = 250f
    const val TRAMPOLINE_Y = 170f
    const val TRAMPOLINE_LINKS = 15
    const val SPRING_RADIUS = 3f
    const val STRETCH = 3e-5f
    const val JUMPER_Y = 60f
    const val JUMP_AT = 0.5f

    /** The three blobs it swings through, on the floor below its pivot. */
    val TARGETS = floatArrayOf(490f, 522f, 554f)

    private val CRATE_COLOR = Color(0xC9A26BFFu)
    private val BLOB = Color(0x6BE07AFFu)
    private val THROWN = Color(0xF27BB6FFu)
    private val ROPE_DOT = Color(0xC9A26BFFu)
    private val ANCHOR = Color(0x3A4A66FFu)
    private val TRAMPOLINE = Color(0xF27BB6FFu)

    override fun create(): SceneRun = Run()

    internal class Run : SceneRun, BlobRun {
        override val world = PhysicsWorld().apply { solids = Scenes.room() }
        private val bodies = world.rigidBodies
        private val floor = (Scenes.ROWS - 2) * Scenes.TILE
        private var time = 0f
        private var thrown = false

        val cushions = listOf(CUSHION_X - CUSHION_SPAN, CUSHION_X + CUSHION_SPAN).map { cx ->
            world.softBody(
                SoftBodyShape.semiDisc(CUSHION_RADIUS, arcSegments = 18, baseSegments = 10, coreMass = 34f),
                cx,
                floor,
            )
        }
        val crate = world.rigidBody(
            Shape.box(CRATE, CRATE),
            CUSHION_X,
            floor - CUSHION_RADIUS * 0.9f - CRATE / 2f - 2f,
        )

        val tower = List(TOWER) { world.rigidBody(Shape.box(TOWER_CRATE, TOWER_CRATE), TOWER_X, floor - TOWER_CRATE / 2f - it * TOWER_CRATE) }

        /** Waits on the floor, then is thrown at the tower. */
        val ball = world.softBody(Scenes.dome(), THROW_X, floor)

        /** The rope, its far end tied to the top of [swinger], which starts pulled back and up. */
        val rope: Strand
        val swinger: RigidBody

        /** What ties the rope's far end to [swinger]. */
        val tie: Attachment
        val targets = List(TARGETS.size) { world.softBody(Scenes.dome(), TARGETS[it], floor) }

        val trampoline = world.rope(
            TRAMPOLINE_LEFT,
            TRAMPOLINE_Y,
            TRAMPOLINE_RIGHT,
            TRAMPOLINE_Y,
            segments = TRAMPOLINE_LINKS,
            compliance = STRETCH,
            pinned = PinnedEnds.BOTH,
            radius = SPRING_RADIUS,
            bodyCollision = BodyCollision.COLLIDE,
        )

        /** The crate dropped on the trampoline, once it's been dropped. */
        var jumper: RigidBody? = null
            private set

        init {
            // along the rope pulled back by [PULLED_BACK] from straight down
            val dx = -sin(PULLED_BACK)
            val dy = cos(PULLED_BACK)
            val endX = PIVOT_X + dx * ROPE
            val endY = PIVOT_Y + dy * ROPE
            rope = world.rope(PIVOT_X, PIVOT_Y, endX, endY, segments = ROPE_SEGMENTS)
            // the crate hangs on along the rope, turned so its top faces the pivot
            swinger = world.rigidBody(Shape.box(SWINGER, SWINGER), endX + dx * SWINGER / 2f, endY + dy * SWINGER / 2f, angle = PULLED_BACK, density = SWINGER_DENSITY)
            tie = world.attach(rope.last, swinger)
        }

        override val blobs: List<SoftBody> get() = cushions + listOf(ball) + targets + spawned

        /** Blobs dropped with a right click. */
        private val spawned = ArrayList<SoftBody>()

        override fun beforeStep(dt: Float) {
            time += dt
            if (!thrown && time >= THROW_AT) {
                thrown = true
                val soft = world.softBodies
                for (p in soft.particlesOf(ball)) world.setVelocity(p, THROW_SPEED_X, THROW_SPEED_Y)
            }
            if (jumper == null && time >= JUMP_AT) {
                jumper = world.rigidBody(Shape.box(TOWER_CRATE, TOWER_CRATE), (TRAMPOLINE_LEFT + TRAMPOLINE_RIGHT) / 2f, JUMPER_Y)
            }
        }

        override fun spawn(x: Float, y: Float) {
            if (spawned.size >= Scenes.MAX_SPAWNED || !Scenes.isOpen(world, x, y)) return
            spawned += world.softBody(Scenes.dome(), x, y + Scenes.DOME_HALF_HEIGHT)
        }

        override fun draw(canvas: Canvas, debug: DebugDraw, view: Rect) {
            val ps = world.particles
            debug.solids(canvas, world.solids!!, view)
            debug.links(canvas, world.constraints, ps)
            for (p in rope.particles) {
                val pinned = ps.inverseMassOf(p) == 0f
                debug.square(canvas, ps.xOf(p), ps.yOf(p), if (pinned) 6f else 2f, if (pinned) ANCHOR else ROPE_DOT)
            }
            for (p in trampoline.particles) {
                val pinned = ps.inverseMassOf(p) == 0f
                debug.square(canvas, ps.xOf(p), ps.yOf(p), if (pinned) 6f else 2f * SPRING_RADIUS, if (pinned) ANCHOR else TRAMPOLINE)
            }
            for (c in cushions) debug.softBody(canvas, world, c, BLOB)
            for (t in targets) debug.softBody(canvas, world, t, BLOB)
            for (s in spawned) debug.softBody(canvas, world, s, BLOB)
            debug.softBody(canvas, world, ball, THROWN)
            debug.rigidBody(canvas, world, crate, CRATE_COLOR)
            for (b in tower) debug.rigidBody(canvas, world, b, CRATE_COLOR)
            debug.rigidBody(canvas, world, swinger, CRATE_COLOR)
            jumper?.let { debug.rigidBody(canvas, world, it, CRATE_COLOR) }
        }

        override val particleCount get() = world.particles.size
        override val bodyCount get() = world.softBodies.size + bodies.size
        override val contactCount get() = world.contactCount
    }
}
