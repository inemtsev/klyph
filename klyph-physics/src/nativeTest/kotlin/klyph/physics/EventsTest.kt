package klyph.physics

import klyph.math.Vec2
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventsTest {
    private val particles = Particles()
    private val events = Events(particles)
    private val a = particles.add(0f, 0f)
    private val b = particles.add(0f, 0f)

    @Test
    fun aFloorTouchIsSeenThisStepButOnlyRememberedAsLastStepAfterTheNextBegins() {
        events.beginStep()
        events.recordFloor(a.index, tag = 0)
        assertTrue(events.isOnFloor(a))
        assertFalse(events.wasOnFloor(a), "this step's touch is not last step's")
        assertFalse(events.isOnFloor(b))
        events.beginStep()
        assertTrue(events.wasOnFloor(a))
        assertFalse(events.isOnFloor(a), "the new step starts with nothing touched")
        events.beginStep()
        assertFalse(events.wasOnFloor(a), "and is forgotten a step later")
    }

    @Test
    fun theTagsOfWhatWasTouchedAddUpForTheStepOnly() {
        events.beginStep()
        events.recordFloor(a.index, tag = 0b01)
        events.recordFloor(a.index, tag = 0b100)
        assertEquals(0b101, events.floorTagsOf(a).bits)
        assertEquals(SolidTags.NONE, events.floorTagsOf(b))
        events.beginStep()
        assertEquals(SolidTags.NONE, events.floorTagsOf(a))
    }

    @Test
    fun aNewParticleInAReusedSlotStartsWithNothingTouched() {
        events.beginStep()
        events.recordFloor(a.index, tag = 1)
        particles.remove(a)
        val c = particles.add(0f, 0f)
        assertEquals(a.index, c.index)
        assertNotEquals(a, c, "a new handle for the slot")
        assertFalse(events.isOnFloor(c))
        assertEquals(SolidTags.NONE, events.floorTagsOf(c))
    }

    @Test
    fun aBodyDroppedOnAFloorLandsStaysOnTopAndSaysSo() {
        val world = PhysicsWorld()
        world.solids = SolidGrid(20, 10, TestBodies.TILE).apply { for (c in 0 until columns) fill(c, 8, tags = TestBodies.PAD) }
        val blob = world.softBody(TestBodies.dome(), centerX = 160f, baseY = 60f)
        assertFalse(world.softBodies.isOnFloor(blob))
        // With its base gripping the floor, it sloshes for a few seconds before it's still.
        repeat(240) { world.step(TestBodies.DT) }
        val floor = 8 * TestBodies.TILE
        assertTrue(world.softBodies.isOnFloor(blob))
        assertTrue(world.softBodies.floorTagsOf(blob).intersects(TestBodies.PAD))
        assertTrue(world.softBodies.floorContactCountOf(blob) >= TestBodies.BASE_SEGMENTS, "the base rests on it")
        assertEquals(floor, world.softBodies.maxYOf(blob), 0.5f)
        assertEquals(0f, world.softBodies.meanVelocityYOf(blob), 1f)
        assertTrue(world.events.wasOnFloor(world.softBodies.particlesOf(blob)[0]) || world.events.wasOnFloor(world.softBodies.particlesOf(blob)[TestBodies.ARC_SEGMENTS]))
    }

    @Test
    fun aRoundParticleBouncesOffNothingAndRestsARadiusAboveTheFloor() {
        val world = PhysicsWorld()
        world.solids = SolidGrid(10, 10, TestBodies.TILE).apply { for (c in 0 until columns) fill(c, 8) }
        val p = world.particles.add(80f, 20f, radius = 5f)
        repeat(120) { world.step(TestBodies.DT) }
        assertEquals(8 * TestBodies.TILE - 5f, world.particles.yOf(p), 0.01f)
        assertTrue(world.events.isOnFloor(p))
    }

    @Test
    fun aSoftBodysTouchesAreOnlyWrittenDownInTheLastPassOfASubstep() {
        events.beginPass(last = false)
        assertFalse(events.records(owner = 0))
        assertEquals(0f, events.touchReach(owner = 0))
        events.beginPass(last = true)
        assertTrue(events.records(owner = 0))
        assertEquals(Events.TOUCH_SLOP, events.touchReach(owner = 0))
    }

    @Test
    fun aParticleThatBelongsToNoSoftBodyWritesNothingDown() {
        events.beginPass(last = true)
        assertFalse(events.records(owner = -1))
        assertEquals(0f, events.touchReach(owner = -1))
    }

    @Test
    fun outsideAStepTouchesAreWrittenDownSoAModuleDrivenByHandSeesThem() {
        assertTrue(events.records(owner = 0))
    }

    @Test
    fun aTouchSaidTwiceInOneStepBeginsOnceAndSaidAgainTheNextStepBeginsNothing() {
        events.beginStep()
        events.touch(TouchKind.SOFT_BODY, 0, TouchKind.SOLIDS, -1)
        events.touch(TouchKind.SOLIDS, -1, TouchKind.SOFT_BODY, 0)
        events.endStep()
        assertEquals(1, events.contactsBegun.size)
        events.beginStep()
        events.touch(TouchKind.SOFT_BODY, 0, TouchKind.SOLIDS, -1)
        events.endStep()
        assertEquals(0, events.contactsBegun.size)
        assertEquals(0, events.contactsEnded.size)
    }

    @Test
    fun aWorldStepEndsOnTheLastPassSoTheNextStepStartsRecording() {
        val world = PhysicsWorld(PhysicsConfig(iterations = 3))
        world.step(TestBodies.STEP)
        assertTrue(world.events.records(owner = 0))
    }

    @Test
    fun otherThanReturnsTheSideThatIsNotAskedFor() {
        val world = PhysicsWorld()
        world.solids = TestBodies.grid().apply { for (c in 0 until columns) fill(c, 9) }
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        val stranger = world.rigidBody(Shape.box(10f, 10f), 400f, 0f)
        repeat(120) {
            world.step(TestBodies.STEP)
            val begun = world.events.contactsBegun
            for (i in 0 until begun.size) {
                val touch = begun[i]
                assertEquals(TouchSide.SOLIDS, touch.otherThan(TouchSide.of(box)))
                assertEquals(TouchSide.of(box), touch.otherThan(TouchSide.SOLIDS))
                assertFailsWith<IllegalArgumentException> { touch.otherThan(TouchSide.of(stranger)) }
                return
            }
        }
        error("The box never landed.")
    }

    @Test
    fun otherThanOfATouchOfASideWithItselfReturnsIt() {
        val touch = Touch()
        touch.set(TouchSide.SOLIDS, TouchSide.SOLIDS)
        assertEquals(TouchSide.SOLIDS, touch.otherThan(TouchSide.SOLIDS))
    }

    private fun floor() = PhysicsWorld().apply {
        solids = TestBodies.grid().apply { for (c in 0 until columns) fill(c, 9) }
    }

    @Test
    fun aBodyOnTheFloorIsTouchingAndOneInTheAirIsNot() {
        val world = floor()
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 100f)
        world.step(TestBodies.STEP)
        assertFalse(world.events.isTouching(box), "still falling")
        repeat(60) { world.step(TestBodies.STEP) }
        assertTrue(world.events.isTouching(box))
    }

    @Test
    fun aBodyAsleepOnTheFloorStillTouchesIt() {
        val world = floor()
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        repeat(300) { world.step(TestBodies.STEP) }
        assertTrue(world.rigidBodies.isAsleep(box), "the box fell asleep")
        repeat(3) {
            world.step(TestBodies.STEP)
            assertTrue(world.events.isTouching(box))
        }
    }

    @Test
    fun aBodyLiftedOffTheFloorStopsTouching() {
        val world = floor()
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        repeat(60) { world.step(TestBodies.STEP) }
        assertTrue(world.events.isTouching(box))
        world.rigidBodies.setVelocity(box, 0f, -600f)
        repeat(4) { world.step(TestBodies.STEP) }
        assertFalse(world.events.isTouching(box))
    }

    @Test
    fun aSensorTouchIsNotATouch() {
        val world = PhysicsWorld(PhysicsConfig(gravity = Vec2.ZERO))
        val zone = world.rigidBody(Shape.box(40f, 40f), 100f, 100f, kind = BodyKind.STATIC)
        world.rigidBodies.setResponse(zone, ContactResponse.SENSE)
        val ball = world.rigidBody(Shape.circle(5f), 100f, 100f)
        world.step(TestBodies.STEP)
        assertTrue(world.events.sensorsEntered.size > 0)
        assertFalse(world.events.isTouching(ball))
        assertFalse(world.events.isTouching(zone))
    }

    @Test
    fun aNewBodyInAReusedSlotDoesNotInheritATouch() {
        val world = floor()
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        repeat(60) { world.step(TestBodies.STEP) }
        assertTrue(world.events.isTouching(box))
        world.rigidBodies.remove(box)
        val next = world.rigidBody(Shape.box(10f, 10f), 200f, 0f)
        assertEquals(box.index, next.index)
        assertFalse(world.events.isTouching(next))
        world.step(TestBodies.STEP)
        assertFalse(world.events.isTouching(next))
    }

    @Test
    fun isTouchingThrowsForARemovedBody() {
        val world = floor()
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        world.rigidBodies.remove(box)
        assertFailsWith<IllegalArgumentException> { world.events.isTouching(box) }
        assertFailsWith<IllegalArgumentException> { floor().events.isTouching(world.rigidBody(Shape.box(1f, 1f), 0f, 0f)) }
    }

    /** Drops a box from [height] above the floor with no damping, and returns the approach speed it landed at. */
    private fun landingSpeed(height: Float): Float {
        val world = PhysicsWorld(PhysicsConfig(damping = 0f)).apply {
            solids = TestBodies.grid().apply { for (c in 0 until columns) fill(c, 9) }
        }
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 9 * TestBodies.TILE - 5f - height)
        repeat(600) {
            world.step(TestBodies.STEP)
            val begun = world.events.contactsBegun
            for (i in 0 until begun.size) {
                val touch = begun[i]
                if (touch.involves(TouchSide.of(box)) && touch.involves(TouchSide.SOLIDS)) return touch.approachSpeed
            }
        }
        error("The box never landed.")
    }

    @Test
    fun aBoxLandsAtTheSpeedItFell() {
        val gravity = PhysicsConfig().gravity.y
        val low = landingSpeed(height = 30f)
        val high = landingSpeed(height = 100f)
        assertEquals(sqrt(2f * gravity * 30f), low, sqrt(2f * gravity * 30f) * 0.1f)
        assertEquals(sqrt(2f * gravity * 100f), high, sqrt(2f * gravity * 100f) * 0.1f)
        assertTrue(high > low, "the higher drop hit harder")
    }

    /**
     * Drops a crate [size] wide, turned by [angle], from [height] above the top of a blob resting on
     * the floor, with no damping, and returns the approach speed of its touch with the blob.
     */
    private fun blobLandingSpeed(height: Float, size: Float, angle: Float): Float {
        val world = PhysicsWorld(PhysicsConfig(damping = 0f)).apply {
            solids = SolidGrid(40, 30, TestBodies.TILE).apply { for (c in 0 until columns) for (r in 28 until 30) fill(c, r) }
        }
        val blob = world.softBody(SoftBodyShape.semiDisc(radius = 26f, arcSegments = 22, baseSegments = 12, coreMass = 34f), 320f, 448f)
        repeat(60) { world.step(TestBodies.DT) }
        val ring = world.softBodies.ringOf(blob)
        var top = Float.MAX_VALUE
        for (i in 0 until ring.size) top = minOf(top, ring.yAt(i))
        // half the crate's diagonal, so even turned it starts clear of the blob
        val crate = world.rigidBody(Shape.box(size, size), 320f, top - size * 0.75f - height, angle = angle)
        repeat(600) {
            world.step(TestBodies.DT)
            val begun = world.events.contactsBegun
            for (i in 0 until begun.size) {
                val touch = begun[i]
                if (touch.involves(TouchSide.of(crate)) && touch.involves(TouchSide.of(blob))) return touch.approachSpeed
            }
        }
        error("The crate never landed on the blob.")
    }

    @Test
    fun aCrateLandsOnABlobAtAboutTheSpeedItFell() {
        val fell = sqrt(2f * PhysicsConfig().gravity.y * 100f)
        // flat, its face meets the blob's particles; a narrow one turned on its corner sinks a corner in
        assertEquals(fell, blobLandingSpeed(height = 100f, size = 12f, angle = 0f), fell * 0.1f)
        assertEquals(fell, blobLandingSpeed(height = 100f, size = 28f, angle = 0f), fell * 0.1f)
        val corner = blobLandingSpeed(height = 100f, size = 12f, angle = 0.785f)
        assertTrue(corner > fell * 0.6f, "a corner sinking in closes as fast as it fell, along a slanted normal: $corner of $fell")
    }

    @Test
    fun aBoxAtRestBeginsNoTouchAndEndedAndSensorTouchesCarryNoSpeed() {
        val world = floor()
        val box = world.rigidBody(Shape.box(10f, 10f), 40f, 130f)
        repeat(120) { world.step(TestBodies.STEP) }
        repeat(30) {
            world.step(TestBodies.STEP)
            assertEquals(0, world.events.contactsBegun.size, "resting is not beginning")
        }
        world.rigidBodies.setVelocity(box, 0f, -600f)
        world.step(TestBodies.STEP)
        for (i in 0 until world.events.contactsEnded.size) assertEquals(0f, world.events.contactsEnded[i].approachSpeed)

        val zone = PhysicsWorld(PhysicsConfig(gravity = Vec2.ZERO))
        val sensor = zone.rigidBody(Shape.box(40f, 40f), 100f, 100f, kind = BodyKind.STATIC)
        zone.rigidBodies.setResponse(sensor, ContactResponse.SENSE)
        val ball = zone.rigidBody(Shape.circle(5f), 60f, 100f)
        zone.rigidBodies.setVelocity(ball, 300f, 0f)
        var entered = 0
        repeat(10) {
            zone.step(TestBodies.STEP)
            val list = zone.events.sensorsEntered
            for (i in 0 until list.size) {
                entered++
                assertEquals(0f, list[i].approachSpeed)
            }
        }
        assertEquals(1, entered, "the ball went into the sensor once")
    }
}
