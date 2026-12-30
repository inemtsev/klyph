package klyph.app

import klyph.audio.Audio
import klyph.collision.Collisions
import klyph.entity.Commands
import klyph.entity.Entity
import klyph.entity.World
import klyph.entity.drawnPositionOf
import klyph.event.Events
import klyph.input.Input
import klyph.input.TouchGamepadBuilder
import klyph.input.touchGamepadSpecOf
import klyph.math.Vec2
import klyph.platform.Color
import klyph.platform.PresentMode
import klyph.platform.Window
import klyph.render.Camera
import klyph.render.Canvas
import klyph.render.ScreenMapping
import klyph.render.lookAt
import klyph.scene.Scene
import klyph.scene.SceneHost
import klyph.scene.SceneStack

/**
 * Represents a running klyph application: the world, its command queue, the event bus, the input
 * state, the shared resources, the clock, the assets, the storage, the camera, the canvas, the audio, the
 * haptics, the overlap detection, the debug overlay, the scene stack and the systems the frame loop runs.
 * [runApp] creates the one instance and passes it to its `setup` block and to
 * every [System].
 *
 * An `App` is only valid inside [runApp]. Once [runApp] returns, its window, GPU device, audio
 * and assets are closed, so keeping a reference and using it afterwards is an error. On an
 * iPhone or iPad [runApp] ends the process instead of returning.
 *
 * Not thread-safe; call it from systems only.
 *
 * Samples live in the sandbox because they need a display.
 */
