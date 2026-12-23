package klyph.scene

import klyph.app.App
import klyph.app.Phase
import klyph.app.System
import klyph.input.TouchGamepadBuilder
import klyph.input.TouchGamepadSpec
import klyph.input.touchGamepadSpecOf

/**
 * Receiver of the block passed to [buildScene]. Adds the actions a scene runs when it enters and
 * leaves the stack, the systems it runs while it is on top, and the touch gamepad it shows then.
 *
 * Use it only inside that block: what it receives afterwards does not change the scene already
 * built. [toString] gives the scene's name and the number of systems added so far, for example
 * `SceneBuilder(name=play, systems=2)`.
 */
public class SceneBuilder internal constructor(private val name: String) {
    private val systems = Array(Phase.entries.size) { ArrayList<System>() }
    private val prepareActions = ArrayList<(App) -> Unit>()
    private val enterActions = ArrayList<(App) -> Unit>()
    private val exitActions = ArrayList<(App) -> Unit>()
    private var touchGamepad: TouchGamepadSpec? = null

    /**
     * Adds an action that runs each time the scene enters the stack, before every one of its
     * [onEnter] actions, whatever the order they were added in. Use it to set up what the `onEnter`
     * actions use, as `addPhysics` in `klyph-physics` makes the scene's physics world with it, so a
     * level built in `onEnter` finds the world wherever the builder adds it.
     *
     * A scene runs these actions in the order they were added. Otherwise they are `onEnter`
     * actions: the engine applies [App.commands] after each one, the entities they spawn belong to
     * the scene, and if one throws, the actions after it do not run and the scene does not enter.
     *
     * @sample samples.scene.Scenes.onPrepare
     */
    public fun onPrepare(action: (App) -> Unit) {
        prepareActions += action
    }

    /**
     * Adds an action that runs each time the scene enters the stack, at the end of the frame in
     * which `push` or `replace` was called, after its [onPrepare] actions and before any of its
     * systems runs. A scene runs these actions in the order they were added, and the engine applies
     * [App.commands] after each one, so an action, and the scene's first systems, see the entities
     * the actions before it spawned, with their components. Entities they spawn, directly or
     * through [App.commands], belong to the scene.
     *
     * If an action throws, the actions after it do not run and the scene does not enter, as
     * [SceneStack] describes.
     *
     * @sample samples.scene.Scenes.buildScene
     */
    public fun onEnter(action: (App) -> Unit) {
        enterActions += action
    }

    /**
     * Adds an action that runs each time the scene leaves the stack, before the entities it owns
     * are destroyed, so it can still read them. A scene runs these actions in the order they were
     * added, and the engine applies [App.commands] after each one. Entities they spawn belong to no
     * scene.
     *
     * If an action throws, the actions after it do not run, and the scene still leaves, as
     * [SceneStack] describes.
     *
     * @sample samples.scene.Scenes.buildScene
     */
    public fun onExit(action: (App) -> Unit) {
        exitActions += action
    }

    /**
     * Adds [system] to [phase] of the scene. While the scene is on top of the stack, [system] runs
     * each time [phase] runs, after every App-level system of [phase] and after the scene's own
     * systems added to [phase] before it.
     *
     * [Phase.STARTUP] and [Phase.SHUTDOWN] run once for the whole app, not per scene, so they are
     * rejected; use [onEnter] and [onExit] instead.
     *
     * @throws IllegalArgumentException if [phase] is [Phase.STARTUP] or [Phase.SHUTDOWN].
     *
     * @sample samples.scene.Scenes.buildScene
     */
    public fun addSystem(phase: Phase, system: System) {
        require(phase != Phase.STARTUP && phase != Phase.SHUTDOWN) {
            "Scene $name cannot have a $phase system; use onEnter or onExit instead."
        }
        systems[phase.ordinal].add(system)
    }

    /**
     * Gives the scene an on-screen gamepad with the sticks and buttons [builder] adds, shown while
     * the scene is on top of [App.scenes] and the player plays with a finger. It replaces the one
     * `App.addTouchGamepad` gives the app, if any, while the scene is on top; a scene without one
     * shows the app's.
     *
     * While shown, the pad is a [klyph.input.Gamepad] first in `App.input.gamepads`, read like a
     * controller, so the game's gamepad code needs no change, and the engine draws it over the
     * game, inside the safe area and at the same physical size whatever the design size. It is
     * shown while `App.input.lastUsedDevice` is `InputDevice.TOUCH`: a key press, or a press or
     * stick push on a controller, hides it and takes it out of the list, and the next touch brings
     * it back as a new gamepad. [TouchGamepadBuilder] says where each control goes and how it
     * behaves. A press of one of its buttons gives a light haptic tap on a phone, off when
     * `app.haptics.isEnabled` is `false`; its sticks give none. From the first frame the scene is on
     * top, its pad takes the touches: the controls the old pad held are released, and when the scene
     * leaves the top, the pad of the new top scene, or the app's, is shown in its place.
     *
     * A scene has one touch gamepad: a second call throws. So does a [builder] that adds nothing,
     * adds a stick or a button twice, adds a button with no place on the pad, such as a d-pad
     * button, or gives a button a blank label.
     *
     * @throws IllegalArgumentException if the scene has a touch gamepad already, or [builder] adds
     *   nothing, adds a stick or a button twice, adds a button with no place or gives a label that
     *   is blank.
     *
     * @sample samples.input.TouchGamepads.addTouchGamepad
     */
    public fun addTouchGamepad(builder: TouchGamepadBuilder.() -> Unit) {
        require(touchGamepad == null) { "Scene $name already has a touch gamepad." }
        touchGamepad = touchGamepadSpecOf(builder)
    }

    /** Returns a scene with a copy of what this builder holds. */
    internal fun build(): Scene =
        Scene(name, Array(systems.size) { systems[it].toList() }, prepareActions + enterActions, exitActions.toList(), touchGamepad)

    override fun toString(): String = "SceneBuilder(name=$name, systems=${systems.sumOf { it.size }})"
}
