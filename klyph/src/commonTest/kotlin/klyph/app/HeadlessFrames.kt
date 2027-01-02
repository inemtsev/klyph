package klyph.app

import klyph.audio.Audio
import klyph.audio.AudioConfig
import klyph.audio.AudioOutput
import klyph.collision.Collider
import klyph.collision.Collisions
import klyph.collision.KinematicBody
import klyph.collision.Overlap
import klyph.collision.Shape
import klyph.collision.Solid
import klyph.entity.Commands
import klyph.entity.Entity
import klyph.entity.Interpolated
import klyph.entity.Lifetime
import klyph.entity.Transform
import klyph.entity.Velocity
import klyph.entity.World
import klyph.entity.advanceLifetimes
import klyph.entity.applyVelocities
import klyph.entity.propagateTransforms
import klyph.entity.recordPreviousTransforms
import klyph.event.Events
import klyph.event.WindowSafeAreaChanged
import klyph.input.Input
import klyph.math.Rect
import klyph.particle.ParticleEmitter
import klyph.particle.advanceParticles
import klyph.render.Camera
import klyph.render.Fade
import klyph.render.ScreenMapping
import klyph.render.Sprite
import klyph.render.SpriteAnimation
import klyph.render.Texture
import klyph.render.advanceFades
import klyph.render.advanceSpriteAnimations
import klyph.render.asRegion
import klyph.render.clampToBounds
import klyph.scene.Scene
import klyph.scene.SceneHost
import klyph.scene.SceneStack
import klyph.scene.TestSystem
import klyph.scene.buildScene
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Reads a count of what has been allocated so far. An interface, so that reading it boxes nothing. */
internal fun interface AllocationMeter {
    fun read(): Long
}

/**
 * A running game without its window, event pump and sprite pass, which need a display and a GPU:
 * [run] drives the real [FrameDriver] and runs the engine's part of each frame in the order
 * `FrameLoop.frame` does. The one scene publishes and reads events, reads resources, and has
 * colliders that overlap, a body on a floor, and entities for every per-frame engine step.
 *
 * It allocates nothing of its own in a frame, so what a test counts is the engine's.
 */
internal class HeadlessFrames {
    private val config = AppConfig(frameDelta = 20.milliseconds, audio = AudioConfig(output = AudioOutput.NONE))
    private val clock = TimeSource.Monotonic
    private val world = World()
    private val commands = Commands(world)
    private val events = Events()
    private val resources = Resources()
    private val screen = ScreenMapping().apply {
        update(pixelWidth = 800, pixelHeight = 600, pixelDensity = 1f, area = Rect(0f, 0f, 800f, 600f))
    }
    private val input = Input(events, screen = screen)
    private val scenes = SceneStack()
    private val collisions = Collisions(config.collisionCellSize)
    private val time = Time(config.fixedRate)
    private val stepper = FixedStepper(time.fixedDelta, config.maxFixedStepsPerFrame)
    private val lifecycle = AppLifecycle(save = {}, suspend = {}, audio = NoAudioSwitch)
    private val intake = FrameIntake(time, events, input, scenes, lifecycle)
    private val camera = Camera(viewportWidth = 800f, viewportHeight = 600f)
    private val windowState = WindowState(screen, FixedSafeArea, pixelWidth = 800, pixelHeight = 600, pixelDensity = 1f)
    private val audio = Audio(config.audio)
    private val stats = FrameStats()
    private val overlay = DebugOverlay(screen)
    private val schedule = Schedule()
    private val translate: () -> Unit = {}
    private val host = object : SceneHost {
        override val world: World get() = this@HeadlessFrames.world
        override val commands: Commands get() = this@HeadlessFrames.commands
        override fun enter(scene: Scene) = Unit
        override fun exit(scene: Scene) = Unit
    }

    private val score = Score()
    private val drifting = ArrayList<Velocity>()
    private val scored = Scored(points = 3)
    private var framesAsked = 0
    private var framesLeft = 0
    private var meter = AllocationMeter { 0L }
    private var readingBefore = 0L
    private var readingAfter = 0L

