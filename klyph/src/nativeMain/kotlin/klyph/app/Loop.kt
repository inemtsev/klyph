package klyph.app

import klyph.audio.Audio
import klyph.audio.AudioConfig
import klyph.audio.AudioOutput
import klyph.entity.advanceLifetimes
import klyph.entity.applyVelocities
import klyph.entity.propagateTransforms
import klyph.entity.recordPreviousTransforms
import klyph.particle.advanceParticles
import klyph.event.GamepadButtonPressed
import klyph.event.GamepadButtonReleased
import klyph.event.GamepadConnected
import klyph.event.GamepadDisconnected
import klyph.event.KeyPressed
import klyph.event.KeyReleased
import klyph.event.QuitRequested
import klyph.event.WindowFocusGained
import klyph.event.WindowFocusLost
import klyph.event.WindowDensityChanged
import klyph.event.WindowResized
import klyph.event.WindowSafeAreaChanged
import klyph.input.TouchGamepadArt
import klyph.input.TouchGamepadPainter
import klyph.math.Rect
import klyph.platform.AudioDevice
import klyph.platform.EventPump
import klyph.platform.Files
import klyph.platform.GpuDevice
import klyph.platform.HapticDevice
import klyph.platform.PlatformEventKind
import klyph.platform.PresentMode
import klyph.platform.SamplerFilter
import klyph.platform.Sdl
import klyph.platform.SdlException
import klyph.platform.ShaderFormat
import klyph.platform.printError
import klyph.platform.rumbleGamepads
import klyph.platform.Subsystem
import klyph.platform.Window
import klyph.platform.WindowFlag
import klyph.platform.WindowMode
import klyph.render.Camera
import klyph.render.advanceFades
import klyph.render.advanceSpriteAnimations
import klyph.render.clampToBounds
import klyph.render.lookAt
import klyph.render.pointsOf
import klyph.scene.SceneHost
import klyph.scene.SceneStack
import kotlin.time.Duration
import kotlin.time.TimeSource

