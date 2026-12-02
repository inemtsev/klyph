package klyph.flipper

import klyph.collision.CollisionLayers
import klyph.entity.Commands
import klyph.entity.Interpolated
import klyph.entity.Transform
import klyph.math.Vec2
import klyph.physics.BodyKind
import klyph.physics.ContactResponse
import klyph.physics.Joint
import klyph.physics.JointEnd
import klyph.physics.Joints
import klyph.physics.Material
import klyph.physics.PhysicsBody
import klyph.physics.PhysicsWorld
import klyph.physics.RigidBody
import klyph.physics.Shape
import klyph.physics.TouchSide
import klyph.physics.rigidBody
import klyph.platform.Color
import klyph.platform.withAlpha
import klyph.render.Sprite
import klyph.render.TextureRegion
import klyph.render.aspectRatio
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// The machine: every physics body on the table and the sprites that show it. It is built once at
// startup and belongs to no scene, so the title screen shows it too. A Match, one game of three
// balls, plays on it.

/**
 * A flipper: a bat on a [hinge] to a fixed point of the world, held between two limits, and
 * swung by the hinge's motor. [upSpeed] is the motor speed that swings it up; its sign depends on
 * the side, because the left bat turns anticlockwise to go up and the right ones clockwise.
 */
class Flipper(val body: RigidBody, val hinge: Joint, private val upSpeed: Float) {
    /** Whether the button is held, so the motor is driving the bat up. */
    var isUp = false
        private set

    /**
     * Drives the motor up while [up] is `true` and back down otherwise. The motor turns the bat at
     * a set speed with a torque far above what the ball can push back with, until the hinge's
     * limit stops it; held against the limit, the bat stays put, up or down.
     */
    fun drive(joints: Joints, up: Boolean) {
        isUp = up
        val speed = if (up) upSpeed else -upSpeed * (Tuning.FLIPPER_DOWN_SPEED / Tuning.FLIPPER_UP_SPEED)
        joints.setMotor(hinge, speed = speed, maxTorque = Tuning.FLIPPER_TORQUE)
    }

    override fun toString(): String = "Flipper(body=$body, up=$isUp)"
}

/** A pop bumper: a round post that kicks the ball away. [flash] counts down after each hit. */
class Bumper(val body: RigidBody, val x: Float, val y: Float, val cap: Sprite, val halo: Sprite) {
    val side = TouchSide.of(body)
    var flash = 0f

    override fun toString(): String = "Bumper($x, $y)"
}

/**
 * A slingshot: a triangle whose long edge, from ([topX], [topY]) to ([bottomX], [bottomY]), is a
 * rubber band that kicks the ball off it along [normalX], [normalY], the edge's outward normal.
 */
class Slingshot(
    val body: RigidBody,
    val topX: Float,
    val topY: Float,
    val bottomX: Float,
    val bottomY: Float,
    val sprite: Sprite,
    val halo: Sprite,
) {
    val side = TouchSide.of(body)
    val normalX: Float
    val normalY: Float
    var flash = 0f

    init {
        val dx = bottomX - topX
        val dy = bottomY - topY
        val length = sqrt(dx * dx + dy * dy)
        // The edge turned a quarter turn: the side the ball is on, up and towards the middle.
        val sign = if (bottomX > topX) 1f else -1f
        normalX = sign * dy / length
        normalY = -sign * dx / length
    }

    /** Returns how far ([x], [y]) is in front of the rubber edge; negative behind it. */
    fun distanceInFront(x: Float, y: Float): Float = (x - topX) * normalX + (y - topY) * normalY

    override fun toString(): String = "Slingshot(top=($topX, $topY), bottom=($bottomX, $bottomY))"
}

/**
 * A drop target: a small block standing in the bank. When the ball hits it, its body is removed so
 * the ball rolls over the place it stood, and [up] and [down] swap which picture shows.
 */
class DropTarget(val x: Float, val y: Float, val up: Sprite, val down: Sprite) {
    /** The block's body while it stands, `null` while it is down. */
    var body: RigidBody? = null

    val isDown: Boolean get() = body == null

    override fun toString(): String = "DropTarget($x, $y, down=$isDown)"
}

/** A top rollover lane: a sensor in the lane and the lamp under it. */
class Lane(val sensor: RigidBody, val x: Float, val lamp: Sprite, val halo: Sprite) {
    val side = TouchSide.of(sensor)