public class App internal constructor(
    /** The settings [runApp] was called with. */
    public val config: AppConfig,
    /**
     * The window frames are presented to. Its size is `window.width` by `window.height` points and
     * its drawable size `window.pixelWidth` by `window.pixelHeight` pixels, with or without a design
     * size; `window.visibleArea` is the part of it the game sees, in screen units. The engine closes
     * it; do not call `close`.
     */
    public val window: Window,
    /**
     * The present mode in effect. It may differ from [AppConfig.presentMode] when the requested
     * mode is unsupported, in which case the app keeps [PresentMode.VSYNC].
     */
    public val presentMode: PresentMode,
    /**
     * Loads the textures, images and sprite sheets the app draws, from [AppConfig.assetRoot] or the
     * `assets/` directory next to the executable. The engine closes it, and every texture it
     * created, after the last [Phase.SHUTDOWN] system.
     */
    public val assets: Assets,
    /**
     * The camera sprites are drawn through. It starts at zoom 1, so one world unit is one point
     * (the unit the window size is given in, two pixels across on a display of
     * [Window.pixelDensity] 2), on every display, and centered on the middle of the window, so
     * world (0, 0) is the window's top-left corner. To show the world twice as large, set its zoom
     * to 2. The renderer turns points into pixels, so a change of density leaves the zoom alone.
     *
     * With [AppConfig.designSize] one world unit at zoom 1 is one design unit instead, and the
     * camera starts centered on the design rectangle, so world (0, 0) is its top-left corner and
     * the world lines up with `DrawSpace.SCREEN`. The viewport is then `Window.visibleArea`, in
     * design units, and the camera's center appears at the design rectangle's center.
     *
     * The engine keeps its viewport current as the window changes size and never moves the
     * camera; move, zoom or rotate it from a system, such as a [Phase.LATE_UPDATE] system that
     * follows the player, and shake it with its `offsetX` and `offsetY`. They keep their value until the game changes
     * them or a scene transition applies, which sets both to 0.
     */
    public val camera: Camera,
    /**
     * Plays sound effects and music, mixed on the audio device's own thread. Load sounds and
     * tracks through [assets]. When [AppConfig.audio] turns audio off, or the engine cannot open
     * an audio device, `audio.isEnabled` is `false` and every call does nothing, so the game runs
     * the same without sound. The engine closes it after the last [Phase.SHUTDOWN] system.
     */
    public val audio: Audio,
    /**
     * Keeps the files the game saves between runs, such as a best score, in a folder of its own
     * that [AppConfig.storageName] names. Reading and writing work in any system, [Phase.SHUTDOWN]
     * included, and in an [onSave] or [onSuspend] action. A phone may stop a game without running
     * that phase, so a game saves when the thing worth keeping changes, or in [onSave], which runs
     * as an iPhone or iPad sends the app to the background and at the end of a run on every
     * system.
     */
    public val storage: Storage,
    /** The motors [haptics] taps. */
    hapticOutput: HapticOutput,
) {
    /** Maps window points onto screen units, design units with [AppConfig.designSize]; kept current by the frame loop. */
    internal val screen: ScreenMapping = ScreenMapping(config.designSize).apply {
        update(window.pixelWidth, window.pixelHeight, window.pixelDensity, window.areaToFitInto())
    }

    init {
        screen.applyTo(camera)
        screen.applyTo(window)
        val design = config.designSize
        if (design != null) camera.lookAt(design.width * 0.5f, design.height * 0.5f)
    }

    private val schedule = Schedule()
    private var startupDone = false
    internal var isQuitRequested: Boolean = false
        private set

    /** The entities and components every system works on. */
    public val world: World = World()

    /**
     * Queues changes to [world] that a system makes while it iterates a query, such as spawning a
     * bullet or destroying a hit enemy.
     *
     * The engine applies the queue after every system of every phase, so the changes one system
     * queues are in the world when the next system runs, even within the same phase. It applies it
     * once more after the transform propagation that follows [Phase.LATE_UPDATE], and once after
     * the `setup` block of [runApp], so entities queued there exist when [Phase.STARTUP] runs. It
     * also applies it after every `onEnter` and `onExit` action of a scene in [scenes], and after
     * each engine step that destroys entities: the `Lifetime` and `Fade` step after
     * [Phase.UPDATE], the particle step and the sprite animation step. An exception thrown by a
     * system skips the application after it.
     */
    public val commands: Commands = Commands(world)

    /** The [onSave] actions. */
    private val saveActions = ActionList<App>(commands)

    /** The [onSuspend] actions. */
    private val suspendActions = ActionList<App>(commands)

    /**
     * The signals the phone has sent, which [isActive] reads. [runApp] sets it once the app
     * exists; while it is `null` the app counts as active.
     */
    internal var lifecycle: AppLifecycle? = null

    /**
     * Whether the app is the one the player is using. On an iPhone or iPad it is `false` while
     * Control Center, the notification list, the app switcher or the lock screen covers the game,
     * and in an [onSave] or [onSuspend] action that runs as the app goes to the background; it is
     * `true` again once the app is active. On a desktop it is always `true`, whether or not the
     * window has the keyboard focus, so a run whose window never gets the focus, such as one on a
     * build machine, plays on; a desktop game that pauses when the player switches windows does it
     * on `WindowFocusLost`.
     *
     * Unlike `WindowFocusLost` and `WindowFocusGained`, which last one frame, it is state: a
     * system reads it in any frame, so a scene that starts while the app is inactive can see that
     * too. No departure goes unseen: after the app stops being active, the first frame whose
     * systems run reads `false` even if the app is active again by then, as after a trip to the
     * background and back, and the frame after reads `true`. When the player locks the screen, it
     * turns `false`, `true` again about a second later for a frame or two, then the app goes to the
     * background, where no system runs. So pause when it is `false` and leave the game paused
     * until the player taps or presses a button, rather than resuming when it turns `true`:
     * `if (!app.isActive) app.scenes.push(pause)` in a play scene's [Phase.INPUT] system, with a
     * pause scene that a tap pops.
     *
     * @sample samples.guide.Shipping.pauseWhenInactive
     */
    public val isActive: Boolean
        get() = lifecycle?.isActive ?: true

    /**
     * The event bus. The engine publishes `klyph.event` events into it during [Phase.INPUT], and
     * `klyph.collision.Overlap` events between [Phase.FIXED_UPDATE] and [Phase.UPDATE].
     */
    public val events: Events = Events()

    /**
     * Finds overlapping colliders. Once per frame, after the last [Phase.FIXED_UPDATE] step and
     * before [Phase.UPDATE], the engine propagates transforms and then calls [Collisions.detect],
     * which publishes an `Overlap` event into [events] for every overlapping pair; systems from
     * [Phase.UPDATE] on read them. Its shape queries read the positions of that detection, so they
     * are current from [Phase.UPDATE] to the end of the frame. In every fixed step, after the
     * `Velocity` step, the engine calls [Collisions.moveBodies] on it, which moves every
     * `KinematicBody` against the `Solid`s; its sweeps read the solids as they are now, so they work
     * from [Phase.FIXED_UPDATE] too. Its cell size starts as [AppConfig.collisionCellSize].
     */
    public val collisions: Collisions = Collisions(config.collisionCellSize)

    /**
     * The keyboard, mouse, finger and gamepad state as of this frame. The engine updates it at the
     * start of [Phase.INPUT], before any system runs, and computes `input.mouse.worldPosition` and
     * every finger's world position through [camera] as it stands then, offset included. It
     * publishes the mouse and finger events into [events] as it goes. Positions are in screen
     * units: window points, or design units with [AppConfig.designSize].
     */
    public val input: Input = Input(events, config.mouseEmulation, config.touchSimulation, screen)

    /**
     * Plays short taps the player feels in what they are holding, as [input]'s `lastUsedDevice`
     * names it: the phone's motor after a touch, a rumble of the gamepads after a gamepad, and
     * nothing after the keyboard or the mouse. Where there is no motor, a tap does nothing.
     * `haptics.isEnabled` starts as [AppConfig.haptics] says and switches the taps off and on.
     */
    public val haptics: Haptics = Haptics(hapticOutput, config.haptics) { input.lastUsedDevice }
        .apply { tapOnPressesOf(input.touchGamepad) }

    /**
     * Holds state that belongs to no entity, such as a score or the game's settings, one value per
     * class, so systems can share it without globals.
     */
    public val resources: Resources = Resources()

    /**
     * The stack of scenes, such as a title screen, a level and a pause menu over it. Only the scene
     * on top runs its systems, after the App-level systems of each phase; the scenes below it are
     * frozen, and their particle emitters, sprite animations, lifetimes, fades, colliders and
     * [Scene.elapsed] clocks stand still. The
     * entities a scene spawns are destroyed when it leaves the stack. Changes queue and apply at the end of the
     * frame. It starts empty, and the app runs only its App-level systems while it is.
     */
    public val scenes: SceneStack = SceneStack()

    init {
        // Sweeps from the first fixed step find the solids spawned during setup.
        collisions.attach(world, scenes)
    }

    private val sceneHost = object : SceneHost {
        override val world: World get() = this@App.world
        override val commands: Commands get() = this@App.commands
        override fun enter(scene: Scene) = scene.enter(this@App)
        override fun exit(scene: Scene) = scene.exit(this@App)
        override fun toString(): String = "SceneHost(app=${this@App})"
    }

    /** The frame clock. [Time.delta] equals [Time.fixedDelta] inside [Phase.FIXED_UPDATE]. */
    public val time: Time = Time(config.fixedRate)

    /** The timings of the last completed frame. */
    public val stats: FrameStats = FrameStats()

    /**
     * Queues sprites, rectangles and text to draw this frame without entities, in world space
     * through [camera] or in screen space, in points from the window's top-left corner or in design
     * units with [AppConfig.designSize], over the world or, for a backdrop, under it. Call it from
     * [Phase.RENDER] systems only; anywhere else it throws [IllegalStateException]. The engine draws
     * what was queued at the end of RENDER, with the world's sprites, and empties it. `assets.defaultFont` draws text with no font file.
     */
    public val canvas: Canvas = Canvas(assets.whitePixel)

    /**
     * The debug overlay: frame rate, frame and phase times, counts and a frame-time graph in the
     * top-left corner of the part of the safe area that [Window.visibleArea] covers, sized in points
     * with or without a design size. It starts as [AppConfig.overlay] says, hidden by default;
     * [AppConfig.overlayKey], F3 by default, shows and hides it, and setting `overlay.isVisible`
     * does the same from a system.
     */
    public val overlay: DebugOverlay = DebugOverlay(screen).apply { isVisible = config.overlay == OverlayStart.VISIBLE }

    /** The color the next frames are cleared to. Starts as [AppConfig.clearColor]. */
    public var clearColor: Color = config.clearColor

    /**
     * Adds [system] to [phase]. It runs each time [phase] runs, after the systems added to [phase]
     * before it, and after the engine's own work in [Phase.INPUT] and [Phase.LATE_UPDATE] and before
     * it in [Phase.RENDER]. It runs whatever [scenes] holds, before the systems the top scene has
     * for [phase]. Entities it creates belong to no scene, even while a scene is on top.
     *
     * Systems may be added from the `setup` block of [runApp] or from another system. A system
     * added to the running phase cannot run in it, and a [Phase.STARTUP] system added after
     * startup would never run, so both are rejected.
     *
     * @throws IllegalStateException if [phase] is running, or if [phase] is [Phase.STARTUP] and
     *   startup has already run.
     */
    public fun addSystem(phase: Phase, system: System) {
        check(phase != Phase.STARTUP || !startupDone) { "Cannot add a STARTUP system after startup has run." }
        schedule.add(phase, system)
    }

    /**
     * Ends the loop after the current frame. The rest of the frame, including rendering, still
     * runs, then the [onSave] actions run, the scenes leave [scenes], every [Phase.SHUTDOWN] system
     * runs and [runApp] returns. Called from [Phase.STARTUP], it ends the app before the first
     * frame, and those steps still run. Calling it again has no effect.
     *
     * On an iPhone or iPad the app closes and the player is back on the home screen, as [runApp]
     * ends the process there. People leave an app on those with the system's own gesture, so a
     * game needs no quit button there.
     *
     * The engine calls it when the platform reports `PlatformEvent.Quit` and publishes the `QuitRequested` event, such as the window's close
     * button, and once [AppConfig.frameLimit] frames have run or [Time.elapsed] has reached
     * [AppConfig.timeLimit].
     *
     * On an iPhone or iPad, a quit that arrives as the app goes to the background, or while it is
     * there, ends the loop with no further frame: no system sees its `QuitRequested`, the [onSave]
     * actions, which ran on the way to the background, do not run again, and the scenes still leave
     * the stack and [Phase.SHUTDOWN] still runs.
     */
    public fun quit() {
        isQuitRequested = true
    }

    /**
     * Adds an action that runs at the moments a game may end, the one place to save what it keeps
     * between runs: as an iPhone or iPad sends the app to the background, and on every system after
     * the last frame of a run that ends by itself, as when the player closes the window or a system
     * calls [quit]. A run that ends at [AppConfig.frameLimit] or [AppConfig.timeLimit], as
     * `KLYPH_FRAMES` and `KLYPH_SECONDS` runs do, saves too, into the player's real [storage], so a
     * game's autopilot or test mode skips its own saving. Each call adds one more action; they run
     * in the order added, and the engine applies [commands] after each one.
     *
     * On an iPhone or iPad they run as the app goes to the background, just before the [onSuspend]
     * actions and under the same rules, which [onSuspend] describes: between two frames, once
     * however often the system reports the change, with about five seconds for all of them and no
     * drawing. [isActive] reads `false` there. When the system ends the app, as when the player
     * closes it from the app switcher, they run before the [onSuspend] actions too, unless they have
     * run since the app was last active.
     *
     * After the last frame of a run they run before the scenes leave [scenes] and before
     * [Phase.SHUTDOWN], so the scenes and their entities are still there to save from. They run
     * there unless they have run and no frame has run its systems since: a quit that arrives while a
     * phone has the app in the background, or together with its return, runs them no second time.
     * A run that ends because a system threw runs none of them, as it runs no scene's `onExit`
     * action and no [Phase.SHUTDOWN] system, so a broken state is not saved.
     *
     * The engine runs them at no other moment, such as on a timer or when a scene changes; a game
     * that wants a save then writes it through [storage] itself. Add actions from the `setup` block
     * of [runApp] or from a system; one added by an action runs from the next time on. If an action
     * throws, the actions after it and the [onSuspend] actions do not run, and the exception ends the
     * app as one thrown by a system does: after the last frame, the scenes do not leave and no
     * [Phase.SHUTDOWN] system runs. When the system is ending the app, the engine prints the
     * exception and its stack trace to standard error at once and ends the process with status 2,
     * as [onSuspend] describes.
     *
     * @sample samples.guide.Shipping.saveProgress
     */
    public fun onSave(action: (App) -> Unit) {
        saveActions.add(action)
    }

    /** Runs the [onSave] actions in the order they were added, applying [commands] after each one. */
    internal fun runSaveActions() {
        saveActions.runAll(this)
    }

    /**
     * Adds an action that runs when an iPhone or iPad sends the app to the background, for work
     * that only a phone needs, such as stopping a download. Save in [onSave], which runs just before at the
     * same moment and also at the end of a run on every system. The next frame may never come: a
     * suspended app gets no more time, and the system may end it later without another word, and
     * without running [Phase.SHUTDOWN].
     *
     * The app goes to the background when the player goes to the home screen or to another app,
     * locks the screen or takes a call that covers the game. Control Center, the app switcher or a
     * notification pulled down only make the app inactive: the game keeps running, gets
     * `WindowFocusLost`, and the action runs only if the app goes on to the background. The action
     * also runs when the system ends the app while it is in front, as when the player closes it
     * from the app switcher, unless it has already run since the app was last active; no
     * [Phase.SHUTDOWN] system runs then, and the engine prints
     * `klyph: iOS ended the app before it ended by itself, so no SHUTDOWN system ran.` and exits
     * with status 2. Each time it runs once, however often the system reports the change.
     *
     * The actions run in the order they were added, right after the [onSave] actions, between two
     * frames: after the last frame was drawn and before any system of the next one runs, with
     * [time], [world] and the scene clocks as that frame left them. [events] and [input] are
     * already those of the frame being taken in, half filled, so an action reads neither events
     * nor "just pressed" edges; it works on the game's own state. The engine applies [commands] after each one, pauses the sound after the
     * last one and draws nothing until the app is active again. Then the frames go on, the first
     * one as long as the last one before the break, so [time] and the scene clocks do not jump,
     * and the sound resumes.
     *
     * The system gives an app about five seconds in all once it is in the background, for the
     * [onSave] actions and these together, so an action does its work and returns. It has no time
     * for loading, network calls or waiting. It cannot draw either: [canvas] is closed there, as
     * everywhere outside [Phase.RENDER], so a draw call throws. To greet the player with a pause
     * screen, pause when [isActive] turns `false`, or set a flag in the action, and draw the screen
     * in a RENDER system once the player is back. The engine publishes no event of its own for the
     * return: `WindowFocusGained`
     * arrives both after the background and after Control Center closes, so a game that must
     * tell them apart sets a flag in the action, and reads and clears it when `WindowFocusGained`
     * arrives.
     *
     * It never runs on a desktop, where an app is never suspended; [onSave] runs there at the end of
     * a run.
     *
     * Add actions from the `setup` block of [runApp] or from a system; one added by an action runs
     * from the next time on. If an action throws, the actions after it do not run, the sound is
     * still paused, and the exception ends the app as one thrown by a system does: it leaves
     * [runApp], which on an iPhone or iPad prints it with its stack trace. When the system is
     * ending the app, the engine prints the exception and its stack trace to standard error at
     * once, then ends the process with status 2 as above. An [onSave] action that throws keeps
     * these actions from running.
     *
     * Samples live in the sandbox because they need a display.
     */
    public fun onSuspend(action: (App) -> Unit) {
        suspendActions.add(action)
    }

    /** Runs the [onSuspend] actions in the order they were added, applying [commands] after each one. */
    internal fun runSuspendActions() {
        suspendActions.runAll(this)
    }

    /** Runs the systems of [phase] and then the top scene's, applying [commands] after each one. */
    internal fun run(phase: Phase) {
        schedule.run(phase, this)
        if (phase == Phase.STARTUP) startupDone = true
    }

    /** Applies the transitions queued on [scenes]. */
    internal fun applySceneTransitions() {
        scenes.applyTransitions(sceneHost)
    }

    /** Applies the transitions queued on [scenes] at the end of a frame, centering [camera] first when any is queued. */
    internal fun applyFrameTransitions() {
        scenes.applyFrameTransitions(sceneHost, camera)
    }

    /** Makes every scene leave [scenes], top first, before [Phase.SHUTDOWN]. */
    internal fun exitScenes() {
        scenes.exitEveryScene(sceneHost)
    }

    /** Returns `App(title=klyph, frame=12, entities=100)`. The format may change. */
    override fun toString(): String = "App(title=${config.title}, frame=${time.frameCount}, entities=${world.entityCount})"
}

