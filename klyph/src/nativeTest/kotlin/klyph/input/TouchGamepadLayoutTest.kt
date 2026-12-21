package klyph.input

import klyph.event.Events
import klyph.math.Rect
import klyph.platform.GamepadButton
import klyph.platform.PlatformEvent
import klyph.platform.FingerId
import klyph.render.Camera
import klyph.render.Canvas
import klyph.render.DesignSize
import klyph.render.ScaleMode
import klyph.render.ScreenMapping
import klyph.render.Texture
import klyph.text.BuiltInFont
import kotlin.math.abs
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours

/**
 * Where the touch gamepad puts its controls: inside an uneven safe area in portrait and in
 * landscape, the same physical size with a design size as without, out of a design size's bars,
 * shrunk where nothing fits, and laid out again when the window turns.
 */
class TouchGamepadLayoutTest {
    private val full = touchGamepadSpecOf {
        leftStick()
        rightStick()
        button(GamepadButton.SOUTH, label = "A")
        button(GamepadButton.EAST, label = "B")
        button(GamepadButton.WEST, label = "X")
        button(GamepadButton.NORTH, label = "Y")
        button(GamepadButton.START)
        button(GamepadButton.BACK)
        button(GamepadButton.LEFT_SHOULDER, label = "L")
        button(GamepadButton.RIGHT_SHOULDER, label = "R")
    }

    /**
     * A phone upright, 390 by 844 points at density 3, its safe area clear of the camera housing at
     * the top and the home indicator at the bottom.
     */
    private val portraitArea = Rect(0f, 47f, 390f, 763f)

    /** The same phone turned, the camera housing on the left, so the safe area is uneven: 59 points left, 47 right, 21 at the bottom. */
    private val landscapeArea = Rect(59f, 0f, 738f, 369f)

    private fun mapping(width: Int, height: Int, area: Rect, design: DesignSize? = null, density: Float = 3f) =
        ScreenMapping(design).apply {
            update(pixelWidth = (width * density).toInt(), pixelHeight = (height * density).toInt(), pixelDensity = density, area = area)
        }

    /** Returns a touch gamepad over [screen] declaring [spec], shown and laid out as after a frame on a phone. */
    private fun shown(screen: ScreenMapping, spec: TouchGamepadSpec = full): Input {
        val input = Input(Events(), touchSimulation = TouchSimulation.MOUSE, screen = screen)
        input.touchGamepad.appSpec = spec
        input.beginFrame()
        input.endFrame(Camera(viewportWidth = 100f, viewportHeight = 100f))
        assertTrue(input.touchGamepad.isShown)
        return input
    }

    /** Asserts that every control of [pad] lies inside [area], in points, and that none overlaps another. */
    private fun assertInside(pad: TouchGamepad, area: Rect) {
        val layout = pad.layout
        val spec = pad.spec!!
        val circles = mutableListOf<Triple<Float, Float, Float>>()
        if (spec.hasLeftStick) circles += Triple(layout.leftStick.homeX, layout.leftStick.homeY, layout.leftStick.baseRadius)
        if (spec.hasRightStick) circles += Triple(layout.rightStick.homeX, layout.rightStick.homeY, layout.rightStick.baseRadius)
        for (i in spec.buttons.indices) circles += Triple(layout.buttonX[i], layout.buttonY[i], layout.buttonRadius[i])
        for ((x, y, r) in circles) {
            assertTrue(x - r >= area.x && x + r <= area.x + area.width, "Circle at ($x, $y) of radius $r leaves $area across.")
            assertTrue(y - r >= area.y && y + r <= area.y + area.height, "Circle at ($x, $y) of radius $r leaves $area down.")
        }
        for (a in circles.indices) {
            for (b in a + 1 until circles.size) {
                val (ax, ay, ar) = circles[a]
                val (bx, by, br) = circles[b]
                val distance = kotlin.math.sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
                assertTrue(distance >= ar + br, "Circles ${circles[a]} and ${circles[b]} overlap.")
            }
        }
    }