    override fun toString(): String = "Lane($x)"
}

/** The plunger: a kinematic block in the lane that the ball rests on, pulled back and let go. */
class Plunger(val body: RigidBody) {
    /** How far it is pulled, 0 at rest to 1 fully back. */
    var pull = 0f

    /** Where it is drawn from rest, in units, easing back up after a launch. */
    var offset = 0f

    /** How fast it springs back after a launch: always slower than the ball it launched. */
    var returnSpeed = 0f

    var wasHeld = false

    override fun toString(): String = "Plunger(pull=$pull)"
}

/**
 * Every part of the machine. The game keeps it as a resource; [Match] reads its sensors and moves
 * its flippers and plunger.
 */
class Table(
    val world: PhysicsWorld,
    val leftFlipper: Flipper,
    val rightFlipper: Flipper,
    val upperFlipper: Flipper,
    val plunger: Plunger,
    val bumpers: List<Bumper>,
    val slingshots: List<Slingshot>,
    val targets: List<DropTarget>,
    val lanes: List<Lane>,
    val orbitEntry: RigidBody,
    val orbitTop: RigidBody,
    val saucer: RigidBody,
    val saucerHalo: Sprite,
    val drain: RigidBody,
    val orbitLamp: Sprite,
) {
    val orbitEntrySide = TouchSide.of(orbitEntry)
    val orbitTopSide = TouchSide.of(orbitTop)
    val saucerSide = TouchSide.of(saucer)
    val drainSide = TouchSide.of(drain)

    /** Stands every drop target that is down back up: a new body for each. */
    fun raiseTargets() {
        for (target in targets) {
            if (target.isDown) target.body = world.targetBody(target.x, target.y)
            target.up.isVisible = true
            target.down.isVisible = false
        }
    }

    /** Drops [target]: removes its body, so the ball passes where it stood, and shows the slot. */
    fun drop(target: DropTarget) {
        val body = target.body ?: return
        world.rigidBodies.remove(body)
        target.body = null
        target.up.isVisible = false
        target.down.isVisible = true
    }

    override fun toString(): String = "Table(bumpers=${bumpers.size}, targets=${targets.size})"

    companion object {
        /**
         * The static parts are on [WALLS]. The flippers and the gate move on hinges that sit right
         * against the walls, so they are put on [MOVING] and leave [WALLS] out of their mask: a bat
         * resting on the guide's end would otherwise be pushed by it every step. The ball keeps
         * the default layer and collides with everything.
         */
        val WALLS: CollisionLayers = CollisionLayers.of(1)
        val MOVING: CollisionLayers = CollisionLayers.of(2)
        val MOVING_MASK = CollisionLayers(CollisionLayers.ALL.bits and WALLS.bits.inv())

        // How each kind of surface bounces. Restitution mixes as the larger of the two, so the
        // ball's own low value lets each part decide.
        val WALL = Material(friction = 0.1f, staticFriction = 0.1f, restitution = 0.35f)
        val RUBBER = Material(friction = 0.3f, staticFriction = 0.4f, restitution = 0.6f)
        val FLIPPER_RUBBER = Material(friction = 0.6f, staticFriction = 0.8f, restitution = 0.25f)
        val BALL = Material(friction = 0.1f, staticFriction = 0.1f, restitution = 0.2f)

        /**
         * Builds the whole table in [world] and spawns the sprites that show it through
         * [commands], and returns it. Called once, at startup.
         */
        fun build(world: PhysicsWorld, commands: Commands, art: Art): Table {
            val builder = TableBuilder(world, commands, art)
            builder.buildWalls()
            val posts = Playfield.LANE_POSTS
            val table = Table(
                world = world,
                leftFlipper = builder.flipper(
                    Playfield.LEFT_FLIPPER_X, Playfield.FLIPPER_Y, Tuning.FLIPPER_LENGTH, Tuning.FLIPPER_BASE_RADIUS, isLeft = true,
                ),
                rightFlipper = builder.flipper(
                    Playfield.RIGHT_FLIPPER_X, Playfield.FLIPPER_Y, Tuning.FLIPPER_LENGTH, Tuning.FLIPPER_BASE_RADIUS, isLeft = false,
                ),
                upperFlipper = builder.flipper(
                    Playfield.UPPER_FLIPPER_X, Playfield.UPPER_FLIPPER_Y, Tuning.UPPER_FLIPPER_LENGTH, Tuning.UPPER_FLIPPER_BASE_RADIUS,
                    isLeft = false,
                ),
                plunger = builder.plunger(),
                bumpers = Playfield.BUMPERS.map { builder.bumper(it.x, it.y) },
                slingshots = listOf(builder.slingshot(isLeft = true), builder.slingshot(isLeft = false)),
                targets = Playfield.TARGET_YS.map { builder.dropTarget(Playfield.TARGET_X, it) },
                // A lane between each pair of neighbouring posts.
                lanes = List(posts.size - 1) { builder.lane((posts[it] + posts[it + 1]) / 2f) },
                orbitEntry = builder.sensor(Shape.box(30f, 8f), Playfield.ORBIT_X, Playfield.ORBIT_ENTRY_Y),
                orbitTop = builder.sensor(Shape.box(30f, 8f), Playfield.ORBIT_X, Playfield.ORBIT_TOP_Y),
                saucer = builder.sensor(Shape.circle(Playfield.SAUCER_RADIUS), Playfield.SAUCER_X, Playfield.SAUCER_Y),
                saucerHalo = builder.saucerPicture(),
                drain = builder.sensor(Shape.box(Playfield.PLAYFIELD_RIGHT - Playfield.LEFT, 14f), Playfield.CENTER_X, Playfield.DRAIN_Y),
                orbitLamp = builder.lamp(Playfield.ORBIT_X, Playfield.ORBIT_WALL_BOTTOM + 24f, size = 14f).first,
            )
            builder.gate()
            table.raiseTargets()
            return table
        }
    }
}

