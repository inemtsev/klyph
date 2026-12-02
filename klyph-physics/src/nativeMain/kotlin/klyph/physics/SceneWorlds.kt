package klyph.physics

import klyph.app.Resources
import klyph.entity.ComponentType
import klyph.entity.Entity
import klyph.entity.World
import klyph.scene.Scene
import klyph.scene.SceneStack
import kotlin.time.Duration

/**
 * What [SceneWorlds] reads of the scene stack: `App.scenes` in an app, through [StackOrder], and a
 * list in the tests, which cannot make a [SceneStack].
 */
internal interface SceneOrder {
    /** The scene on top, whose actions and systems run, or `null` if the stack is empty. */
    val top: Scene?

    /** Returns `true` if [scene] is on the stack, on top or below. */
    operator fun contains(scene: Scene): Boolean
}

/** The [SceneOrder] of an app's [SceneStack]. */
internal class StackOrder(private val scenes: SceneStack) : SceneOrder {
    override val top: Scene? get() = scenes.currentOrNull

    override fun contains(scene: Scene): Boolean = scene in scenes

    override fun toString(): String = "StackOrder($scenes)"
}

/**
 * Component type of the [Physics] a scene's world is kept in, on the [SceneStay.holder] entity, so
 * it goes, and can be collected, as soon as klyph destroys the scene's entities.
 */
internal object ScenePhysics : ComponentType<Physics>("ScenePhysics")

/**
 * One stay of a scene on the stack with its world: the [holder] entity the scene owns, which holds
 * the [Physics] made as [scene] entered as its [ScenePhysics] and which klyph destroys with the
 * scene's other entities once it has left, after all its `onExit` actions. The stay counts while the
 * scene is on the stack and the holder is alive.
 */
internal class SceneStay(val scene: Scene, val holder: Entity) {
    override fun toString(): String = "SceneStay(scene=${scene.name}, holder=$holder)"
}

/**
 * The world that one `SceneBuilder.addPhysics` call gives its scene: [create] makes a new one each
 * time the scene enters, and [SceneWorlds.enter] keeps it as [stay].
 */
internal class SceneWorld(val create: () -> PhysicsWorld) {
    /** The last stay, or `null` before the scene first entered. */
    var stay: SceneStay? = null

    /**
     * Returns this stay's [Physics] while its scene is on the stack of [scenes] and its holder is
     * alive in [entities], or `null` once the scene has left or before it first entered.
     */
    fun physicsOrNull(scenes: SceneOrder, entities: World): Physics? {
        val stay = stay ?: return null
        return if (stay.scene in scenes) entities.getOrNull(stay.holder, ScenePhysics) else null
    }

    /**
     * Steps this stay's world by [dt] unless it is paused, and moves the entities of [entities]
     * linked to it. Links made without a world are left to the app's own world while
     * [appHasWorld], and fail otherwise, as nothing would move them. The scene's fixed-step system,
     * which runs only while the scene is on top.
     */
    fun step(entities: World, dt: Duration, appHasWorld: Boolean) {
        val stay = stay ?: return
        val physics = entities.getOrNull(stay.holder, ScenePhysics) ?: return
        physics.unboundLinks = unboundLinksOfScene(appHasWorld)
        if (!physics.isPaused) physics.step(entities, dt)
    }

    override fun toString(): String = "SceneWorld(stay=$stay)"
}

/**
 * What a scene's world does with links made without a world: leaves them to the app's own world
 * while [appHasWorld], and fails otherwise.
 */
internal fun unboundLinksOfScene(appHasWorld: Boolean): UnboundLinks =
    if (appHasWorld) UnboundLinks.SKIP else UnboundLinks.REJECT

/**
 * The worlds of the scenes that called `SceneBuilder.addPhysics`, kept as a resource of the app
 * from the first time such a scene enters. An app that only runs `App.addPhysics` never makes one.
 *
 * Each stay's [Physics] is kept on an entity that the scene owns, made by the scene's `onPrepare`
 * action, so the world lasts exactly as long as the scene's entities, every `onEnter` and `onExit`
 * action of the scene finds it, and a world of an earlier stay is never found again, even when the
 * scene enters again in the same pass of transitions.
 */
internal class SceneWorlds(private val scenes: SceneOrder, private val entities: World) {
    /** The worlds that entered, oldest entry first. Those whose scene has left are dropped as they are met. */
    private val entered = ArrayList<SceneWorld>()

    /**
     * Makes a new [Physics] for [world] as its scene, on top of the stack, enters, and keeps it on an
     * entity the scene owns. The scene's world is then the topmost. Links made without a world are
     * left to the app's own world while [appHasWorld], and fail otherwise, from the start, so a
     * [Physics.follow] or [Physics.step] made by hand before the first fixed step treats them as the
     * scene's step will.
     *
     * @throws IllegalStateException if the stack is empty or if the scene already has a world.
     */
    fun enter(world: SceneWorld, appHasWorld: Boolean) {
        val scene = checkNotNull(scenes.top) { "A scene's world is made only while the scene enters the stack." }
        entered.remove(world)
        dropLeft()
        check(entered.none { it.stay?.scene === scene }) {
            "Scene ${scene.name} calls addPhysics twice; a scene has one world."
        }
        val physics = Physics(world.create())
        physics.unboundLinks = unboundLinksOfScene(appHasWorld)
        val holder = entities.create()
        entities.add(holder, ScenePhysics, physics)
        world.stay = SceneStay(scene, holder)
        entered += world
    }

    /** Returns the [Physics] of the topmost scene on the stack that has a world, or `null` if none has. */
    fun topOrNull(): Physics? {
        var i = entered.size - 1
        while (i >= 0) {
            val found = entered[i].physicsOrNull(scenes, entities)
            if (found != null) return found
            entered.removeAt(i)
            i--
        }
        return null
    }

    /** Drops the worlds whose scene has left the stack. */
    private fun dropLeft() {
        for (i in entered.indices.reversed()) {
            if (entered[i].physicsOrNull(scenes, entities) == null) entered.removeAt(i)
        }
    }

    override fun toString(): String = "SceneWorlds(entered=$entered)"
}

/** Returns the [SceneWorlds] of these resources, inserting the one [create] makes the first time. */
internal inline fun Resources.sceneWorlds(create: () -> SceneWorlds): SceneWorlds =
    getOrNull() ?: create().also { insert(it) }

/**
 * Returns the [Physics] of the topmost scene with a world, or else the app's own, both found in
 * [resources]: the resolution of `App.physicsOrNull`, with [top] the scene on top. The app's world is
 * looked up only when no scene's world is found.
 */
internal fun physicsOf(top: Scene?, resources: Resources): Physics? =
    (if (top == null) null else resources.getOrNull<SceneWorlds>()?.topOrNull()) ?: resources.getOrNull<Physics>()
