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
 * `App.scenes` and the frame loop as klyph runs them: a scene's prepare actions, then its enter
 * actions, run in the order added as it enters, its exit actions as it leaves, only the top scene's
 * fixed-step systems run, and the entities a scene created go when it leaves, after its exit
 * actions. Each [Play] adds what `addPhysics` adds, a prepare action that makes the world and a
 * fixed-step system that steps it, where the test calls it.
 */
class ScenePhysicsTest {
    /** A scene as a test builds it: its prepare, enter and exit actions and fixed-step systems, in the order added. */
    private class Play(name: String) {
        val scene: Scene = buildScene(name) {}
        val prepare = ArrayList<(Stage) -> Unit>()
        val enter = ArrayList<(Stage) -> Unit>()
        val exit = ArrayList<(Stage) -> Unit>()
        val fixed = ArrayList<(Stage) -> Unit>()

        /** The worlds [addPhysics] added, whose holders are entities of this scene. */
        val worlds = ArrayList<SceneWorld>()

        /** Adds what `SceneBuilder.addPhysics` adds, here, and returns the world it keeps. */
        fun addPhysics(create: () -> PhysicsWorld = { PhysicsWorld() }): SceneWorld {
            val world = SceneWorld(create)
            worlds += world
            prepare += { stage -> stage.worlds.enter(world) }
            fixed += { stage -> world.step(stage.entities, DT) }
            return world
        }

        override fun toString(): String = "Play(${scene.name})"
    }

    private class Stage : SceneOrder {
        val entities = World()
        val resources = Resources()
        val worlds = SceneWorlds(this, entities).also { resources.insert(it) }
        private val plays = ArrayList<Play>()

        /** The entities each play on the stack created, index for index with [plays]. */
        private val owned = ArrayList<MutableList<Entity>>()

        override val top: Scene? get() = plays.lastOrNull()?.scene

        override fun contains(scene: Scene): Boolean = plays.any { it.scene === scene }

        /** `app.physicsOrNull`. */
        fun physicsOrNull(): Physics? = physicsOf(top, resources)

        /** `app.physics`. */
        fun physics(): Physics = checkNotNull(physicsOrNull())

        /** Creates an entity owned by the play on top, as a scene's action or system does. */
        fun create(): Entity = entities.create().also { owned.last() += it }

        /**
         * Pushes [play] and runs its prepare, then its enter actions. If one throws, the play leaves again and the
         * entities it created go, as klyph's stack does, and the exception propagates.
         */
        fun push(play: Play) {
            plays += play
            val created = ArrayList<Entity>()
            owned += created
            val stays = play.worlds.map { it.stay }
            try {
                for (action in play.prepare + play.enter) action(this)
            } catch (e: Throwable) {
                adoptHolders(play, stays, created)
                leave()
                throw e
            }
            adoptHolders(play, stays, created)
        }