    @Test
    fun uprightOnAPhoneTheRightStickRestsAboveTheDiamondAtFullSize() {
        val pad = shown(mapping(390, 844, portraitArea)).touchGamepad
        val layout = pad.layout
        assertEquals(1f, layout.scale, "A phone upright has room for every control at full size.")
        assertTrue(layout.isStacked, "Too narrow for the right stick beside the diamond.")
        assertEquals(64f, layout.leftStick.baseRadius)
        assertEquals(88f, layout.leftStick.homeX)
        assertEquals(810f - 88f, layout.leftStick.homeY, "The bottom of the safe area is 810.")
        assertEquals(390f - 24f - 80f, layout.rightStick.homeX, "Over the diamond's middle.")
        assertTrue(layout.rightStick.homeY < layout.buttonY[3] - 30f, "Above NORTH.")
        assertEquals(47f + 24f + 20f, layout.buttonY[4], "START sits under the camera housing, inside the safe area.")
        assertInside(pad, portraitArea)
    }

    @Test
    fun turnedTheControlsKeepClearOfTheUnevenEdges() {
        val pad = shown(mapping(844, 390, landscapeArea)).touchGamepad
        val layout = pad.layout
        assertEquals(1f, layout.scale)
        assertFalse(layout.isStacked)
        assertEquals(59f + 24f + 64f, layout.leftStick.homeX, "24 points in from the camera housing's side.")
        assertEquals(369f - 88f, layout.leftStick.homeY, "Above the home indicator.")
        assertEquals(797f - 24f - 80f, layout.buttonX[0], "SOUTH under the diamond's middle, 24 points in from the safe area.")
        assertEquals(797f - 24f - 20f, layout.buttonX[4], "START.")
        assertEquals(59f + 24f + 20f, layout.buttonX[5], "BACK.")
        assertInside(pad, landscapeArea)
    }

    @Test
    fun aDesignSizeLeavesThePhysicalSizesAndPlacesAsTheyAre() {
        for (area in listOf(portraitArea, landscapeArea)) {
            val wide = area.width > area.height
            val (width, height) = if (wide) 844 to 390 else 390 to 844
            val points = shown(mapping(width, height, area)).touchGamepad.layout
            val design = shown(mapping(width, height, area, DesignSize(320, 180, ScaleMode.EXPAND))).touchGamepad.layout
            assertEquals(points.scale, design.scale, "In $area.")
            assertEquals(points.leftStick.baseRadius, design.leftStick.baseRadius)
            for (i in 0 until full.buttons.size) {
                assertEquals(points.buttonRadius[i], design.buttonRadius[i], "Button $i in $area.")
                assertTrue(abs(points.buttonX[i] - design.buttonX[i]) < 0.01f, "Button $i x ${points.buttonX[i]}, ${design.buttonX[i]}.")
                assertTrue(abs(points.buttonY[i] - design.buttonY[i]) < 0.01f, "Button $i y ${points.buttonY[i]}, ${design.buttonY[i]}.")
            }
        }
    }

    @Test
    fun aDesignSizesDrawingIsInDesignUnitsAtThePhysicalSize() {
        val builtIn = BuiltInFont.over(Texture(BuiltInFont.ATLAS_WIDTH, BuiltInFont.ATLAS_HEIGHT))
        val art = TouchGamepadArt.of(Texture(2 * TouchGamepadArt.SIZE + 4, TouchGamepadArt.SIZE + 2))
        fun stickBase(screen: ScreenMapping): FloatArray {
            val pad = shown(screen).touchGamepad
            val canvas = Canvas(builtIn.whitePixel).apply { open() }
            assertTrue(TouchGamepadPainter(pad).draw(canvas, art, builtIn.font) > 0)
            // The first quad is the left stick's base.
            return FloatArray(6) { canvas.quads.records[it] }.also { canvas.finish() }
        }
        val plain = stickBase(mapping(844, 390, landscapeArea))
        val screen = mapping(844, 390, landscapeArea, DesignSize(320, 180, ScaleMode.EXPAND))
        val design = stickBase(screen)
        assertEquals(128f, plain[4], "128 points across without a design size.")
        assertTrue(abs(128f * screen.scaleX - design[4]) < 0.001f, "The same 128 points in design units: ${design[4]}.")
        assertTrue(abs(plain[0] * screen.scaleX + screen.offsetX - design[0]) < 0.001f)
        assertTrue(screen.scaleX < 0.5f, "A 320 by 180 design on this phone has fewer units than points.")
    }