/**
 * Opens a window, calls [setup] on a new [App], runs the frame loop until [App.quit] is called,
 * and releases everything before it returns. Call it from `main`, on the thread the program
 * started on.
 *
 * On an iPhone or iPad it does not return. iOS keeps a program alive after its main function, so
 * once everything is released the engine ends the process itself, and nothing a `main` holds
 * after this call runs there; put what must happen at the end into a [Phase.SHUTDOWN] system. The
 * process ends with exit status 0, or with 1 when an exception left this call, which the engine
 * prints to standard error with its stack trace first.
 *
 * [setup] registers systems with [App.addSystem]. Then [Phase.STARTUP] runs once, the loop runs
 * [Phase.INPUT], [Phase.FIXED_UPDATE] (zero or more steps), a transform propagation followed by
 * overlap detection through [App.collisions], [Phase.UPDATE], [Phase.LATE_UPDATE], another
 * transform propagation and [Phase.RENDER] once per frame until a frame ends with a quit
 * request, and finally [Phase.SHUTDOWN] runs once. STARTUP and SHUTDOWN run even when no frame
 * does. The loop also quits by itself once [AppConfig.frameLimit] frames have run or
 * [Time.elapsed] has reached [AppConfig.timeLimit]. At the start of INPUT the engine updates
 * [App.input] from the platform events and translates them into `klyph.event` events; inside a
 * FIXED_UPDATE step, [App.input]'s "just pressed" and "just released" answer for the changes since
 * the previous step instead of this frame's, so each change is seen by exactly one step. In each
 * FIXED_UPDATE step, after the systems have run and their commands have been applied, it moves
 * every entity with a `Velocity` by its velocity times [Time.fixedDelta], and then every
 * `KinematicBody` through [App.collisions], stopping it at the `Solid`s in its way. Right after
 * UPDATE it counts down every `Lifetime` and advances every `Fade`, destroying the entities whose
 * time is up. Between UPDATE and LATE_UPDATE it advances every `ParticleEmitter` by the frame's
 * delta, emitting at the entity's current world position. It advances every `SpriteAnimation` and
 * shows its current frame in the entity's `Sprite` at the start of LATE_UPDATE, publishing
 * `AnimationFinished` when a one-shot animation ends, and draws every entity with a `Transform`
 * and a `Sprite` or `Text` through [App.camera], clamped to its bounds, at the end of RENDER,
 * together with what RENDER systems queued on [App.canvas], which it then empties. Before each FIXED_UPDATE step it records the transform of
 * every entity marked `Interpolated`, and the drawing blends those entities between that record
 * and their current transform by [Time.fixedStepAlpha]. A `QuitRequested` event also calls
 * [App.quit], so closing the window ends the app. [App.commands] is applied after `setup`, after
 * every system and after the transform propagation.
 *
 * Each frame advances [Time.elapsed] by the time it took, at most 250 milliseconds, or by exactly
 * [AppConfig.frameDelta] when the config sets one, so runs and their screenshots repeat. The
 * loop renders and presents as usual either way.
 *
 * Right after it updates [App.input], the engine shows or hides [App.overlay] if
 * [AppConfig.overlayKey] went down this frame. While the overlay is visible, the engine queues it
 * on [App.canvas] after the last RENDER system, so it is drawn over everything else, at the
 * top-left corner of the window's safe area.
 *
 * While a touch gamepad declared with [App.addTouchGamepad] or [klyph.scene.SceneBuilder.addTouchGamepad] is
 * shown, the engine queues it on [App.canvas] after the last RENDER system and before the overlay,
 * so it is drawn over the game and under the overlay.
 *
 * In every phase but STARTUP and SHUTDOWN, the systems of the scene on top of [App.scenes] run
 * after the App-level systems. A pushed scene freezes the one below: its systems do not run, its
 * velocities, kinematic bodies, particle emitters, sprite animations, lifetimes, fades and colliders stand still, its entities keep rendering. The
 * engine skips the velocities, bodies, emitters and animations of entities a frozen scene owns when it advances them,
 * and leaves their colliders out of overlap detection, so they are in no `Overlap` event and no
 * [App.collisions] query finds them. Entities of no scene are never frozen. Once per frame, as soon
 * as the frame's duration is known and before INPUT, the engine adds that duration to
 * [klyph.scene.Scene.elapsed] of the scene on top, so the clock of a frozen scene stands still and
 * every phase of the frame, FIXED_UPDATE included, reads the same value. The scene transitions
 * queued during a frame apply at its end, after
 * drawing, and those queued in `setup` or STARTUP apply after STARTUP, before the first frame.
 * Before the transitions of a frame apply, the engine sets [App.camera]'s `offsetX` and `offsetY`
 * to 0, so a scene pushed over a shaking one, or uncovered by a pop, is drawn centered unless its
 * `onEnter` action or its systems set an offset again. Otherwise an offset keeps its value from
 * frame to frame until the game changes it.
 * After the last frame the [App.onSave] actions run, then every scene leaves the stack, top first,
 * running its `onExit` action and losing its entities, and then SHUTDOWN runs.
 *
 * On an iPhone or iPad the loop follows the app's standing with the system. While the app is only
 * inactive, under Control Center, the notification list, the app switcher or the lock screen,
 * frames run as usual and the game has had `WindowFocusLost`; [App.isActive] reads `false` until
 * the app is active again, and also in the first frame after a departure that no frame saw, such as
 * a trip to the background that began and ended between two frames. When the app goes to the background, the engine runs the [App.onSave] actions, then the
 * [App.onSuspend] actions, and pauses the audio device at once, from inside the frame's event
 * intake. That frame ends there, before any system runs, and counts as no frame: [App.time] still
 * reads as the frame before left it. Until the app is active again no frame runs, nothing is drawn
 * and the GPU is not used; the loop polls for events and sleeps. The events of the cut frame and
 * those that came meanwhile reach the systems in the first frame back, whose duration is that of
 * the last frame before, so [Time.elapsed], the scene clocks and the fixed steps do not jump, and
 * the audio device resumes. A trip to the background that begins and ends inside one frame, while
 * its events come in, lets that frame go on, and the frame after it also takes the duration of
 * the frame before. A low memory warning publishes `MemoryWarningReceived` in the next frame. A
 * desktop sends none of these signals.
 *
 * The camera starts with the window's size in points as its viewport, zoom 1 so that one world
 * unit is one point, and centered on the middle of the window, so world (0, 0) is the top-left
 * corner. With [AppConfig.designSize] the viewport is in design units and the camera starts on the
 * design rectangle's center, so world (0, 0) is its top-left corner. When the window is resized
 * the engine updates the viewport, the design mapping and `App.window.visibleArea`, and leaves the
 * camera where it is. When the window's pixel density changes, for example because it moved to another display,
 * the view keeps its framing without any change to the zoom, because the renderer turns points
 * into pixels, and the engine publishes `WindowDensityChanged`. When the window's safe area
 * changes, as when a phone turns, the engine fits a design size into the new area. Once a frame's
 * window events are all in, it publishes `WindowSafeAreaChanged` when `App.window.safeArea`, in
 * screen units, differs from the area last published, so at most once a frame; the area at
 * startup is `App.window.safeArea`.
 *
 * The window opens in [AppConfig.windowMode] with [AppConfig.cursor] applied. When
 * [AppConfig.screenshot] names a frame, the engine calls `App.window.capture` during that frame,
 * before [Phase.RENDER], so the file is written once the frame is drawn.
 *
 * Audio starts before the window when [AppConfig.audio] enables it: the engine starts SDL's audio
 * subsystem and opens the default playback device, which calls [App.audio]'s mixer on its own
 * thread. Without a device, or when the audio subsystem cannot start, it prints one line to
 * standard error and the app runs with `App.audio.isEnabled` set to `false`. At the start of every
 * frame, before INPUT, the engine closes the music streams the mixer is done with and refreshes
 * `App.audio.stats`; if the mixer has thrown on the audio thread, it prints the exception once and
 * turns audio off. At shutdown it closes the device, then [App.audio].
 *
 * The SDL video, gamepad and audio subsystems, the window, the GPU device, the audio device,
 * [App.assets], [App.audio] and the renderer exist only while this call runs, and only one app may
 * run at a time. Exceptions thrown by [setup], a system or an [App.onSave] or [App.onSuspend]
 * action end the loop without running the [App.onSave] actions that follow the last frame, the
 * scenes' `onExit` actions or SHUTDOWN; everything is still released, and the exception
 * propagates, or on iOS ends the process as described above.
 * Initialization fails with an exception if SDL, the window or the GPU device cannot be created.
 *
 * Samples live in the sandbox because they need a display.
 *
 * @throws klyph.platform.SdlException if SDL, the window or the GPU device cannot be initialized.
 */