    /** Overlap events the scene's systems have read since the start. */
    var overlapsRead: Long = 0
        private set

    /** Fixed steps that ran since the start. */
    val fixedStepCount: Long get() = time.fixedStepCount

    /** Points the scene's systems have added up from the events they read. */
    val points: Long get() = score.points

    init {
        resources.insert(score)
        spawn()
        schedule.add(Phase.INPUT, TestSystem { resources.insert(score) })
        scenes.push(
            buildScene("play") {
                addSystem(
                    Phase.FIXED_UPDATE,
                    TestSystem {
                        events.publish(Ticked)
                        // There and back, so the grids stop growing once they have seen the way.
                        if (time.fixedStepCount % STEPS_EACH_WAY == 0L) {
                            for (i in 0 until drifting.size) {
                                drifting[i].dx = -drifting[i].dx
                                drifting[i].dy = -drifting[i].dy
                            }
                        }
                    },
                )
                addSystem(
                    Phase.UPDATE,
                    TestSystem {
                        val held = resources.get<Score>()
                        if (resources.has<Score>() && resources.getOrNull<Missing>() == null) held.points += 0
                        resources.remove<Missing>()
                        events.publish(scored)
                        if (events.any<Ticked>()) events.forEach<Ticked> { held.points++ }
                        events.forEach<Overlap> { overlapsRead++ }
                    },
                )
                addSystem(Phase.LATE_UPDATE, TestSystem { events.forEach<Scored> { score.points += it.points } })
                addSystem(Phase.RENDER, TestSystem { check(!events.any<Missing>()) })
            },
        )
        scenes.applyTransitions(host)
    }

    private fun spawn() {
        val region = Texture(8, 8).asRegion()
        // Pairs that stay overlapping while they drift, boxes and circles, and one too large for the grid.
        for (i in 0 until 8) {
            val shape = if (i % 2 == 0) Shape.Box(20f, 20f) else Shape.Circle(10f)
            for (side in 0 until 2) {
                val entity = entityAt(x = 100f + 60f * i + 8f * side, y = 100f)
                world.add(entity, Collider, Collider(shape))
                world.add(entity, Velocity, Velocity(20f, -20f).also { drifting.add(it) })
                world.add(entity, Interpolated, Interpolated)
            }
        }
        // The large one last, so detection finds it first and has to put its pairs in order.
        for (i in 0 until 2) world.add(entityAt(x = 1800f + 100f * i, y = 900f), Collider, Collider(Shape.Box(10f, 10f)))
        world.add(entityAt(x = 2000f, y = 1000f), Collider, Collider(Shape.Box(1600f, 1850f)))

        val floor = entityAt(x = 400f, y = 500f)
        world.add(floor, Collider, Collider(Shape.Box(600f, 20f)))
        world.add(floor, Solid, Solid())
        val hero = entityAt(x = 400f, y = 480f)
        world.add(hero, Collider, Collider(Shape.Box(16f, 20f)))
        world.add(hero, KinematicBody, KinematicBody(dy = 60f))

        val actor = entityAt(x = 20f, y = 20f)
        world.add(actor, Sprite, Sprite(region, width = 8f, height = 8f))
        world.add(actor, SpriteAnimation, SpriteAnimation(listOf(region, region), 30.milliseconds))
        world.add(actor, Fade, Fade(1000.seconds))
        world.add(actor, Lifetime, Lifetime(1000.seconds))
        world.add(actor, ParticleEmitter, ParticleEmitter(region, capacity = 64).apply { rate = 100f })
        world.propagateTransforms()
    }

    private fun entityAt(x: Float, y: Float): Entity {
        val entity = world.create()
        world.add(entity, Transform, Transform(x = x, y = y))
        return entity
    }