/**
 * Returns the position, in world units, at which the renderer draws [entity] this frame, as
 * [World.drawnPositionOf] does at `time.fixedStepAlpha`.
 *
 * Call it from a [Phase.LATE_UPDATE] system, after the entity has moved, to point the camera at
 * what the player sees, as in
 * `app.camera.follow(app.drawnPositionOf(hero), smoothing = 5f, delta = app.time.delta)`. For an
 * entity marked `Interpolated` that is the place between its last two fixed steps its picture is
 * at, and not its `Transform`. The [entity] must be alive and have a `Transform`. Each call
 * allocates one [Vec2], which a camera system that calls it once a frame can afford.
 *
 * @throws NoSuchElementException if [entity] is not alive or has no `Transform`.
 */
public fun App.drawnPositionOf(entity: Entity): Vec2 = world.drawnPositionOf(entity, time.fixedStepAlpha)

/**
 * Gives the app an on-screen gamepad with the sticks and buttons [builder] adds, shown in every
 * scene that has none of its own from `SceneBuilder.addTouchGamepad`, and with no scene on the
 * stack, while the player plays with a finger.
 *
 * While shown, the pad is a [klyph.input.Gamepad] in `input.gamepads` like a controller, first
 * in the list, and read the same way, so the game's gamepad code needs no change, and code that
 * reads `gamepads.firstOrNull()` reads it even with a controller connected. Each show is a new
 * gamepad, so read the list each frame instead of keeping one. Its sticks are `leftStick` and
 * `rightStick` with [Input.deadZone], its buttons go down and up with their edges, also in
 * [Phase.FIXED_UPDATE], and connecting and disconnecting it publishes the events a controller's
 * do. The engine draws it over the game's own drawing and under [App.overlay], inside the window's
 * safe area, half transparent and the same physical size whatever [AppConfig.designSize] makes
 * of the screen units, and lays it out again when the window or the safe area changes, as when
 * a phone turns. The fingers on its controls stay in `input.fingers` and publish their events,
 * but never drive `input.mouse`; a finger that lands outside every control reaches the game as
 * before. A press of one of its buttons gives a light haptic tap on a phone, off when
 * `app.haptics.isEnabled` is `false`; its sticks give none.
 *
 * It is shown while `input.lastUsedDevice` is `InputDevice.TOUCH`, as from the start on an
 * iPhone or iPad and under `TouchSimulation.MOUSE`: a key press, or a button press or stick push
 * on a controller, hides it and takes it out of the list, releasing what it held, while a
 * controller that only connects changes nothing. The next finger brings it back, a finger that
 * the game gets, since the player could not see the pad. A desktop shows it only once a touch
 * screen is touched. [TouchGamepadBuilder] says where each control goes and how it behaves.
 *
 * An app has one touch gamepad: a second call throws. So does a [builder] that adds nothing,
 * adds a stick or a button twice, adds a button with no place on the pad, such as a d-pad
 * button, or gives a button a blank label.
 *
 * Samples live in the sandbox because the pad needs a display; the declaration is shown with
 * `SceneBuilder.addTouchGamepad`.
 *
 * @throws IllegalArgumentException if the app has a touch gamepad already, or [builder] adds
 *   nothing, adds a stick or a button twice, adds a button with no place or gives a label that
 *   is blank.
 */
public fun App.addTouchGamepad(builder: TouchGamepadBuilder.() -> Unit) {
    require(input.touchGamepad.appSpec == null) { "App already has a touch gamepad." }
    input.touchGamepad.appSpec = touchGamepadSpecOf(builder)
}
