package klyph.physics

import klyph.app.Resources
import klyph.entity.Entity
import klyph.entity.Transform
import klyph.entity.World
import klyph.scene.Scene
import klyph.scene.buildScene
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * A world per scene, from `SceneBuilder.addPhysics`. An app needs a window, so [Stage] stands in for
 * `App.scenes` and the frame loop as klyph runs them: a scene's actions run in the order added as
 * it enters and leaves, only the top scene's fixed-step systems run, and the entities a scene
 * created go when it leaves, after its exit actions. Each [Play] adds what `addPhysics` adds, an
 * enter action that makes the world and a fixed-step system that steps it, where the test calls it.
 */
class ScenePhysicsTest {
    /** A scene as a test builds it: its enter and exit actions and its fixed-step systems, in the order added. */
    private class Play(name: String) {
        val scene: Scene = buildScene(name) {}
        val enter = ArrayList<(Stage) -> Unit>()
        val exit = ArrayList<(Stage) -> Unit>()
        val fixed = ArrayList<(Stage) -> Unit>()

        /** The worlds [addPhysics] added, whose holders are entities of this scene. */
        val worlds = ArrayList<SceneWorld>()

        /** Adds what `SceneBuilder.addPhysics` adds, here, and returns the world it keeps. */
        fun addPhysics(create: () -> PhysicsWorld = { PhysicsWorld() }): SceneWorld {
            val world = SceneWorld(create)
            worlds += world
            enter += { stage -> stage.worlds.enter(world) }
            fixed += { stage -> world.step(stage.entities, DT, appHasWorld = stage.resources.has<Physics>()) }
            return world
        }

        override fun toString(): String = "Play(${scene.name})"
    }

    private class Stage : SceneOrder {
        val entities = World()
        val resources = Resources()
        val worlds = SceneWorlds(this, entities) { frame }

        /** The frame now, as `Time.frameCount`; [fixedStep] ends one. */
        var frame = 0L
        private val plays = ArrayList<Play>()

        /** The entities each play on the stack created, index for index with [plays]. */
        private val owned = ArrayList<MutableList<Entity>>()

        override val top: Scene? get() = plays.lastOrNull()?.scene

        override fun contains(scene: Scene): Boolean = plays.any { it.scene === scene }

        /** `app.physicsOrNull`. */
        fun physicsOrNull(): Physics? = resources.physicsOrNull(top) { worlds }

        /** `app.physics`. */
        fun physics(): Physics = checkNotNull(physicsOrNull())

        /** Creates an entity owned by the play on top, as a scene's action or system does. */
        fun create(): Entity = entities.create().also { owned.last() += it }

        /**
         * Pushes [play] and runs its enter actions. If one throws, the play leaves again and the
         * entities it created go, as klyph's stack does, and the exception propagates.
         */
        fun push(play: Play) {
            plays += play
            val created = ArrayList<Entity>()
            owned += created
            val holders = play.worlds.map { it.holder }
            try {
                for (action in play.enter) action(this)
            } catch (e: Throwable) {
                adoptHolders(play, holders, created)
                leave()
                throw e
            }
            adoptHolders(play, holders, created)
        }

        /** Adds to [created] the holder each world of [play] made since [holders], an entity of the entering scene. */
        private fun adoptHolders(play: Play, holders: List<Entity?>, created: MutableList<Entity>) {
            play.worlds.forEachIndexed { i, world ->
                val holder = world.holder
                if (holder != null && holder != holders[i]) created += holder
            }
        }

        /** Runs the top play's exit actions, then removes it and destroys the entities it created. */
        fun pop() {
            val play = plays.last()
            for (action in play.exit) action(this)
            leave()
        }

        private fun leave() {
            plays.removeAt(plays.lastIndex)
            owned.removeAt(owned.lastIndex).forEach { if (entities.isAlive(it)) entities.destroy(it) }
        }