    /** Runs [frames] frames. */
    fun run(frames: Int) {
        framesAsked = frames
        framesLeft = frames
        val driver = FrameDriver(clock, lifecycle, config, pollInBackground = {}, sleep = {})
        driver.run(isQuitRequested = { isDone() }) { delta -> frame(delta) }
    }

    /**
     * Runs [frames] frames and returns how much [meter] went up from before the first to after the
     * last, so that what starting and ending the loop costs is left out.
     */
    fun measure(frames: Int, meter: AllocationMeter): Long {
        this.meter = meter
        run(frames)
        return readingAfter - readingBefore
    }

    /** Asked before every frame and once more after the last: reads [meter] at both ends. */
    private fun isDone(): Boolean {
        if (framesLeft == framesAsked) readingBefore = meter.read()
        if (framesLeft != 0) return false
        readingAfter = meter.read()
        return true
    }

    private fun frame(delta: Duration) {
        framesLeft--
        val start = clock.markNow()
        if (!intake.begin(delta, camera, translate)) return
        windowState.safeAreaChangeOrNull()?.let { events.publish(WindowSafeAreaChanged(it)) }
        audio.endFrame()
        run(Phase.INPUT)
        var mark = clock.markNow()
        stats.add(Phase.INPUT.ordinal, (mark - start).inWholeNanoseconds)

        val steps = stepper.accumulate(time.delta)
        time.fixedStepAlpha = stepper.alpha
        for (step in 0 until steps) {
            time.beginFixedStep()
            input.beginFixedStep()
            world.recordPreviousTransforms()
            run(Phase.FIXED_UPDATE)
            world.applyVelocities(time.deltaSeconds, scenes)
            collisions.moveBodies(world, time.deltaSeconds, scenes)
            input.endFixedStep()
            time.endFixedStep()
        }
        world.propagateTransforms()
        collisions.detect(world, events, scenes, refreshSolids = steps == 0)
        run(Phase.UPDATE)
        world.advanceLifetimes(time.delta, commands, scenes)
        world.advanceFades(time.delta, commands, scenes)
        if (!commands.isEmpty()) commands.apply()
        val particleCount = world.advanceParticles(time.deltaSeconds, scenes, commands)
        if (!commands.isEmpty()) commands.apply()
        world.advanceSpriteAnimations(time.delta, scenes, events, commands)
        if (!commands.isEmpty()) commands.apply()
        run(Phase.LATE_UPDATE)
        world.propagateTransforms()
        if (!commands.isEmpty()) commands.apply()
        run(Phase.RENDER)
        camera.clampToBounds()
        scenes.applyFrameTransitions(host, camera)
        time.endFrame()
        if (config.isLimitReachedBy(time)) framesLeft = 0
        mark = clock.markNow()
        stats.add(Phase.RENDER.ordinal, (mark - start).inWholeNanoseconds)
        stats.entityCount = world.entityCount
        stats.publish(
            totalNanos = start.elapsedNow().inWholeNanoseconds,
            fixedStepCount = steps,
            spriteCount = 0,
            drawCallCount = 0,
            collisionPairCount = collisions.pairCount,
            particleCount = particleCount,
        )
        overlay.record(stats.total)
    }

    private fun run(phase: Phase) {
        schedule.run(phase, world, commands, scenes.currentOrNull, scenes.currentOwner) { (it as TestSystem).action() }
    }

    override fun toString(): String = "HeadlessFrames(frames=${time.frameCount})"

    private companion object {
        const val STEPS_EACH_WAY = 120L
    }

    private class Score {
        var points: Long = 0
    }

    private class Missing

    private class Scored(val points: Int)

    private data object Ticked

    private object NoAudioSwitch : AudioSwitch {
        override fun pause() = Unit
        override fun resume() = Unit
    }

    private object FixedSafeArea : SafeAreaSource {
        override val safeAreaX: Int get() = 0
        override val safeAreaY: Int get() = 0
        override val safeAreaWidth: Int get() = 800
        override val safeAreaHeight: Int get() = 600
    }
}