public fun runApp(config: AppConfig = AppConfig(), setup: App.() -> Unit) {
    // On iOS this enters SDL's own main, which calls the block back once the app has launched and
    // ends the process after it. On a desktop it calls the block.
    Sdl.runMain { runAppOnMain(config, setup) }
}

/** Runs the app described by [runApp] from start to end, inside the program's main function. */
private fun runAppOnMain(config: AppConfig, setup: App.() -> Unit) {
    Sdl.init(setOf(Subsystem.VIDEO, Subsystem.GAMEPAD))
    try {
        val audio = Audio(config.audio)
        try {
            // The device closes first, so the mixer is no longer called when audio closes.
            openAudioDeviceOrNull(audio, config.audio).use { audioDevice ->
                openWindow(config).use { window ->
                    GpuDevice(setOf(ShaderFormat.MSL, ShaderFormat.SPIRV, ShaderFormat.DXIL), config.validation).use { device ->
                        device.claim(window)
                        try {
                            val presentMode = if (device.supportsPresentMode(window, config.presentMode)) {
                                device.setPresentMode(window, config.presentMode)
                                config.presentMode
                            } else {
                                PresentMode.VSYNC
                            }
                            // Opening the assets also uploads the built-in font, so the device must exist.
                            val assetRoot = config.assetRoot ?: (Files.basePath + "assets/")
                            Assets(device, assetRoot, config.textureFilter, config.atlas).use { assets ->
                                SpritePass(device, window, config.target, config.gpuSync).use { pass ->
                                    val storage = storageOf(config)
                                    // Nothing can be written beside the executable there, so captures go where saves go.
                                    // The folder is still only found when a capture asks for it.
                                    if (Files.isBasePathReadOnly) window.captureDirectory = { storage.root }
                                    // The phone's motor is made here, on the main thread, as UIKit wants.
                                    val haptics = DeviceHaptics(HapticDevice())
                                    val app = App(config, window, presentMode, assets, startCamera(window), audio, storage, haptics)
                                    val lifecycle = AppLifecycle(
                                        save = app::runSaveActions,
                                        suspend = app::runSuspendActions,
                                        audio = DeviceAudioSwitch(audioDevice),
                                    )
                                    app.lifecycle = lifecycle
                                    app.setup()
                                    if (!app.commands.isEmpty()) app.commands.apply()
                                    // The pump hands the phone's lifecycle signals to the app as they arrive, from inside its polls.
                                    EventPump(lifecycleListener = lifecycle::handle).use { pump ->
                                        haptics.pump = pump
                                        try {
                                            FrameLoop(app, pump, pass, audioDevice, lifecycle).run()
                                        } finally {
                                            haptics.pump = null
                                        }
                                    }
                                }
                            }
                        } finally {
                            device.unclaim(window)
                        }
                    }
                }
            }
        } finally {
            audio.close()
        }
    } finally {
        Sdl.quit()
    }
}