        /**
         * Makes every play leave, top first, then destroys their entities and pushes [play], as
         * `scenes.replace` does in one pass.
         */
        fun replace(play: Play) {
            val leaving = ArrayList<Entity>()
            while (plays.isNotEmpty()) {
                for (action in plays.last().exit) action(this)
                plays.removeAt(plays.lastIndex)
                leaving += owned.removeAt(owned.lastIndex)
            }
            leaving.forEach { if (entities.isAlive(it)) entities.destroy(it) }
            push(play)
        }

        /** Runs one fixed step, the top play's fixed-step systems in the order added, and ends the frame. */
        fun fixedStep() {
            val play = plays.lastOrNull()
            if (play != null) for (system in play.fixed) system(this)
            frame++
        }

        override fun toString(): String = "Stage(plays=$plays)"
    }

    private fun Stage.link(world: PhysicsWorld, body: RigidBody, bound: Boolean): Entity {
        val entity = create()
        entities.add(entity, Transform, Transform(x = -1f, y = -1f))
        entities.add(entity, PhysicsBody, if (bound) PhysicsBody.of(body, world) else PhysicsBody.of(body))
        return entity
    }

    private fun Stage.transformOf(entity: Entity): Transform = entities.get(entity, Transform)

    @Test
    fun aPushedSceneFreezesTheWorldBelowAndAPopResumesItOnTheSameStep() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        var box = RigidBody(0)
        level.enter += { box = it.physics().world.rigidBody(Shape.box(10f, 10f), 100f, 0f) }
        stage.push(level)
        repeat(5) { stage.fixedStep() }
        val physics = stage.physics()
        val y = physics.world.rigidBodies.yOf(box)

        stage.push(Play("pause"))
        repeat(10) { stage.fixedStep() }
        assertSame(physics, stage.physics(), "a scene with no world sees the one below")
        assertEquals(5L, physics.stepCount)
        assertEquals(y, physics.world.rigidBodies.yOf(box))