/** Makes a standing drop target's body at ([x], [y]). */
private fun PhysicsWorld.targetBody(x: Float, y: Float): RigidBody {
    val body = rigidBody(Shape.box(Playfield.TARGET_WIDTH, Playfield.TARGET_HEIGHT), x, y, material = Table.WALL, kind = BodyKind.STATIC)
    rigidBodies.setLayers(body, Table.WALLS, CollisionLayers.ALL)
    return body
}

/** The steps of [Table.build], one function per kind of part. */
private class TableBuilder(val world: PhysicsWorld, val commands: Commands, val art: Art) {
    val bodies = world.rigidBodies

    /** The outer walls, the rounded top, the plunger lane, the guides to the flippers and the posts. */
    fun buildWalls() {
        val thick = 8f
        val half = thick / 2f
        // The left and right outer walls, their inner faces on Playfield.LEFT and RIGHT.
        wall(Playfield.LEFT - half, Playfield.ARC_CENTER_Y, Playfield.LEFT - half, Playfield.SLING_TOP_Y + 10f, thick, Tuning.CYAN)
        wall(Playfield.RIGHT + half, Playfield.ARC_CENTER_Y, Playfield.RIGHT + half, Playfield.BOTTOM + 4f, thick, Tuning.CYAN)
        // The rounded top: short straight walls around a half circle, each a little longer than
        // its share so their ends overlap and the ball rolls smoothly from one to the next.
        val radius = Playfield.ARC_RADIUS + half
        val count = Playfield.ARC_SEGMENTS
        for (i in 0 until count) {
            val a0 = Playfield.ARC_START + (Playfield.ARC_END - Playfield.ARC_START) * i / count
            val a1 = Playfield.ARC_START + (Playfield.ARC_END - Playfield.ARC_START) * (i + 1) / count
            val x0 = Playfield.arcX(a0, radius)
            val y0 = Playfield.arcY(a0, radius)
            wall(x0, y0, Playfield.arcX(a1, radius), Playfield.arcY(a1, radius), thick, Tuning.CYAN)
        }
        // The bottom, under the drain and the plunger.
        wall(Playfield.LEFT - thick, Playfield.BOTTOM + 8f, Playfield.RIGHT + thick, Playfield.BOTTOM + 8f, 16f, Tuning.CYAN, isLit = false)
        // The plunger lane's inner wall.
        val laneX = Playfield.LANE_WALL_X
        wall(laneX, Playfield.LANE_WALL_TOP, laneX, Playfield.BOTTOM + 4f, Playfield.LANE_WALL_THICKNESS, Tuning.MAGENTA)
        // The guides from the slingshots' bottom corners down to the flippers' pivots.
        val guideTopX = Playfield.SLING_OUTER_X - 2f
        val guideTopY = Playfield.SLING_BOTTOM_Y - 2f
        val guideBottomX = Playfield.LEFT_FLIPPER_X - 7f
        val guideBottomY = Playfield.FLIPPER_Y - 10f
        wall(guideTopX, guideTopY, guideBottomX, guideBottomY, 6f, Tuning.AMBER)
        wall(Playfield.mirror(guideTopX), guideTopY, Playfield.mirror(guideBottomX), guideBottomY, 6f, Tuning.AMBER)
        // A short slope from the lane wall down onto the upper flipper's pivot, so a ball cannot
        // come to rest in the corner between them.
        val upperX = Playfield.UPPER_FLIPPER_X
        val upperY = Playfield.UPPER_FLIPPER_Y
        post(Playfield.PLAYFIELD_RIGHT - 3f, upperY - 34f, upperX + 5f, upperY - 12f, 3f, Tuning.MAGENTA)
        // The orbit's inner wall and the posts between the top lanes are rounded, so the ball
        // glances off their ends.
        post(Playfield.ORBIT_WALL_X, Playfield.ORBIT_WALL_TOP, Playfield.ORBIT_WALL_X, Playfield.ORBIT_WALL_BOTTOM, 3f, Tuning.MAGENTA)
        for (x in Playfield.LANE_POSTS) post(x, Playfield.LANE_POST_TOP, x, Playfield.LANE_POST_BOTTOM, 3f, Tuning.AMBER)
    }