    @Test
    fun aFitDesignKeepsTheControlsOutOfTheBars() {
        val screen = mapping(390, 844, portraitArea, DesignSize(320, 180, ScaleMode.FIT))
        val pad = shown(screen).touchGamepad
        val visible = screen.visibleArea
        val inPoints = Rect(
            x = pad.screen.pointXOf(visible.x),
            y = pad.screen.pointYOf(visible.y),
            width = visible.width / screen.scaleX,
            height = visible.height / screen.scaleY,
        )
        assertTrue(inPoints.height < 300f, "The design rectangle is a strip across the upright phone: $inPoints.")
        assertTrue(pad.layout.scale < 1f, "So the controls shrink to fit it.")
        assertInside(pad, inPoints)
    }

    @Test
    fun aTinyAreaShrinksTheControlsToTheSmallestScale() {
        val area = Rect(0f, 0f, 200f, 120f)
        val pad = shown(mapping(200, 120, area, density = 1f)).touchGamepad
        assertEquals(TouchGamepadLayout.MIN_SCALE, pad.layout.scale)
        assertEquals(32f, pad.layout.leftStick.baseRadius)
    }

    @Test
    fun aHitCircleIsNeverUnder44PointsAcross() {
        val pad = shown(mapping(200, 120, Rect(0f, 0f, 200f, 120f), density = 1f)).touchGamepad
        assertEquals(TouchGamepadLayout.MIN_SCALE, pad.layout.scale)
        for (i in full.buttons.indices) {
            assertTrue(pad.layout.buttonRadius[i] < 22f, "Button $i is drawn smaller: ${pad.layout.buttonRadius[i]}.")
            assertEquals(22f, pad.layout.buttonHitRadius[i], "Button $i keeps a 44 point target.")
        }
    }

    /** Presses [button] of [pad]'s declaration with a finger at ([x], [y]) in points and returns whether it went down. */
    private fun pressesAt(input: Input, button: GamepadButton, x: Float, y: Float): Boolean {
        val camera = Camera(viewportWidth = 100f, viewportHeight = 100f)
        input.beginFrame()
        input.handle(PlatformEvent.FingerDown(FingerId(1u), x = x, y = y))
        input.endFrame(camera)
        val isDown = input.gamepads.single().isDown(button)
        input.beginFrame()
        input.handle(PlatformEvent.FingerUp(FingerId(1u), x = x, y = y))
        input.endFrame(camera)
        return isDown
    }

    /** Asserts that [input]'s SOUTH presses inside its hit circle, measured in points along both axes, and not outside. */
    private fun assertHitCircleInPoints(input: Input) {
        val layout = input.touchGamepad.layout
        val x = layout.buttonX[0]
        val y = layout.buttonY[0]
        val hit = layout.buttonHitRadius[0]
        assertTrue(pressesAt(input, GamepadButton.SOUTH, x + hit - 1f, y), "Just inside across.")
        assertTrue(pressesAt(input, GamepadButton.SOUTH, x, y - hit + 1f), "Just inside down.")
        assertFalse(pressesAt(input, GamepadButton.SOUTH, x + hit + 1f, y), "Just outside across.")
        assertFalse(pressesAt(input, GamepadButton.SOUTH, x, y - hit - 1f), "Just outside down.")
    }