        stage.pop()
        stage.fixedStep()
        assertEquals(6L, physics.stepCount)
        assertTrue(physics.world.rigidBodies.yOf(box) > y, "it falls again")
    }

    @Test
    fun systemsAddedBeforeTheWorldSeeItBeforeTheStepAndThoseAddedAfterSeeItAfter() {
        val stage = Stage()
        val level = Play("level")
        val before = ArrayList<Long>()
        val after = ArrayList<Long>()
        level.fixed += { before += it.physics().stepCount }
        level.addPhysics()
        level.fixed += { after += it.physics().stepCount }
        stage.push(level)
        repeat(3) { stage.fixedStep() }
        assertEquals(listOf(0L, 1L, 2L), before)
        assertEquals(listOf(1L, 2L, 3L), after)
    }

    @Test
    fun aSceneThatEntersAgainGetsAFreshWorld() {
        val stage = Stage()
        var made = 0
        val level = Play("level")
        level.addPhysics { made++; PhysicsWorld() }
        level.enter += { it.physics().world.rigidBody(Shape.box(10f, 10f), 100f, 0f) }
        stage.push(level)
        repeat(3) { stage.fixedStep() }
        val first = stage.physics()

        stage.pop()
        assertNull(stage.physicsOrNull())
        stage.push(level)
        val second = stage.physics()
        assertNotSame(first, second)
        assertNotSame(first.world, second.world)
        assertEquals(0L, second.stepCount)
        assertEquals(1, second.world.rigidBodies.size, "only the second entry's crate")
        assertEquals(2, made)
    }

    @Test
    fun aSceneThatReplacesItselfGetsAFreshWorldInTheSamePass() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        stage.push(level)
        stage.fixedStep()
        val first = stage.physics()
        stage.replace(level)
        assertNotSame(first, stage.physics())
        assertEquals(0L, stage.physics().stepCount)
    }

    @Test
    fun onReplaceEachLeavingSceneSeesItsOwnWorld() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        var seenByLevel: Physics? = null
        level.exit += { seenByLevel = it.physicsOrNull() }
        val bonus = Play("bonus").apply { addPhysics() }
        stage.push(level)
        val levelPhysics = stage.physics()
        stage.push(bonus)
        stage.replace(Play("title"))
        assertSame(levelPhysics, seenByLevel, "the bonus, above it, had already left")
        assertNull(stage.physicsOrNull())
    }

    @Test
    fun physicsIsTheTopmostSceneWorldAndThenTheApps() {
        val stage = Stage()
        assertNull(stage.physicsOrNull())
        val app = Physics(PhysicsWorld())
        stage.resources.insert(app)
        assertSame(app, stage.physicsOrNull(), "no scene")

        stage.push(Play("title"))
        assertSame(app, stage.physicsOrNull(), "a scene with no world")
        val level = Play("level").apply { addPhysics() }
        stage.push(level)
        val levelPhysics = stage.physics()
        assertNotSame(app, levelPhysics)
        stage.push(Play("pause"))
        assertSame(levelPhysics, stage.physics(), "a scene with no world over one with a world")
        val bonus = Play("bonus").apply { addPhysics() }
        stage.push(bonus)
        val bonusPhysics = stage.physics()
        assertNotSame(levelPhysics, bonusPhysics)

        stage.pop()
        assertSame(levelPhysics, stage.physics())
        stage.pop()
        stage.pop()
        assertSame(app, stage.physics())
    }

    @Test
    fun theWorldStaysForEveryExitActionAndGoesWithTheSceneEntities() {
        val stage = Stage()
        val level = Play("level")
        var seen: Physics? = null
        level.exit += { seen = it.physicsOrNull() }
        level.addPhysics()
        level.exit += { assertSame(seen, it.physicsOrNull(), "an exit action after addPhysics sees it too") }
        stage.push(level)
        val physics = stage.physics()
        stage.pop()
        assertSame(physics, seen)
        assertNull(stage.physicsOrNull())
        assertEquals(0, stage.entities.count(ScenePhysics), "the holder went with the scene")
    }

    @Test
    fun eachWorldMovesOnlyItsOwnEntities() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        var levelLink: Entity? = null
        level.enter += {
            val world = it.physics().world
            levelLink = it.link(world, world.rigidBody(Shape.box(10f, 10f), 100f, 0f), bound = true)
        }
        stage.push(level)
        val levelCrate = checkNotNull(levelLink)
        repeat(3) { stage.fixedStep() }
        val levelY = stage.transformOf(levelCrate).y
        assertTrue(levelY > 0f, "the level's crate fell")

        val bonus = Play("bonus")
        bonus.addPhysics()
        var bonusLink: Entity? = null
        bonus.enter += {
            val world = it.physics().world
            // The same slot as the level's crate, in another world.
            bonusLink = it.link(world, world.rigidBody(Shape.box(10f, 10f), 300f, 500f), bound = true)
        }
        stage.push(bonus)
        val bonusCrate = checkNotNull(bonusLink)
        repeat(3) { stage.fixedStep() }
        assertEquals(100f, stage.transformOf(levelCrate).x, "the frozen level's crate stays")
        assertEquals(levelY, stage.transformOf(levelCrate).y)
        assertEquals(300f, stage.transformOf(bonusCrate).x)
        assertTrue(stage.transformOf(bonusCrate).y > 500f, "the bonus crate fell")

        stage.pop()
        stage.fixedStep()
        assertTrue(stage.transformOf(levelCrate).y > levelY, "the level's crate falls again")
    }

    @Test
    fun aPausedSceneWorldStandsStill() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        stage.push(level)
        stage.physics().isPaused = true
        repeat(3) { stage.fixedStep() }
        assertEquals(0L, stage.physics().stepCount)
        stage.physics().step(stage.entities, DT)
        assertEquals(1L, stage.physics().stepCount, "stepped by hand")
    }

    @Test
    fun aSceneWithTwoWorldsFailsToEnter() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        level.addPhysics()
        val e = assertFailsWith<IllegalStateException> { stage.push(level) }
        assertEquals("Scene level calls addPhysics twice; a scene has one world.", e.message)
        assertNull(stage.top)
        assertNull(stage.physicsOrNull())
    }

    @Test
    fun readingPhysicsBeforeTheWorldIsMadeFailsWhenTheSceneEnters() {
        val stage = Stage()
        val level = Play("level")
        level.enter += { it.physicsOrNull() }
        level.addPhysics()
        val e = assertFailsWith<IllegalStateException> { stage.push(level) }
        assertEquals(
            "Scene level read app.physics in an onEnter action added before addPhysics; call addPhysics first.",
            e.message,
        )

        // Over a scene with a world, the early read would have found that one.
        val table = Play("table").apply { addPhysics() }
        stage.push(table)
        assertFailsWith<IllegalStateException> { stage.push(level) }
        assertSame(table.scene, stage.top)
    }

    @Test
    fun aSceneWhoseEntryFailsLeavesNoWorldBehind() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        var fail = true
        level.enter += { if (fail) error("Level file is missing.") }
        assertFailsWith<IllegalStateException> { stage.push(level) }
        assertNull(stage.physicsOrNull())
        assertEquals(0, stage.entities.count(ScenePhysics))

        fail = false
        stage.push(level)
        assertEquals(0L, stage.physics().stepCount)
        assertEquals(1, stage.entities.count(ScenePhysics))
    }

    @Test
    fun theStepMovesNothingOnceTheSceneHasLeft() {
        val stage = Stage()
        val level = Play("level")
        val world = level.addPhysics()
        stage.push(level)
        val physics = stage.physics()
        stage.pop()
        world.step(stage.entities, DT, appHasWorld = false)
        assertEquals(0L, physics.stepCount)
        assertFalse(stage.entities.isAlive(world.holder!!))
    }

    @Test
    fun aLinkMadeWithoutAWorldIsTheAppWorldsEvenWhenASceneWorldStepsFirst() {
        val stage = Stage()
        val app = Physics(PhysicsWorld())
        stage.resources.insert(app)
        val level = Play("level").apply { addPhysics() }
        stage.push(level)
        val scene = stage.physics()
        // The same slot in both worlds: the app's crate at x 100, the level's at x 300.
        val appCrate = stage.link(app.world, app.world.rigidBody(Shape.box(10f, 10f), 100f, 0f), bound = false)
        val sceneCrate = stage.link(scene.world, scene.world.rigidBody(Shape.box(10f, 10f), 300f, 0f), bound = true)

        // The scene's world steps first, as it would after a pushed scene with a world, then the app's.
        repeat(3) {
            stage.fixedStep()
            app.step(stage.entities, DT)
        }
        assertEquals(100f, stage.transformOf(appCrate).x, "the scene's world left the plain link to the app's")
        assertTrue(stage.transformOf(appCrate).y > 0f, "the app's world moved it")
        assertEquals(300f, stage.transformOf(sceneCrate).x)
        assertTrue(stage.transformOf(sceneCrate).y > 0f)
    }

    @Test
    fun aSceneWorldRejectsALinkMadeWithoutAWorldWhenTheAppHasNone() {
        val stage = Stage()
        val level = Play("level").apply { addPhysics() }
        stage.push(level)
        val world = stage.physics().world
        val crate = stage.link(world, world.rigidBody(Shape.box(10f, 10f), 100f, 0f), bound = false)
        val e = assertFailsWith<IllegalStateException> { stage.fixedStep() }
        assertEquals(
            "Entity $crate is linked without a world, which only the app's own world moves; " +
                "link it with PhysicsBody.of(body, world).",
            e.message,
        )
    }

    @Test
    fun anEarlyReadInAnEarlierFrameDoesNotFailALaterEntry() {
        val stage = Stage()
        val app = Physics(PhysicsWorld())
        stage.resources.insert(app)
        val level = Play("level").apply { addPhysics() }
        stage.push(level)
        stage.fixedStep()
        // The world is lost with its holder, so a read falls back to the app's world and notes the level.
        val holder = checkNotNull(level.worlds.single().holder)
        stage.entities.destroy(holder)
        assertSame(app, stage.physics())
        stage.fixedStep()

        stage.replace(level)
        assertNotSame(app, stage.physics(), "the level entered again with a world of its own")
    }

    private companion object {
        val DT = (1.0 / 60).seconds
    }
}