    /**
     * Adds a static wall [thickness] thick along the line from ([x0], [y0]) to ([x1], [y1]): a box
     * as long as the line, turned to lie along it. A static body never moves; it is the table's
     * furniture. When [isLit], a neon tube is drawn along it.
     */
    fun wall(x0: Float, y0: Float, x1: Float, y1: Float, thickness: Float, color: Color, isLit: Boolean = true) {
        val length = distance(x0, y0, x1, y1)
        val angle = atan2(y1 - y0, x1 - x0)
        val x = (x0 + x1) / 2f
        val y = (y0 + y1) / 2f
        val body = world.rigidBody(Shape.box(length + 1f, thickness), x, y, angle = angle, material = Table.WALL, kind = BodyKind.STATIC)
        bodies.setLayers(body, Table.WALLS, CollisionLayers.ALL)
        if (isLit) tube(x, y, length, angle, color)
    }

    /** Adds a static post: a capsule from ([x0], [y0]) to ([x1], [y1]), [radius] round, rubbery. */
    fun post(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, color: Color) {
        val length = distance(x0, y0, x1, y1)
        val angle = atan2(y1 - y0, x1 - x0)
        val x = (x0 + x1) / 2f
        val y = (y0 + y1) / 2f
        val body = world.rigidBody(Shape.capsule(length, radius), x, y, angle = angle, material = Table.RUBBER, kind = BodyKind.STATIC)
        bodies.setLayers(body, Table.WALLS, CollisionLayers.ALL)
        tube(x, y, length + 2f * radius, angle, color)
    }

    /** Spawns a neon tube centred on ([x], [y]), [length] long and turned by [angle]: a soft glow under a bright core. */
    fun tube(x: Float, y: Float, length: Float, angle: Float, color: Color) {
        commands.spawn {
            add(Transform, Transform(x, y, rotation = angle))
            val glow = color.withAlpha(0.55f)
            add(Sprite, Sprite(art.tubeGlow, width = length + 6f, height = 16f, color = glow, layer = Tuning.LAYER_WALL_GLOW))
        }
        commands.spawn {
            add(Transform, Transform(x, y, rotation = angle))
            add(Sprite, Sprite(art.whitePixel, width = length, height = 2.5f, color = color, layer = Tuning.LAYER_WALLS))
        }
    }