    @Test
    fun aStretchedDesignDrawsRoundControlsAndHitTestsInPoints() {
        val builtIn = BuiltInFont.over(Texture(BuiltInFont.ATLAS_WIDTH, BuiltInFont.ATLAS_HEIGHT))
        val art = TouchGamepadArt.of(Texture(2 * TouchGamepadArt.SIZE + 4, TouchGamepadArt.SIZE + 2))
        val screen = mapping(390, 844, portraitArea, DesignSize(320, 180, ScaleMode.STRETCH))
        assertTrue(screen.scaleX > 2f * screen.scaleY, "Stretched over an upright phone, a point is more design units across than down.")
        val spec = touchGamepadSpecOf {
            leftStick()
            button(GamepadButton.SOUTH, label = "A")
        }
        val input = shown(screen, spec)
        val canvas = Canvas(builtIn.whitePixel).apply { open() }
        assertTrue(TouchGamepadPainter(input.touchGamepad).draw(canvas, art, builtIn.font) > 0)
        val records = canvas.quads.records
        // The first quad is the left stick's base: as wide as it is tall once it is on the screen.
        val across = records[4] / screen.scaleX
        val down = records[5] / screen.scaleY
        assertTrue(abs(across - down) < 0.01f, "Base $across by $down points.")
        assertEquals(128f, records[4] / screen.scaleX, 0.01f)
        canvas.finish()
        assertHitCircleInPoints(input)
    }

    @Test
    fun anIntegerDesignKeepsTheControlsInTheShownPartAndHitTestsInPoints() {
        val area = Rect(0f, 0f, 844f, 390f)
        val screen = mapping(844, 390, area, DesignSize(320, 180, ScaleMode.INTEGER))
        val input = shown(screen)
        val layout = input.touchGamepad.layout
        val visible = screen.visibleArea
        // INTEGER shows whole multiples of the design, so the controls stay inside the part shown.
        val inPoints = Rect(
            x = screen.pointXOf(visible.x),
            y = screen.pointYOf(visible.y),
            width = visible.width / screen.scaleX,
            height = visible.height / screen.scaleY,
        )
        assertInside(input.touchGamepad, inPoints)
        assertEquals(TouchGamepadLayout.STICK_RADIUS * layout.scale, layout.leftStick.baseRadius, "Sized in points, not in design units.")
        for (i in full.buttons.indices) assertTrue(layout.buttonHitRadius[i] >= 22f)
        assertHitCircleInPoints(input)
    }

    @Test
    fun aTurnLaysTheControlsOutAgainAndReleasesThem() {
        val screen = mapping(390, 844, portraitArea)
        val input = shown(screen)
        val pad = input.touchGamepad
        val gamepad = input.gamepads.single()
        val south = 0
        input.beginFrame()
        input.handle(PlatformEvent.FingerDown(FingerId(1u), x = pad.layout.buttonX[south], y = pad.layout.buttonY[south]))
        input.endFrame(Camera(viewportWidth = 100f, viewportHeight = 100f))
        assertTrue(gamepad.isDown(GamepadButton.SOUTH))
        val upright = pad.layoutCount

        screen.update(pixelWidth = 844 * 3, pixelHeight = 390 * 3, pixelDensity = 3f, area = landscapeArea)
        input.beginFrame()
        input.endFrame(Camera(viewportWidth = 100f, viewportHeight = 100f))
        assertEquals(upright + 1, pad.layoutCount)
        assertFalse(pad.layout.isStacked)
        assertFalse(gamepad.isDown(GamepadButton.SOUTH), "A turn releases what the thumbs held.")
        assertTrue(gamepad.isJustReleased(GamepadButton.SOUTH))
        assertSame(gamepad, input.gamepads.single())
        assertInside(pad, landscapeArea)

        // The same area again, as a refit of the same size gives, lays nothing out.
        screen.refit(pixelWidth = 844 * 3, pixelHeight = 390 * 3)
        input.beginFrame()
        input.endFrame(Camera(viewportWidth = 100f, viewportHeight = 100f))
        assertEquals(upright + 1, pad.layoutCount)
    }

    @Test
    fun drawingAShownPadQueuesItsShapesAndLabelsUnderTheOverlay() {
        val builtIn = BuiltInFont.over(Texture(BuiltInFont.ATLAS_WIDTH, BuiltInFont.ATLAS_HEIGHT))
        val art = TouchGamepadArt.of(Texture(2 * TouchGamepadArt.SIZE + 4, TouchGamepadArt.SIZE + 2))
        val spec = touchGamepadSpecOf {
            leftStick()
            button(GamepadButton.SOUTH, label = "JUMP")
            button(GamepadButton.START)
        }
        val pad = shown(mapping(844, 390, landscapeArea), spec).touchGamepad
        val canvas = Canvas(builtIn.whitePixel).apply { open() }
        val quads = TouchGamepadPainter(pad).draw(canvas, art, builtIn.font)
        // Base, ring and knob; fill and ring of each button; four glyphs and the two bars of the pause sign.
        assertEquals(3 + 2 + 2 + 4 + 2, quads)
        for (i in 0 until quads) assertTrue(canvas.quads.layers[i] < Int.MAX_VALUE, "Quad $i is under the overlay's layer.")
        assertEquals(0, TouchGamepadPainter(Input().touchGamepad).draw(canvas, art, builtIn.font), "A hidden pad draws nothing.")
    }

