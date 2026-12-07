package klyph.topple

import kotlin.math.PI

// The three levels, as plain Kotlin data: what each piece of a tower is and where it stands, which
// pieces are bolted together, where the goblins stand, and which walls and floors are solid stone.
// x grows to the right and y down; the ground's top is at Tuning.GROUND_Y, and every piece is placed
// by the y of its bottom edge, so a piece on top of another starts at the other's top.

/** What a piece of a tower is made of and how big it is lying flat, in world units. */
enum class PieceKind(val width: Float, val height: Float, val isWood: Boolean) {
    STONE_BLOCK(16f, 16f, isWood = false),
    STONE_SLAB(32f, 16f, isWood = false),
    LONG_PLANK(64f, 8f, isWood = true),
    SHORT_PLANK(32f, 8f, isWood = true),
    ;

    /** How heavy the piece is for its area. */
    val density: Float get() = if (isWood) Tuning.WOOD_DENSITY else Tuning.STONE_DENSITY
}

/** How a piece lies: flat as it is drawn, or stood on its end, a quarter turn round. */
enum class Lie { FLAT, UPRIGHT }

/** A piece of a tower: a [kind] lying as [lie] says, centred on [x], with its bottom edge at [bottom]. */
class Piece(val kind: PieceKind, val x: Float, val bottom: Float, val lie: Lie) {
    /** How tall the piece stands as it lies. */
    val standingHeight: Float get() = if (lie == Lie.UPRIGHT) kind.width else kind.height

    /** The y of the piece's middle, which is where its body is made. */
    val y: Float get() = bottom - standingHeight / 2

    /** The y of the piece's top edge, where the next piece up stands. */
    val top: Float get() = bottom - standingHeight

    /** How far the piece is turned: a quarter turn when upright. */
    val rotation: Float get() = if (lie == Lie.UPRIGHT) QUARTER_TURN else 0f

    override fun toString(): String = "Piece($kind at $x, bottom $bottom, $lie)"
}

private const val QUARTER_TURN = (PI / 2).toFloat()

/**
 * An iron bolt holding the pieces numbered [first] and [second] together at ([x], [y]), which
 * should be where they meet. It becomes a weld that snaps when pulled too hard.
 */
class BoltSpot(val first: Int, val second: Int, val x: Float, val y: Float) {
    override fun toString(): String = "BoltSpot($first-$second at $x, $y)"
}

/** Where a goblin guard stands: centred on [x], its feet at [bottom]. */
class GoblinSpot(val x: Float, val bottom: Float) {
    override fun toString(): String = "GoblinSpot($x, $bottom)"
}

/**
 * A block of solid stone that never moves, such as a castle wall or a raised floor, from tile
 * ([column], [row]) for [columns] tiles across and [rows] down. It becomes tiles of the physics
 * world's solid grid.
 */
class Wall(val column: Int, val row: Int, val columns: Int, val rows: Int) {
    val left: Float get() = column * Tuning.TILE
    val top: Float get() = row * Tuning.TILE
    val width: Float get() = columns * Tuning.TILE
    val height: Float get() = rows * Tuning.TILE

    override fun toString(): String = "Wall($column, $row, ${columns}x$rows)"
}

/** One throw the autopilot plans for a level: the sling's angle above the horizon and how far it is pulled, 0 to 1. */
class Throw(val angle: Float, val power: Float) {
    override fun toString(): String = "Throw(angle=$angle, power=$power)"
}

/** A level: its [number] from 1, its [name], and everything in it. */
class Level(
    val number: Int,
    val name: String,
    val pieces: List<Piece>,
    val bolts: List<BoltSpot>,
    val goblins: List<GoblinSpot>,
    val walls: List<Wall>,
    /** Where the goblins' banners stand, as decoration: x and the y they stand on. */
    val banners: List<GoblinSpot>,
    /** The throws the autopilot tries, in turn. */
    val plan: List<Throw>,
) {
    override fun toString(): String = "Level($number, $name, ${pieces.size} pieces, ${goblins.size} goblins)"
}