    /**
     * Adds a flipper with its pivot at ([x], [y]), [length] from the pivot's centre to the tip's,
     * and its sprite. A left flipper points right and swings anticlockwise; a right one points left
     * and swings clockwise.
     */
    fun flipper(x: Float, y: Float, length: Float, baseRadius: Float, isLeft: Boolean): Flipper {
        val direction = if (isLeft) 1f else -1f
        // The bat's outline, made around its pivot so the body's origin, and the sprite's, is the pivot.
        val shape = Shape.polygon(batOutline(length, baseRadius, Tuning.FLIPPER_TIP_RADIUS, direction))
        // At rest the bat points down towards the middle: clockwise for the left one, anticlockwise for the right.
        val restAngle = direction * Tuning.FLIPPER_REST_ANGLE
        val body = world.rigidBody(shape, x, y, angle = restAngle, density = Tuning.FLIPPER_DENSITY, material = Table.FLIPPER_RUBBER)
        bodies.setLayers(body, Table.MOVING, Table.MOVING_MASK)
        // A hinge to a fixed point of the world: the bat can only turn about its pivot. The hinge's
        // angle is how far the world has turned against the bat, so it grows as the left bat turns
        // anticlockwise and shrinks as the right bat turns clockwise. The limits keep it between
        // rest and fully up, so the motor needs no aim: it just pushes towards one limit or the other.
        val hinge = world.joints.hinge(body, JointEnd.WORLD, x, y)
        if (isLeft) {
            world.joints.setLimits(hinge, lower = 0f, upper = Tuning.FLIPPER_SWING)
        } else {
            world.joints.setLimits(hinge, lower = -Tuning.FLIPPER_SWING, upper = 0f)
        }
        // A body on a hinge to the world turns at minus the motor's speed, so a positive speed
        // turns it anticlockwise: up for the left bat, down for the right ones.
        val flipper = Flipper(body, hinge, upSpeed = direction * Tuning.FLIPPER_UP_SPEED)
        flipper.drive(world.joints, up = false)
        spawnFlipperSprite(body, length, isLeft, x, y, restAngle)
        return flipper
    }

    /**
     * Returns the outline of a flipper bat as at most 16 points: the round end about the pivot at
     * (0, 0), [baseRadius] round, the round tip [length] along x in [direction], [tipRadius]
     * round, and the two straight edges that touch both.
     */
    private fun batOutline(length: Float, baseRadius: Float, tipRadius: Float, direction: Float): List<Vec2> {
        // The straight edges lean in towards the tip by this angle, as the bat narrows.
        val lean = asin((baseRadius - tipRadius) / length)
        val side = PI.toFloat() / 2f - lean
        val points = ArrayList<Vec2>()
        val tipPoints = 7
        for (i in 0 until tipPoints) {
            val a = -side + 2f * side * i / (tipPoints - 1)
            points += Vec2(direction * (length + tipRadius * cos(a)), tipRadius * sin(a))
        }
        val basePoints = 9
        for (i in 0 until basePoints) {
            val a = side + (2f * PI.toFloat() - 2f * side) * i / (basePoints - 1)
            points += Vec2(direction * baseRadius * cos(a), baseRadius * sin(a))
        }
        return points
    }

    /**
     * Spawns the sprite that follows a flipper's [body]. The picture's pivot bolt is at 14.5 % of
     * its width, so that is its origin; a right flipper mirrors it about that point.
     */
    private fun spawnFlipperSprite(body: RigidBody, length: Float, isLeft: Boolean, x: Float, y: Float, angle: Float) {
        // In the picture the pivot's centre and the tip's are 207 texels apart.
        val scale = length / 207f
        val picture = art.flipper
        val sprite = Sprite(picture, width = picture.width * scale, height = picture.height * scale, layer = Tuning.LAYER_FLIPPERS)
        sprite.originX = 37f / art.flipper.width
        sprite.isFlippedX = !isLeft
        spawnFollower(body, sprite, x, y, angle)
    }

    /**
     * Spawns an entity that shows [sprite] and follows [body]. After every physics step its
     * `Transform` is moved and turned to the body's origin, and `Interpolated` draws it between
     * the last two steps, so it moves smoothly at any frame rate. Until the first step, on the
     * title screen where nothing steps the world, it stays where it starts, so it starts where the
     * body was made: at ([x], [y]), turned by [angle].
     */
    private fun spawnFollower(body: RigidBody, sprite: Sprite, x: Float, y: Float, angle: Float = 0f) {
        commands.spawn {
            add(Transform, Transform(x, y, rotation = angle))
            add(Sprite, sprite)
            add(PhysicsBody, PhysicsBody.of(body, world))
            add(Interpolated, Interpolated)
        }
    }