        /** Adds to [created] the holder of each stay [play] began since [stays], an entity of the entering scene. */
        private fun adoptHolders(play: Play, stays: List<SceneStay?>, created: MutableList<Entity>) {
            play.worlds.forEachIndexed { i, world ->
                val stay = world.stay
                if (stay != null && stay !== stays[i]) created += stay.holder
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

        /** Runs one fixed step: the top play's fixed-step systems in the order added. */
        fun fixedStep() {
            val play = plays.lastOrNull() ?: return
            for (system in play.fixed) system(this)
        }

        override fun toString(): String = "Stage(plays=$plays)"
    }

    private fun Stage.link(body: RigidBody): Entity {
        val entity = create()
        entities.add(entity, Transform, Transform(x = -1f, y = -1f))
        entities.add(entity, PhysicsBody, PhysicsBody.of(body))
        return entity
    }

    private fun Stage.transformOf(entity: Entity): Transform = entities.get(entity, Transform)

    @Test
    fun aPushedSceneFreezesTheWorldBelowAndAPopResumesItOnTheSameStep() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        var box = RigidBody(0L)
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
    fun aLinkSpawnedIntoAPausedSceneWorldIsPlacedByTheFixedStepAndByThePlaceSystem() {
        val stage = Stage()
        val level = Play("level")
        val world = level.addPhysics()
        var box = RigidBody(0L)
        level.enter += {
            it.physics().isPaused = true
            box = it.physics().world.rigidBody(Shape.box(10f, 10f), 100f, 40f)
        }
        stage.push(level)
        stage.fixedStep()
        val first = stage.link(box)
        val second = stage.link(box)
        // The late-update system places a link before any step.
        world.place(stage.entities)
        assertEquals(100f, stage.transformOf(first).x)
        assertEquals(40f, stage.transformOf(first).y)
        stage.transformOf(second).x = -1f
        // Paused, the fixed step places what is new and steps nothing.
        val third = stage.link(box)
        stage.fixedStep()
        assertEquals(40f, stage.transformOf(third).y)
        assertEquals(-1f, stage.transformOf(second).x, "a placed link is not moved while paused")
        assertEquals(0L, stage.physics().stepCount)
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
            levelLink = it.link(world.rigidBody(Shape.box(10f, 10f), 100f, 0f))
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
            bonusLink = it.link(world.rigidBody(Shape.box(10f, 10f), 300f, 500f))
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
    fun anOnEnterAddedBeforeAddPhysicsFindsTheNewWorld() {
        val stage = Stage()
        val level = Play("level")
        var built: Physics? = null
        level.enter += { built = it.physics().also { physics -> physics.world.rigidBody(Shape.box(10f, 10f), 0f, 0f) } }
        level.addPhysics()
        stage.push(level)
        assertSame(stage.physics(), built, "no app world and no scene below: the new world, not an error")
        assertEquals(1, stage.physics().world.rigidBodies.size)
    }

    @Test
    fun anOnEnterAddedBeforeAddPhysicsBuildsNothingInTheWorldBelow() {
        val stage = Stage()
        val app = Physics(PhysicsWorld())
        stage.resources.insert(app)
        val table = Play("table").apply { addPhysics() }
        stage.push(table)
        val below = stage.physics()
        val bonus = Play("bonus")
        bonus.enter += { it.physics().world.rigidBody(Shape.box(10f, 10f), 0f, 0f) }
        bonus.addPhysics()
        stage.push(bonus)
        assertEquals(0, app.world.rigidBodies.size, "the app's world")
        assertEquals(0, below.world.rigidBodies.size, "the table's world")
        assertEquals(1, stage.physics().world.rigidBodies.size, "the bonus's own")
    }

    @Test
    fun followBeforeTheFirstStepLeavesTheAppWorldsLinksAlone() {
        val stage = Stage()
        val app = Physics(PhysicsWorld())
        stage.resources.insert(app)
        val appCrate = stage.entities.create()
        stage.entities.add(appCrate, Transform, Transform(x = -1f, y = -1f))
        stage.entities.add(appCrate, PhysicsBody, PhysicsBody.of(app.world.rigidBody(Shape.box(10f, 10f), 100f, 0f)))
        val level = Play("level")
        level.addPhysics()
        level.enter += {
            // The same slot as the app's crate, in the level's world, then a follow by hand to place things.
            it.physics().world.rigidBody(Shape.box(10f, 10f), 300f, 500f)
            it.physics().follow(it.entities)
        }
        stage.push(level)
        assertEquals(-1f, stage.transformOf(appCrate).x, "the level's world left the app's link alone")
    }

    @Test
    fun followBeforeTheFirstStepPlacesTheScenesLinksWhenTheAppHasNoWorld() {
        val stage = Stage()
        val level = Play("level")
        level.addPhysics()
        var crate: Entity? = null
        level.enter += {
            val world = it.physics().world
            crate = it.link(world.rigidBody(Shape.box(10f, 10f), 100f, 0f))
            it.physics().follow(it.entities)
        }
        stage.push(level)
        assertEquals(100f, stage.transformOf(checkNotNull(crate)).x)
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
        world.step(stage.entities, DT)
        assertEquals(0L, physics.stepCount)
        assertFalse(stage.entities.isAlive(checkNotNull(world.stay).holder))
    }

    @Test
    fun linksToASceneWorldAndToTheAppWorldEachFollowTheirOwnBody() {
        val stage = Stage()
        val app = Physics(PhysicsWorld())
        stage.resources.insert(app)
        val level = Play("level").apply { addPhysics() }
        stage.push(level)
        val scene = stage.physics()
        // The same slot in both worlds: the app's crate at x 100, the level's at x 300, both linked the same way.
        val appBody = app.world.rigidBody(Shape.box(10f, 10f), 100f, 0f)
        val sceneBody = scene.world.rigidBody(Shape.box(10f, 10f), 300f, 0f)
        assertEquals(appBody.index, sceneBody.index)
        val appCrate = stage.link(appBody)
        val sceneCrate = stage.link(sceneBody)

        // The scene's world steps first, as it would after a pushed scene with a world, then the app's.
        stage.fixedStep()
        assertEquals(-1f, stage.transformOf(appCrate).x, "the scene's world left the app's link alone")
        assertEquals(300f, stage.transformOf(sceneCrate).x)
        app.step(stage.entities, DT)
        repeat(2) {
            stage.fixedStep()
            app.step(stage.entities, DT)
        }
        assertEquals(100f, stage.transformOf(appCrate).x, "the app's world moved its own link")
        assertEquals(app.world.rigidBodies.yOf(appBody), stage.transformOf(appCrate).y)
        assertEquals(300f, stage.transformOf(sceneCrate).x)
        assertEquals(scene.world.rigidBodies.yOf(sceneBody), stage.transformOf(sceneCrate).y)
        assertTrue(stage.transformOf(sceneCrate).y > 0f)
    }

    @Test
    fun aSceneWorldMovesItsLinksWhenTheAppHasNoWorld() {
        val stage = Stage()
        val level = Play("level").apply { addPhysics() }
        stage.push(level)
        val world = stage.physics().world
        val crate = stage.link(world.rigidBody(Shape.box(10f, 10f), 100f, 0f))
        repeat(3) { stage.fixedStep() }
        assertEquals(100f, stage.transformOf(crate).x)
        assertTrue(stage.transformOf(crate).y > 0f, "it fell")
    }

    @Test
    fun aSceneWhoseWorldWasLostEntersAgainWithANewOne() {
        val stage = Stage()
        val app = Physics(PhysicsWorld())
        stage.resources.insert(app)
        val level = Play("level").apply { addPhysics() }
        stage.push(level)
        stage.fixedStep()
        // The world is lost with its holder, so a read falls back to the app's world.
        val holder = checkNotNull(level.worlds.single().stay).holder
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