/**
 * Starts SDL's audio subsystem and opens the default playback device fed by [audio]'s mixer, or
 * turns [audio] off and returns `null` when [config] disables audio or no device can be opened.
 * A disabled config is silent; a failure prints one line to standard error naming the reason.
 *
 * The audio subsystem starts on its own, after video, so a missing or broken audio driver leaves
 * the rest of the app running.
 */
private fun openAudioDeviceOrNull(audio: Audio, config: AudioConfig): AudioDevice? {
    if (config.output == AudioOutput.NONE) {
        audio.isEnabled = false
        return null
    }
    return try {
        Sdl.init(setOf(Subsystem.AUDIO))
        AudioDevice.open(
            sampleRate = config.sampleRate,
            bufferFrames = config.bufferFrames,
            category = config.category,
            renderer = audio.renderer,
        )
    } catch (e: SdlException) {
        audio.isEnabled = false
        printError("klyph: audio is off: ${e.message}")
        null
    }
}

/**
 * Opens the app's resizable, high-density window in [AppConfig.windowMode] and applies
 * [AppConfig.cursor] to it.
 */
private fun openWindow(config: AppConfig): Window {
    val flags = mutableSetOf(WindowFlag.RESIZABLE, WindowFlag.HIGH_PIXEL_DENSITY)
    if (config.windowMode == WindowMode.FULLSCREEN) flags += WindowFlag.FULLSCREEN
    val window = Window(config.title, config.width, config.height, flags)
    window.cursor = config.cursor
    return window
}

/**
 * Returns the part of the window, in points from its top-left corner, that a design size's design
 * rectangle is fitted into: the window's safe area, read from the system now, so it is never older
 * than the event being handled.
 */
internal fun Window.areaToFitInto(): Rect =
    Rect(safeAreaX.toFloat(), safeAreaY.toFloat(), safeAreaWidth.toFloat(), safeAreaHeight.toFloat())

/**
 * Returns a camera at zoom 1, so one world unit is one point, whose viewport is [window]'s drawable
 * size in points, positioned so that world (0, 0) is the window's top-left corner. With a design
 * size, [App] gives it the design viewport and centers it on the design rectangle.
 */
private fun startCamera(window: Window): Camera {
    val density = window.pixelDensity
    val width = pointsOf(window.pixelWidth, density)
    val height = pointsOf(window.pixelHeight, density)
    return Camera(viewportWidth = width, viewportHeight = height).apply {
        lookAt(width / 2f, height / 2f)
    }
}