/** Collects a level's pieces, bolts and goblins; [buildLevel] makes one and returns the [Level]. */
class LevelBuilder {
    val pieces = mutableListOf<Piece>()
    val bolts = mutableListOf<BoltSpot>()
    val goblins = mutableListOf<GoblinSpot>()
    val walls = mutableListOf<Wall>()
    val banners = mutableListOf<GoblinSpot>()
    val plan = mutableListOf<Throw>()

    /** Adds a piece of [kind] centred on [x] with its bottom at [bottom], and returns its number, for [bolt]. */
    fun piece(kind: PieceKind, x: Float, bottom: Float, lie: Lie = Lie.FLAT): Int {
        pieces += Piece(kind, x, bottom, lie)
        return pieces.lastIndex
    }

    /** Returns the y of the top edge of the piece numbered [index]. */
    fun topOf(index: Int): Float = pieces[index].top

    /** Bolts the pieces numbered [first] and [second] together at ([x], [y]). */
    fun bolt(first: Int, second: Int, x: Float, y: Float) {
        bolts += BoltSpot(first, second, x, y)
    }

    /** Stands a goblin guard centred on [x] with its feet at [bottom]. */
    fun goblin(x: Float, bottom: Float) {
        goblins += GoblinSpot(x, bottom)
    }

    override fun toString(): String = "LevelBuilder(${pieces.size} pieces)"
}

/** Returns level [number], called [name], with what [build] adds to it. */
fun buildLevel(number: Int, name: String, build: LevelBuilder.() -> Unit): Level {
    val builder = LevelBuilder().apply(build)
    return with(builder) { Level(number, name, pieces, bolts, goblins, walls, banners, plan) }
}

/** The three levels, easiest first. */
object Levels {
    private const val GROUND = Tuning.GROUND_Y

    /** Level 1: three goblins on simple towers of stone and wood, nothing holding them together. */
    val gatehouse: Level = buildLevel(1, "The Gatehouse") {
        // A plank on two short stone pillars, a goblin on top.
        for (x in listOf(696f, 744f)) {
            piece(PieceKind.STONE_BLOCK, x, GROUND)
            piece(PieceKind.STONE_BLOCK, x, GROUND - 16f)
        }
        val deck = piece(PieceKind.LONG_PLANK, 720f, GROUND - 32f)
        goblin(720f, topOf(deck))
        // A goblin on the ground, behind a low stone wall.
        val slab = piece(PieceKind.STONE_SLAB, 834f, GROUND)
        piece(PieceKind.STONE_BLOCK, 834f, topOf(slab))
        goblin(870f, GROUND)
        // A plank on two planks stood on end, a goblin and a stone on top.
        piece(PieceKind.LONG_PLANK, 976f, GROUND, Lie.UPRIGHT)
        val post = piece(PieceKind.LONG_PLANK, 1024f, GROUND, Lie.UPRIGHT)
        val roof = piece(PieceKind.LONG_PLANK, 1000f, topOf(post))
        goblin(996f, topOf(roof))
        piece(PieceKind.STONE_BLOCK, 1022f, topOf(roof))
        banners += GoblinSpot(1090f, GROUND)
        plan += Throw(angle = 0.42f, power = 0.84f)
        plan += Throw(angle = 0.41f, power = 0.95f)
        plan += Throw(angle = 0.44f, power = 0.94f)
        plan += Throw(angle = 0.30f, power = 0.92f)
    }