    /** Adds the plunger, a kinematic block that moves only where it is told, and its sprite. */
    fun plunger(): Plunger {
        val body = world.rigidBody(
            Shape.box(Playfield.PLUNGER_WIDTH, Playfield.PLUNGER_HEIGHT),
            Playfield.PLUNGER_X,
            Playfield.PLUNGER_REST_Y,
            material = Table.WALL,
            kind = BodyKind.KINEMATIC,
        )
        bodies.setLayers(body, Table.MOVING, Table.MOVING_MASK)
        val height = 110f
        val sprite = Sprite(art.plunger, width = height * art.plunger.aspectRatio, height = height, layer = Tuning.LAYER_PLUNGER)
        // The rubber tip at the top of the picture sits on the block.
        sprite.originY = 0.04f
        spawnFollower(body, sprite, Playfield.PLUNGER_X, Playfield.PLUNGER_REST_Y)
        return Plunger(body)
    }

    /**
     * Adds the one-way gate at the top of the plunger lane: a light flap on a hinge at its right
     * end. Gravity holds it on its lower limit, so a ball coming down rolls off it to the left,
     * and a ball coming up lifts it and passes.
     */
    fun gate() {
        val shape = Shape.box(Playfield.GATE_LENGTH, 4f, x = -Playfield.GATE_LENGTH / 2f)
        val body = world.rigidBody(
            shape,
            Playfield.GATE_HINGE_X,
            Playfield.GATE_HINGE_Y,
            angle = Playfield.GATE_REST_ANGLE,
            density = 0.03f,
            material = Table.WALL,
        )
        bodies.setLayers(body, Table.MOVING, Table.MOVING_MASK)
        val hinge = world.joints.hinge(body, JointEnd.WORLD, Playfield.GATE_HINGE_X, Playfield.GATE_HINGE_Y)
        // Opening lifts the flap's free end, a clockwise turn, which the hinge counts as negative.
        world.joints.setLimits(hinge, lower = -Playfield.GATE_OPEN, upper = 0f)
        val sprite = Sprite(art.whitePixel, width = Playfield.GATE_LENGTH, height = 3f, color = Tuning.AMBER, layer = Tuning.LAYER_WALLS)
        sprite.originX = 1f
        spawnFollower(body, sprite, Playfield.GATE_HINGE_X, Playfield.GATE_HINGE_Y, Playfield.GATE_REST_ANGLE)
    }

    /** Adds a pop bumper at ([x], [y]): a static circle, its cap and a halo that lights when hit. */
    fun bumper(x: Float, y: Float): Bumper {
        val radius = Playfield.BUMPER_RADIUS
        val body = world.rigidBody(Shape.circle(radius), x, y, material = Table.RUBBER, kind = BodyKind.STATIC)
        bodies.setLayers(body, Table.WALLS, CollisionLayers.ALL)
        val size = 2f * radius + 6f
        val cap = Sprite(art.bumper, width = size, height = size, layer = Tuning.LAYER_BUMPERS)
        val haloSize = size * 2.6f
        val halo = Sprite(art.glow, width = haloSize, height = haloSize, color = Tuning.CYAN.withAlpha(0f), layer = Tuning.LAYER_FLASH)
        spawnPicture(x, y, cap)
        spawnPicture(x, y, halo)
        return Bumper(body, x, y, cap, halo)
    }

    /**
     * Adds a slingshot: a static triangle against the side wall above a flipper. Its long edge
     * faces up and towards the middle; the right one mirrors the left.
     */
    fun slingshot(isLeft: Boolean): Slingshot {
        val inner = if (isLeft) Playfield.SLING_INNER_X else Playfield.mirror(Playfield.SLING_INNER_X)
        val outer = if (isLeft) Playfield.SLING_OUTER_X else Playfield.mirror(Playfield.SLING_OUTER_X)
        val top = Playfield.SLING_TOP_Y
        val bottom = Playfield.SLING_BOTTOM_Y
        val x = (inner + outer) / 2f
        val y = (top + bottom) / 2f
        // The corners around the middle of the triangle's box, where the body and its sprite are.
        val corners = listOf(Vec2(inner - x, top - y), Vec2(inner - x, bottom - y), Vec2(outer - x, bottom - y))
        val body = world.rigidBody(Shape.polygon(corners), x, y, material = Table.WALL, kind = BodyKind.STATIC)
        bodies.setLayers(body, Table.WALLS, CollisionLayers.ALL)
        val width = kotlin.math.abs(outer - inner)
        val sprite = Sprite(art.slingshot, width = width, height = bottom - top, layer = Tuning.LAYER_SLINGS, isFlippedX = !isLeft)
        val halo = Sprite(art.glow, width = width * 1.6f, height = (bottom - top) * 1.3f, layer = Tuning.LAYER_FLASH)
        halo.color = Tuning.AMBER.withAlpha(0f)
        spawnPicture(x, y, sprite)
        spawnPicture(x + (outer - inner) * 0.1f, y, halo)
        return Slingshot(body, inner, top, outer, bottom, sprite, halo)
    }