/**
 * Returns [AppConfig.frameDelta] when the config sets one, and otherwise [measured], the real
 * time since the previous frame began. The result is the duration the frame that just began
 * advances game time by; [Time.beginFrame] clamps it and the fixed-step counter takes it as it comes.
 */
internal fun AppConfig.frameDeltaOf(measured: Duration): Duration = frameDelta ?: measured

/**
 * Ends a run whose loop ended by itself: runs [lifecycle]'s save actions unless they have run and
 * no frame has gone on to its systems since, then [exitScenes], then [shutdown], each only when the
 * one before it returned, so an exception from one propagates and skips the rest.
 */
internal fun endRun(lifecycle: AppLifecycle, exitScenes: () -> Unit, shutdown: () -> Unit) {
    lifecycle.saveAtEnd()
    exitScenes()
    shutdown()
}

/**
 * Returns `true` once [time] has counted [AppConfig.frameLimit] frames or its [Time.elapsed] has
 * reached [AppConfig.timeLimit]. A frame the background cuts short counts as none, so it brings
 * neither closer.
 */
internal fun AppConfig.isLimitReachedBy(time: Time): Boolean {
    val frames = frameLimit
    val seconds = timeLimit
    return (frames != null && time.frameCount >= frames) || (seconds != null && time.elapsed >= seconds)
}

/**
 * Returns `true` when the frame [time] is in is the one [AppConfig.screenshot] names, counted from
 * 1 over the frames that ran, so a frame the background cuts short moves the number on by none.
 */
internal fun AppConfig.isScreenshotFrame(time: Time): Boolean {
    val screenshot = screenshot ?: return false
    // time.frameCount counts completed frames, so this frame is number frame + 1.
    return time.frameCount + 1 == screenshot.frame.toLong()
}

/**
 * Applies the transitions queued on this stack through [host] at the end of a frame. When any is
 * queued, it first sets [camera]'s offset to 0, so the scene that ends up on top is drawn centered
 * unless its `onEnter` action sets an offset; a frame that changes no scene leaves the offset as
 * the game set it.
 */
internal fun SceneStack.applyFrameTransitions(host: SceneHost, camera: Camera) {
    if (hasQueuedTransitions) {
        camera.offsetX = 0f
        camera.offsetY = 0f
    }
    applyTransitions(host)
}

/** Reads [window]'s safe area from the system on every call. */
private class WindowSafeArea(private val window: Window) : SafeAreaSource {
    override val safeAreaX: Int get() = window.safeAreaX
    override val safeAreaY: Int get() = window.safeAreaY
    override val safeAreaWidth: Int get() = window.safeAreaWidth
    override val safeAreaHeight: Int get() = window.safeAreaHeight

    override fun toString(): String = "WindowSafeArea(window=$window)"
}

/**
 * Taps the phone's motor through [phone] and rumbles the gamepads [pump] has open. Before the pump
 * exists, during `setup`, and after it is closed, a rumble does nothing.
 */
private class DeviceHaptics(private val phone: HapticDevice) : HapticOutput {
    /** The pump whose gamepads rumble, or `null` while there is none. */
    var pump: EventPump? = null

    override fun tapPhone(strength: Float) {
        phone.tapPhone(strength)
    }

    override fun rumbleGamepads(strength: Float) {
        pump?.rumbleGamepads(strength)
    }

    override fun toString(): String = "DeviceHaptics($phone, pump=$pump)"
}

/**
 * Pauses and resumes [device], the app's audio device, or does nothing without one. A device that
 * refuses prints one line to standard error and the app goes on, because the switch runs while the
 * app leaves or returns, where a failure must not end it.
 */
private class DeviceAudioSwitch(private val device: AudioDevice?) : AudioSwitch {
    override fun pause() {
        try {
            device?.pause()
        } catch (e: SdlException) {
            printError("klyph: audio did not pause: ${e.message}")
        }
    }