    /** Level 2: planks bolted into frames and a bridge, which hold together until a hit snaps the bolts. */
    val boltedBridge: Level = buildLevel(2, "The Bolted Bridge") {
        // A frame of two storeys: planks on end with planks across them, bolted at every corner.
        val left = piece(PieceKind.LONG_PLANK, 736f, GROUND, Lie.UPRIGHT)
        val right = piece(PieceKind.LONG_PLANK, 784f, GROUND, Lie.UPRIGHT)
        val floor = piece(PieceKind.LONG_PLANK, 760f, topOf(left))
        bolt(left, floor, 736f, topOf(left) - 2f)
        bolt(right, floor, 784f, topOf(right) - 2f)
        goblin(760f, topOf(floor))
        val upperLeft = piece(PieceKind.SHORT_PLANK, 740f, topOf(floor), Lie.UPRIGHT)
        val upperRight = piece(PieceKind.SHORT_PLANK, 780f, topOf(floor), Lie.UPRIGHT)
        bolt(upperLeft, floor, 740f, topOf(floor) + 2f)
        bolt(upperRight, floor, 780f, topOf(floor) + 2f)
        val roof = piece(PieceKind.LONG_PLANK, 760f, topOf(upperLeft))
        bolt(upperLeft, roof, 740f, topOf(upperLeft) - 2f)
        bolt(upperRight, roof, 780f, topOf(upperRight) - 2f)
        goblin(760f, topOf(roof))
        // A bridge of two planks on three stone pillars, bolted to the pillars, a goblin on each span.
        val pillarTops = listOf(920f, 984f, 1048f).map { x ->
            piece(PieceKind.STONE_BLOCK, x, GROUND)
            piece(PieceKind.STONE_BLOCK, x, GROUND - 16f)
            piece(PieceKind.STONE_BLOCK, x, GROUND - 32f)
        }
        for (span in 0 until 2) {
            val from = pillarTops[span]
            val to = pillarTops[span + 1]
            val deck = piece(PieceKind.LONG_PLANK, 952f + span * 64f, topOf(from))
            bolt(from, deck, 924f + span * 64f, topOf(from) + 2f)
            bolt(to, deck, 980f + span * 64f, topOf(to) + 2f)
            goblin(952f + span * 64f, topOf(deck))
        }
        banners += GoblinSpot(860f, GROUND)
        plan += Throw(angle = 0.40f, power = 0.90f)
        plan += Throw(angle = 0.45f, power = 0.96f)
        plan += Throw(angle = 0.36f, power = 0.86f)
        plan += Throw(angle = 0.50f, power = 1.00f)
    }

    /** Level 3: a goblin behind a high wall, which only a lob reaches, and a bolted tower on a raised castle floor. */
    val highWall: Level = buildLevel(3, "The High Wall") {
        // The wall, two tiles thick and seven high, and the castle floor, three tiles above the ground.
        walls += Wall(column = 36, row = 13, columns = 2, rows = 7)
        walls += Wall(column = 60, row = 17, columns = 14, rows = 3)
        val floorTop = 17 * Tuning.TILE
        // Behind the wall.
        goblin(690f, GROUND)
        piece(PieceKind.STONE_BLOCK, 712f, GROUND)
        // A bolted tower on the castle floor.
        val left = piece(PieceKind.LONG_PLANK, 1000f, floorTop, Lie.UPRIGHT)
        val right = piece(PieceKind.LONG_PLANK, 1048f, floorTop, Lie.UPRIGHT)
        val roof = piece(PieceKind.LONG_PLANK, 1024f, topOf(left))
        bolt(left, roof, 1000f, topOf(left) - 2f)
        bolt(right, roof, 1048f, topOf(right) - 2f)
        goblin(1024f, topOf(roof))
        // A stone shelter further in, with a goblin on its roof.
        for (x in listOf(1086f, 1118f)) {
            piece(PieceKind.STONE_BLOCK, x, floorTop)
            piece(PieceKind.STONE_BLOCK, x, floorTop - 16f)
        }
        val shelter = piece(PieceKind.LONG_PLANK, 1102f, floorTop - 32f)
        goblin(1102f, topOf(shelter))
        banners += GoblinSpot(1160f, floorTop)
        plan += Throw(angle = 1.20f, power = 0.90f)
        plan += Throw(angle = 0.50f, power = 1.00f)
        plan += Throw(angle = 0.90f, power = 1.00f)
        plan += Throw(angle = 0.70f, power = 1.00f)
    }

    val all: List<Level> = listOf(gatehouse, boltedBridge, highWall)

    override fun toString(): String = "Levels(${all.size})"
}