    @Test
    fun drawingAShownPadAllocatesNothingOnceTheBuffersHaveGrown() {
        val builtIn = BuiltInFont.over(Texture(BuiltInFont.ATLAS_WIDTH, BuiltInFont.ATLAS_HEIGHT))
        val art = TouchGamepadArt.of(Texture(2 * TouchGamepadArt.SIZE + 4, TouchGamepadArt.SIZE + 2))
        for (screen in listOf(mapping(844, 390, landscapeArea), mapping(844, 390, landscapeArea, DesignSize(320, 180, ScaleMode.FIT)))) {
            val input = shown(screen)
            val layout = input.touchGamepad.layout
            // A held stick and a held button, so their drawing in both states runs.
            input.beginFrame()
            input.handle(PlatformEvent.FingerDown(FingerId(1u), x = layout.leftStick.homeX, y = layout.leftStick.homeY))
            input.handle(PlatformEvent.FingerDown(FingerId(2u), x = layout.buttonX[0], y = layout.buttonY[0]))
            input.endFrame(Camera(viewportWidth = 100f, viewportHeight = 100f))
            val painter = TouchGamepadPainter(input.touchGamepad)
            val canvas = Canvas(builtIn.whitePixel)
            val frames = 2_000
            var quads = 0
            fun drawFrames() {
                repeat(frames) {
                    canvas.open()
                    quads += painter.draw(canvas, art, builtIn.font)
                    canvas.finish()
                }
            }
            drawFrames()
            // The collector's own bookkeeping shows up in every measurement, an empty block's too.
            val floor = allocationsOf { }
            val count = allocationsOf { drawFrames() } - floor
            assertEquals(0L, count, "$frames frames of the pad over $screen made $count objects.")
            assertTrue(quads > 0)
        }
    }

    @OptIn(NativeRuntimeApi::class, ExperimentalStdlibApi::class)
    private fun allocationsOf(block: () -> Unit): Long {
        val interval = GC.regularGCInterval
        val target = GC.targetHeapBytes
        val autotune = GC.autotune
        GC.autotune = false
        GC.regularGCInterval = 24.hours
        GC.targetHeapBytes = 1L shl 34
        try {
            GC.collect()
            val before = checkNotNull(GC.lastGCInfo)
            val keptBefore = before.sweepStatistics.values.sumOf { it.keptCount }
            block()
            GC.collect()
            val after = checkNotNull(GC.lastGCInfo)
            assertTrue(after.epoch == before.epoch + 1, "A collection ran while the block did, so it allocated.")
            val swept = after.sweepStatistics.values.sumOf { it.sweptCount }
            val keptAfter = after.sweepStatistics.values.sumOf { it.keptCount }
            return swept + (keptAfter - keptBefore)
        } finally {
            GC.regularGCInterval = interval
            GC.targetHeapBytes = target
            GC.autotune = autotune
        }
    }

    @Test
    fun theArtIsADiscAndARing() {
        val image = TouchGamepadArt.image()
        val size = TouchGamepadArt.SIZE
        assertEquals(2 * size + 4, image.width)
        assertEquals(1f, image[size / 2 + 1, size / 2 + 1].alpha, "The disc is full in the middle.")
        val ringCenter = size + 2 + size / 2 + 1
        assertEquals(0f, image[ringCenter, size / 2 + 1].alpha, "The ring is empty in the middle.")
        assertEquals(1f, image[ringCenter, 4].alpha, "And full near its edge.")
        assertEquals(0f, image[0, 0].alpha)
    }
}