    override fun resume() {
        try {
            device?.resume()
        } catch (e: SdlException) {
            printError("klyph: audio did not resume: ${e.message}")
        }
    }

    override fun toString(): String = "DeviceAudioSwitch(device=$device)"
}

/** Runs [app]'s phases: startup, frames until a quit request, shutdown. */
private class FrameLoop(
    private val app: App,
    private val pump: EventPump,
    private val pass: SpritePass,
    private val audioDevice: AudioDevice?,
    private val lifecycle: AppLifecycle,
) {
    private val clock = TimeSource.Monotonic
    private val stepper = FixedStepper(app.time.fixedDelta, app.config.maxFixedStepsPerFrame)
    private val intake = FrameIntake(app.time, app.events, app.input, app.scenes, lifecycle)

    /** Draws the touch gamepad while it is shown. */
    private val touchGamepadPainter = TouchGamepadPainter(app.input.touchGamepad)

    /** The touch gamepad's art, uploaded the first time the pad is drawn, so an app without one uploads nothing. */
    private var touchGamepadArtOrNull: TouchGamepadArt? = null

    /** [translatePlatformEvents] as a function value, made once so no frame allocates one. */
    private val translate: () -> Unit = ::translatePlatformEvents

    /**
     * The window's size, density and safe area as the window events left them, with [App.screen]
     * fitted to them. It decides, once a frame's events are in, whether the safe area a game reads
     * moved, after the platform reports a new area, and with a design size also after a resize, a
     * density change or the sprite pass's refit changed the scale.
     */
    private val windowState = WindowState(
        screen = app.screen,
        source = WindowSafeArea(app.window),
        pixelWidth = app.window.pixelWidth,
        pixelHeight = app.window.pixelHeight,
        pixelDensity = app.window.pixelDensity,
        // The camera and the window take every new fit, as the platform's events come in.
        onRefit = {
            app.screen.applyTo(app.camera)
            app.screen.applyTo(app.window)
        },
    )

    fun run() {
        val startup = clock.markNow()
        app.run(Phase.STARTUP)
        app.applySceneTransitions()
        app.stats.recordStartup(startup.elapsedNow().inWholeNanoseconds)

        // A frame limit of zero runs no frame; a time limit needs a frame to count time.
        val frameLimit = app.config.frameLimit
        if (frameLimit != null && frameLimit <= 0) app.quit()
        val driver = FrameDriver(
            clock = clock,
            lifecycle = lifecycle,
            config = app.config,
            pollInBackground = { intake.takeInBackground(translate) },
            sleep = { duration -> Sdl.delay(duration.inWholeMilliseconds.toInt()) },
        )
        driver.run(isQuitRequested = { app.isQuitRequested }, frame = ::frame)
        endRun(lifecycle, exitScenes = app::exitScenes, shutdown = { app.run(Phase.SHUTDOWN) })
    }

    private fun frame(delta: Duration) {
        val start = clock.markNow()
        val time = app.time
        val stats = app.stats
        // A frame the background cuts short ends here, with its events kept for the first frame back.
        if (!intake.begin(delta, app.camera, translate)) return
        // Once all of the frame's window events are in, so one frame publishes at most one. The
        // sprite pass may also have refitted to the target it drew into since the last frame.
        windowState.safeAreaChangeOrNull()?.let { app.events.publish(WindowSafeAreaChanged(it)) }
        updateAudio()
        toggleOverlay()
        app.run(Phase.INPUT)
        var mark = clock.markNow()
        stats.add(Phase.INPUT.ordinal, (mark - start).inWholeNanoseconds)

        val steps = stepper.accumulate(time.delta)
        time.fixedStepAlpha = stepper.alpha
        for (step in 0 until steps) {
            time.beginFixedStep()
            app.input.beginFixedStep()
            app.world.recordPreviousTransforms()
            app.run(Phase.FIXED_UPDATE)
            // Where a last FIXED_UPDATE system would move bodies, after the systems' commands applied.
            app.world.applyVelocities(time.deltaSeconds, app.scenes)
            // Bodies after plain velocities, against the solids as this step's systems left them.
            app.collisions.moveBodies(app.world, time.deltaSeconds, app.scenes)
            app.input.endFixedStep()
            time.endFixedStep()
        }
        mark = lap(Phase.FIXED_UPDATE.ordinal, mark)

        // Parented colliders need this frame's world transforms before detection.
        app.world.propagateTransforms()
        mark = lap(FrameStats.PROPAGATION, mark)
        app.collisions.detect(app.world, app.events, app.scenes, refreshSolids = steps == 0)
        mark = lap(FrameStats.COLLISION, mark)

        app.run(Phase.UPDATE)
        // Lifetimes and fades count down with UPDATE; what they destroy is gone before particles advance.
        app.world.advanceLifetimes(time.delta, app.commands, app.scenes)
        app.world.advanceFades(time.delta, app.commands, app.scenes)
        if (!app.commands.isEmpty()) app.commands.apply()
        mark = lap(Phase.UPDATE.ordinal, mark)

        val particleCount = app.world.advanceParticles(time.deltaSeconds, app.scenes, app.commands)
        if (!app.commands.isEmpty()) app.commands.apply()
        mark = lap(FrameStats.PARTICLES, mark)

        app.world.advanceSpriteAnimations(time.delta, app.scenes, app.events, app.commands)
        if (!app.commands.isEmpty()) app.commands.apply()
        app.run(Phase.LATE_UPDATE)
        mark = lap(Phase.LATE_UPDATE.ordinal, mark)

        app.world.propagateTransforms()
        if (!app.commands.isEmpty()) app.commands.apply()
        mark = lap(FrameStats.PROPAGATION, mark)

        queueScreenshot()
        // The canvas accepts calls from the first RENDER system until the pass has read it.
        app.canvas.open()
        app.run(Phase.RENDER)
        // Over the game's own drawing and under the overlay.
        if (app.input.touchGamepad.isShown) touchGamepadPainter.draw(app.canvas, touchGamepadArt(), app.assets.defaultFont)
        if (app.overlay.isVisible) {
            // Inside the safe area, so a phone's camera housing and rounded corners leave it readable.
            val window = app.window
            app.overlay.draw(
                app.canvas, app.assets.defaultFont, stats, time.fixedDelta, app.audio.stats.activeVoiceCount,
                left = window.safeAreaX.toFloat(), top = window.safeAreaY.toFloat(), width = window.safeAreaWidth.toFloat(),
            )
        }
        app.camera.clampToBounds()
        pass.render(app)
        lap(Phase.RENDER.ordinal, mark)

        app.applyFrameTransitions()
        time.endFrame()
        if (isLimitReached()) app.quit()
        if (!pass.wasDrawn && !app.isQuitRequested) Sdl.delay(MINIMIZED_SLEEP_MS)
        stats.entityCount = app.world.entityCount
        stats.publish(
            totalNanos = start.elapsedNow().inWholeNanoseconds,
            fixedStepCount = steps,
            spriteCount = pass.spriteCount,
            drawCallCount = pass.drawCallCount,
            collisionPairCount = app.collisions.pairCount,
            particleCount = particleCount,
        )
        app.overlay.record(stats.total)
    }

    /** Returns the touch gamepad's art, uploading it with [App.assets] on the first call. */
    private fun touchGamepadArt(): TouchGamepadArt =
        touchGamepadArtOrNull ?: TouchGamepadArt.of(app.assets.createTexture(TouchGamepadArt.image(), SamplerFilter.LINEAR)).also {
            touchGamepadArtOrNull = it
        }

    /** Returns `true` once [AppConfig.frameLimit] frames have run or [Time.elapsed] has reached [AppConfig.timeLimit]. */
    private fun isLimitReached(): Boolean = app.config.isLimitReachedBy(app.time)

    /** Queues a capture of this frame when it is the one [AppConfig.screenshot] names. */
    private fun queueScreenshot() {
        val screenshot = app.config.screenshot ?: return
        if (app.config.isScreenshotFrame(app.time)) app.window.capture(screenshot.path)
    }

    /** Shows or hides [App.overlay] when [AppConfig.overlayKey] went down this frame. */
    private fun toggleOverlay() {
        val key = app.config.overlayKey ?: return
        if (app.input.keyboard.isJustPressed(key)) app.overlay.isVisible = !app.overlay.isVisible
    }

    /**
     * Turns audio off, with one line to standard error, once the mixer has failed on the audio
     * thread, then closes the music streams the mixer is done with and refreshes the audio stats.
     */
    private fun updateAudio() {
        val audio = app.audio
        if (audio.isEnabled) {
            val failure = audioDevice?.failureOrNull()
            if (failure != null) {
                audio.isEnabled = false
                printError("klyph: audio is off: the mixer failed on the audio thread: $failure")
            }
        }
        audio.endFrame()
    }

    /** Adds the time since [mark] to [slot] of the frame's stats and returns the current time. */
    private fun lap(slot: Int, mark: TimeSource.Monotonic.ValueTimeMark): TimeSource.Monotonic.ValueTimeMark {
        val now = clock.markNow()
        app.stats.add(slot, (now - mark).inWholeNanoseconds)
        return now
    }

    /**
     * Drains the platform's event queue into [App.input] and [App.events], the engine's first step
     * of [Phase.INPUT].
     */
    private fun translatePlatformEvents() {
        val events = app.events
        val input = app.input
        while (pump.pollNext()) {
            input.handle(pump)
            when (pump.eventKind) {
                PlatformEventKind.QUIT -> {
                    events.publish(QuitRequested)
                    app.quit()
                }
                PlatformEventKind.KEY_DOWN ->
                    events.publish(KeyPressed(pump.keyCode, isRepeat = pump.isRepeat, pump.scancode))
                PlatformEventKind.KEY_UP -> events.publish(KeyReleased(pump.keyCode, pump.scancode))
                // App.input publishes the mouse and finger events, since a finger can drive the mouse and the mouse act as a finger.
                else -> publishDeviceOrWindowEvent()
            }
        }
    }

    private fun publishDeviceOrWindowEvent() {
        val events = app.events
        when (pump.eventKind) {
            PlatformEventKind.GAMEPAD_CONNECTED -> events.publish(GamepadConnected(pump.gamepadId, pump.gamepadName))
            PlatformEventKind.GAMEPAD_DISCONNECTED -> events.publish(GamepadDisconnected(pump.gamepadId))
            PlatformEventKind.GAMEPAD_BUTTON_DOWN ->
                events.publish(GamepadButtonPressed(pump.gamepadId, pump.gamepadButton))
            PlatformEventKind.GAMEPAD_BUTTON_UP ->
                events.publish(GamepadButtonReleased(pump.gamepadId, pump.gamepadButton))
            // Axis motion is state only: App.input holds the latest value.
            PlatformEventKind.GAMEPAD_AXIS_MOVED -> Unit
            PlatformEventKind.WINDOW_FOCUS_GAINED -> events.publish(WindowFocusGained)
            PlatformEventKind.WINDOW_FOCUS_LOST -> events.publish(WindowFocusLost)
            PlatformEventKind.WINDOW_RESIZED -> {
                pass.resize(pump.pixelWidth, pump.pixelHeight)
                windowState.resize(pump.pixelWidth, pump.pixelHeight)
                events.publish(WindowResized(pixelWidth = pump.pixelWidth, pixelHeight = pump.pixelHeight))
            }
            PlatformEventKind.WINDOW_DENSITY_CHANGED -> {
                // The platform also reports content scale changes that leave the density as it was.
                val density = pump.pixelDensity
                if (windowState.changeDensity(density)) {
                    pass.updateDensity(density)
                    events.publish(WindowDensityChanged(density))
                }
            }
            // A new safe area refits the design rectangle by the same path as a resize.
            PlatformEventKind.WINDOW_SAFE_AREA_CHANGED -> windowState.refit()
            else -> Unit
        }
    }

    override fun toString(): String = "FrameLoop(app=$app)"

    private companion object {
        const val MINIMIZED_SLEEP_MS = 16
    }
}
