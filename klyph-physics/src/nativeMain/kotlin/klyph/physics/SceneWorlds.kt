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

/** Component type of the [Physics] a [SceneWorld] keeps on its holder entity. */
internal object ScenePhysics : ComponentType<Physics>("ScenePhysics")

/**
 * The world that one `SceneBuilder.addPhysics` call gives its scene: [create] makes a new one each
 * time the scene enters, and [SceneWorlds.enter] keeps it on [holder].
 */
internal class SceneWorld(val create: () -> PhysicsWorld) {
    /** The scene this entered with last, or `null` before it first entered. */
    var scene: Scene? = null

    /** The entity that holds this stay's [Physics] as a [ScenePhysics] component, or `null` before the first stay. */
    var holder: Entity? = null

    /**
     * Returns this stay's [Physics] while [scene] is on the stack of [scenes] and [holder] is alive in
     * [entities], or `null` once the scene has left or before it first entered.
     */
    fun physicsOrNull(scenes: SceneOrder, entities: World): Physics? {
        val scene = scene
        val holder = holder
        return if (scene != null && holder != null && scene in scenes) entities.getOrNull(holder, ScenePhysics) else null
    }

    /**
     * Steps this stay's world by [dt] unless it is paused, and moves the entities of [entities]
     * linked to it. Links made without a world are left to the app's own world while
     * [appHasWorld], and fail otherwise, as nothing would move them. The scene's fixed-step system,
     * which runs only while the scene is on top.
     */
    fun step(entities: World, dt: Duration, appHasWorld: Boolean) {
        val physics = entities.getOrNull(holder ?: return, ScenePhysics) ?: return
        physics.unboundLinks = if (appHasWorld) UnboundLinks.SKIP else UnboundLinks.REJECT
        if (!physics.isPaused) physics.step(entities, dt)
    }

    override fun toString(): String = "SceneWorld(scene=${scene?.name}, holder=$holder)"
}

/**
 * The worlds of the scenes that called `SceneBuilder.addPhysics`, kept as a resource of the app.
 *
 * Each stay's [Physics] is a component of an entity that the scene owns, made by the scene's
 * `onEnter` action. klyph destroys that entity with the scene's others once the scene has left the
 * stack, after all its `onExit` actions, so the world lasts exactly as long as the scene's entities,
 * and a world of an earlier stay is never found again, even when the scene enters again in the same
 * pass of transitions.
 */
internal class SceneWorlds(
    private val scenes: SceneOrder,
    private val entities: World,
    /** The number of the frame now, `Time.frameCount` in an app: a scene's entry runs within one frame. */
    private val frame: () -> Long,
) {
    /** The worlds that entered, oldest entry first. Those whose scene has left are dropped as they are met. */
    private val entered = ArrayList<SceneWorld>()

    /**
     * The last top scene that asked for [topOrNull] and got no world of its own, and the frame it
     * asked in; see [enter]. Only a question asked in the frame of an entry counts, so a scene that
     * asked in an earlier stay, or after its world was lost, is not held to it later.
     */
    private var askedEarly: Scene? = null
    private var askedEarlyFrame = -1L

    /**
     * Makes a new [Physics] for [world] as its scene, on top of the stack, enters, and keeps it on an
     * entity the scene owns. The scene's world is then the topmost.
     *
     * @throws IllegalStateException if the stack is empty, if the scene already has a world, or if
     *   it asked for [topOrNull] in an `onEnter` action that ran before this one.
     */
    fun enter(world: SceneWorld) {
        val scene = checkNotNull(scenes.top) { "A scene's world is made only while the scene enters the stack." }
        entered.remove(world)
        dropLeft()
        check(entered.none { it.scene === scene }) {
            "Scene ${scene.name} calls addPhysics twice; a scene has one world."
        }
        check(askedEarly !== scene || askedEarlyFrame != frame()) {
            "Scene ${scene.name} read app.physics in an onEnter action added before addPhysics; call addPhysics first."
        }
        val physics = Physics(world.create())
        val holder = entities.create()
        entities.add(holder, ScenePhysics, physics)
        world.scene = scene
        world.holder = holder
        entered += world
        askedEarly = null
    }

    /**
     * Returns the [Physics] of the topmost scene on the stack that has a world, or `null` if none
     * has. Notes the top scene when the world found is not its own, so that a world entering for
     * that scene later in the same entry fails in [enter].
     */
    fun topOrNull(): Physics? {
        val top = scenes.top ?: return null
        var found: Physics? = null
        var i = entered.size - 1
        while (found == null && i >= 0) {
            val world = entered[i]
            found = world.physicsOrNull(scenes, entities)
            if (found == null) entered.removeAt(i) else if (world.scene !== top) askEarly(top)
            i--
        }
        if (found == null) askEarly(top)
        return found
    }

    private fun askEarly(scene: Scene) {
        askedEarly = scene
        askedEarlyFrame = frame()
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
 * Returns the [Physics] of the topmost scene with a world, or else the app's own: the resolution of
 * `App.physicsOrNull`, with [top] the scene on top and [create] making the [SceneWorlds] the first
 * time a scene is on top.
 */
internal inline fun Resources.physicsOrNull(top: Scene?, create: () -> SceneWorlds): Physics? {
    val scenePhysics = if (top == null) null else sceneWorlds(create).topOrNull()
    return scenePhysics ?: getOrNull<Physics>()
}