    /** Spawns the two pictures of a drop target at ([x], [y]); [Table.raiseTargets] adds its body. */
    fun dropTarget(x: Float, y: Float): DropTarget {
        val height = Playfield.TARGET_HEIGHT + 2f
        val up = Sprite(art.targetUp, width = height * art.targetUp.aspectRatio, height = height, layer = Tuning.LAYER_TARGETS)
        // The slot picture is wider than tall, so it is turned a quarter to stand in the bank.
        val down = Sprite(art.targetDown, width = height, height = height / art.targetDown.aspectRatio, layer = Tuning.LAYER_TARGETS)
        spawnPicture(x, y, up)
        commands.spawn {
            add(Transform, Transform(x, y, rotation = PI.toFloat() / 2f))
            add(Sprite, down)
        }
        return DropTarget(x, y, up, down)
    }

    /** Adds the sensor and the lamp of a top lane centred on [x]. */
    fun lane(x: Float): Lane {
        val sensor = sensor(Shape.box(24f, 10f), x, Playfield.LANE_SENSOR_Y)
        val (lamp, halo) = lamp(x, Playfield.LANE_LAMP_Y, size = 16f)
        return Lane(sensor, x, lamp, halo)
    }

    /** Spawns a playfield lamp of [size] at ([x], [y]) and the halo around it, both dark until lit. */
    fun lamp(x: Float, y: Float, size: Float): Pair<Sprite, Sprite> {
        val lamp = Sprite(art.lamp, width = size, height = size, color = Tuning.LAMP_OFF, layer = Tuning.LAYER_INSERTS)
        val halo = Sprite(art.glow, width = size * 3f, height = size * 3f, layer = Tuning.LAYER_INSERTS - 1)
        halo.color = Tuning.CYAN.withAlpha(0f)
        spawnPicture(x, y, lamp)
        spawnPicture(x, y, halo)
        return lamp to halo
    }

    /** Spawns the saucer's picture and its halo, which glows while it holds the ball, and returns the halo. */
    fun saucerPicture(): Sprite {
        val size = 34f
        spawnPicture(Playfield.SAUCER_X, Playfield.SAUCER_Y, Sprite(art.saucer, width = size, height = size, layer = Tuning.LAYER_SAUCER))
        val halo = Sprite(art.glow, width = size * 3f, height = size * 3f, layer = Tuning.LAYER_SAUCER - 1)
        halo.color = Tuning.AMBER.withAlpha(0f)
        spawnPicture(Playfield.SAUCER_X, Playfield.SAUCER_Y, halo)
        return halo
    }

    /**
     * Adds a sensor of [shape] at ([x], [y]): a static body with [ContactResponse.SENSE], which
     * pushes nothing and only reports what comes into it, in `world.events.sensorsEntered`. The
     * lanes, the orbit, the saucer and the drain are sensors, so the ball rolls through them.
     */
    fun sensor(shape: Shape, x: Float, y: Float): RigidBody {
        val body = world.rigidBody(shape, x, y, kind = BodyKind.STATIC)
        bodies.setLayers(body, Table.WALLS, CollisionLayers.ALL)
        bodies.setResponse(body, ContactResponse.SENSE)
        return body
    }

    /** Spawns an entity that shows [sprite] at ([x], [y]) and never moves. */
    fun spawnPicture(x: Float, y: Float, sprite: Sprite) {
        commands.spawn {
            add(Transform, Transform(x, y))
            add(Sprite, sprite)
        }
    }

    private fun distance(x0: Float, y0: Float, x1: Float, y1: Float): Float = sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))

    override fun toString(): String = "TableBuilder(world=$world)"
}

/** Spawns the playfield artwork under the whole table, from its top-left corner. */
fun Commands.spawnPlayfieldArt(region: TextureRegion) {
    val sprite = Sprite(region, width = Playfield.RIGHT - Playfield.LEFT, height = Playfield.BOTTOM - 17f, layer = Tuning.LAYER_PLAYFIELD)
    sprite.originX = 0f
    sprite.originY = 0f
    spawn {
        add(Transform, Transform(Playfield.LEFT, 17f))
        add(Sprite, sprite)
    }
}
