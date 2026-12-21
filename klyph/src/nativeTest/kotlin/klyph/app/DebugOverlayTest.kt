package klyph.app

import klyph.platform.Color
import klyph.render.Canvas
import klyph.render.DesignSize
import klyph.render.DrawSpace
import klyph.render.ScaleMode
import klyph.render.ScreenMapping
import klyph.math.Rect
import klyph.render.update
import klyph.render.SPRITE_RECORD_FLOATS
import klyph.render.Texture
import klyph.text.BuiltInFont
import kotlin.math.abs
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

class DebugOverlayTest {
    private val builtIn = BuiltInFont.over(Texture(BuiltInFont.ATLAS_WIDTH, BuiltInFont.ATLAS_HEIGHT))
    private val font = builtIn.font

    /** Returns stats as if the loop had published one frame with these timings and counts. */
    private fun publishedStats(): FrameStats {
        val stats = FrameStats()
        stats.add(Phase.FIXED_UPDATE.ordinal, 1_250_000)
        stats.add(Phase.UPDATE.ordinal, 300_000)
        stats.add(Phase.LATE_UPDATE.ordinal, 6_000)
        stats.add(Phase.RENDER.ordinal, 2_004_999)
        stats.add(FrameStats.PROPAGATION, 50_000)
        stats.add(FrameStats.EXTRACTION, 400_000)
        stats.add(FrameStats.RECORDING, 123_456)
        stats.entityCount = 1234
        stats.publish(totalNanos = 16_000_000, fixedStepCount = 2, spriteCount = 100_000, drawCallCount = 3, collisionPairCount = 0, particleCount = 0)
        return stats
    }

    @Test
    fun writesAlignedLinesFromStats() {
        val overlay = DebugOverlay()
        overlay.record(10.milliseconds)
        overlay.record(30.milliseconds)
        overlay.writeText(publishedStats(), voices = 5)
        assertEquals(
            """
            fps          50.0
            frame       20.00 ms
            frame max   30.00 ms
            fixed        1.25 ms
            update       0.30 ms
            late         0.01 ms
            render       2.00 ms
            propagate    0.05 ms
            extract      0.40 ms
            record       0.12 ms
            gpu wait     0.00 ms
            """.trimIndent(),
            overlay.timings.toString(),
        )
        assertEquals(
            """
            entities     1234
            sprites    100000
            draws           3
            voices          5
            steps           2
            """.trimIndent(),
            overlay.counts.toString(),
        )
    }

    @Test
    fun showsZeroFramesPerSecondBeforeTheFirstFrame() {
        val overlay = DebugOverlay()
        overlay.writeText(FrameStats(), voices = 0)
        assertTrue(overlay.timings.startsWith("fps           0.0\nframe        0.00 ms\n"), overlay.timings.toString())
    }

    @Test
    fun drawQueuesPanelTextBarsAndLine() {
        val overlay = DebugOverlay()
        repeat(70) { overlay.record(if (it % 2 == 0) 10.milliseconds else 20.milliseconds) }
        val canvas = Canvas(builtIn.whitePixel)
        canvas.open()
        val queued = overlay.draw(canvas, font, publishedStats(), fixedDelta = 16.milliseconds, voices = 5)

        // The space glyph draws nothing, so every other character of both columns is one quad.
        val glyphs = (overlay.timings.toString() + overlay.counts).count { it != ' ' && it != '\n' }
        assertEquals(1 + glyphs + DebugOverlay.FRAME_COUNT + 1, queued)
        assertEquals(queued, canvas.quadCount)
        for (i in 0 until canvas.quadCount) {
            assertEquals(DebugOverlay.LAYER, canvas.quads.layers[i])
            assertEquals(DrawSpace.SCREEN, canvas.quads.spaces[i])
        }
        // The panel comes first, translucent, its top-left corner 8 points from the window's.
        assertEquals(channelsOf(DebugOverlay.PANEL_COLOR), colorOf(canvas, 0))
        assertTrue(DebugOverlay.PANEL_COLOR.alpha < 1f)
        val panelLeft = recordOf(canvas, 0, 0) - 0.5f * recordOf(canvas, 0, 4)
        val panelTop = recordOf(canvas, 0, 1) - 0.5f * recordOf(canvas, 0, 5)
        assertEquals(8f, panelLeft)
        assertEquals(8f, panelTop)
        // Bars alternate: 10 ms is under the 16 ms step, 20 ms over it and red. The newest is last.
        val firstBar = 1 + glyphs
        val lastBar = firstBar + DebugOverlay.FRAME_COUNT - 1
        assertEquals(channelsOf(DebugOverlay.BAR_COLOR), colorOf(canvas, firstBar))
        assertEquals(channelsOf(DebugOverlay.SLOW_BAR_COLOR), colorOf(canvas, lastBar))
        assertEquals(DebugOverlay.barHeight(20_000_000), recordOf(canvas, lastBar, 5))
        assertEquals(3f, recordOf(canvas, lastBar, 4))
        // The line at the fixed step spans the graph, one point high.
        val line = canvas.quadCount - 1
        assertEquals(channelsOf(DebugOverlay.LINE_COLOR), colorOf(canvas, line))
        assertEquals(180f, recordOf(canvas, line, 4))
        assertEquals(1f, recordOf(canvas, line, 5))
    }

    @Test
    fun drawKeepsPointsAtTheVisibleCornerWithADesignSize() {
        // A 320 by 180 design in FIT, in 640 by 400 points: 2 points per unit, the design rectangle 20 points down.
        val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.FIT))
        screen.update(pixelWidth = 1280, pixelHeight = 800, pixelDensity = 2f)
        val plain = Canvas(builtIn.whitePixel).apply { open() }
        val mapped = Canvas(builtIn.whitePixel).apply { open() }
        val stats = publishedStats()
        DebugOverlay().draw(plain, font, stats, fixedDelta = 16.milliseconds, voices = 0)
        DebugOverlay(screen).draw(mapped, font, stats, fixedDelta = 16.milliseconds, voices = 0)
        assertEquals(plain.quadCount, mapped.quadCount)
        for (i in 0 until plain.quadCount) {
            // Half a design unit per point, from the visible area's corner, design (0, 0).
            assertEquals(recordOf(plain, i, 0) * 0.5f, recordOf(mapped, i, 0))
            assertEquals(recordOf(plain, i, 1) * 0.5f, recordOf(mapped, i, 1))
            assertEquals(recordOf(plain, i, 4) * 0.5f, recordOf(mapped, i, 4))
            assertEquals(recordOf(plain, i, 5) * 0.5f, recordOf(mapped, i, 5))
            assertEquals(recordOf(plain, i, 6), recordOf(mapped, i, 6), "The origin stays.")
        }
    }

    @Test
    fun drawStaysInsideTheSafeAreaAndOutOfTheBarsWithADesignSize() {
        val stats = publishedStats()
        // EXPAND on the phone, 844 by 390 points with 59 kept clear on the left: the panel starts 8 points inside the safe area.
        val expand = ScreenMapping(DesignSize(640, 360))
        expand.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = Rect(59f, 0f, 726f, 369f))
        val wide = Canvas(builtIn.whitePixel).apply { open() }
        DebugOverlay(expand).draw(wide, font, stats, fixedDelta = 16.milliseconds, voices = 0, left = 59f, top = 0f)
        val panelLeft = recordOf(wide, 0, 0) - 0.5f * recordOf(wide, 0, 4)
        val panelTop = recordOf(wide, 0, 1) - 0.5f * recordOf(wide, 0, 5)
        assertTrue(abs(expand.xOf(67f) - panelLeft) < 0.001f, "Panel left $panelLeft.")
        assertTrue(abs(expand.yOf(8f) - panelTop) < 0.001f, "Panel top $panelTop.")
        // FIT with bars wider than the inset: the panel starts 8 points inside the bar's edge instead.
        val fit = ScreenMapping(DesignSize(320, 180, ScaleMode.FIT))
        fit.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = Rect(59f, 0f, 726f, 369f))
        val barred = Canvas(builtIn.whitePixel).apply { open() }
        DebugOverlay(fit).draw(barred, font, stats, fixedDelta = 16.milliseconds, voices = 0, left = 59f, top = 0f)
        val fitLeft = recordOf(barred, 0, 0) - 0.5f * recordOf(barred, 0, 4)
        val fitTop = recordOf(barred, 0, 1) - 0.5f * recordOf(barred, 0, 5)
        assertTrue(abs(fitLeft - 8f * fit.scaleX) < 0.01f, "Panel left $fitLeft, 8 points from the design rectangle's left edge.")
        assertTrue(abs(fitTop - 8f * fit.scaleY) < 0.01f, "Panel top $fitTop.")
    }

    @Test
    fun drawStacksTheColumnsInANarrowSafeArea() {
        val stats = publishedStats()
        val glyphs = { overlay: DebugOverlay -> overlay.timings.count { it != ' ' && it != '\n' } }
        // A wide safe area, with room for both columns, is drawn as with no width given.
        val unbounded = DebugOverlay()
        val open = Canvas(builtIn.whitePixel).apply { open() }
        unbounded.draw(open, font, stats, fixedDelta = 16.milliseconds, voices = 0)
        val wide = Canvas(builtIn.whitePixel).apply { open() }
        DebugOverlay().draw(wide, font, stats, fixedDelta = 16.milliseconds, voices = 0, width = 1280f)
        assertEquals(open.quadCount, wide.quadCount)
        for (i in 0 until open.quadCount * SPRITE_RECORD_FLOATS) assertEquals(open.quads.records[i], wide.quads.records[i])

        // An iPhone held upright: 402 points wide, too narrow for 608 points of columns.
        val overlay = DebugOverlay()
        val narrow = Canvas(builtIn.whitePixel).apply { open() }
        overlay.draw(narrow, font, stats, fixedDelta = 16.milliseconds, voices = 0, left = 0f, top = 62f, width = 402f)
        assertEquals(open.quadCount, narrow.quadCount)
        val panelLeft = recordOf(narrow, 0, 0) - 0.5f * recordOf(narrow, 0, 4)
        val panelRight = recordOf(narrow, 0, 0) + 0.5f * recordOf(narrow, 0, 4)
        assertEquals(8f, panelLeft)
        assertTrue(panelRight <= 402f - 8f, "Panel right $panelRight.")
        // The bars and the line stay inside the panel, and the counts start at the timings' left edge, below them.
        val panelBottom = recordOf(narrow, 0, 1) + 0.5f * recordOf(narrow, 0, 5)
        val allGlyphs = (overlay.timings.toString() + overlay.counts).count { it != ' ' && it != '\n' }
        for (i in 1 + allGlyphs until narrow.quadCount) {
            val right = recordOf(narrow, i, 0) + 0.5f * recordOf(narrow, i, 4)
            val bottom = recordOf(narrow, i, 1) + 0.5f * recordOf(narrow, i, 5)
            assertTrue(right <= panelRight && bottom <= panelBottom, "Quad $i ends at ($right, $bottom).")
        }
        val firstTiming = 1
        val firstCount = 1 + glyphs(overlay)
        val lineHeight = font.lineHeight * DebugOverlay.TEXT_SCALE
        assertEquals(recordOf(narrow, firstTiming, 0), recordOf(narrow, firstCount, 0), "The 'e' of entities sits under the 'f' of fps.")
        assertEquals(recordOf(narrow, firstTiming, 1) + 11 * lineHeight, recordOf(narrow, firstCount, 1))
        // The graph moves down by the five rows of counts.
        val line = narrow.quadCount - 1
        assertEquals(recordOf(open, line, 1) + 62f + 5 * lineHeight, recordOf(narrow, line, 1))
    }

    @Test
    fun drawStacksTheColumnsWhereTheVisibleAreaIsNarrowWithADesignSize() {
        // A 180 by 320 FIT design on the upright phone: 402 by 874 points, the design rectangle 402 points wide.
        val screen = ScreenMapping(DesignSize(180, 320, ScaleMode.FIT))
        screen.update(pixelWidth = 1206, pixelHeight = 2622, pixelDensity = 3f, area = Rect(0f, 62f, 402f, 778f))
        val canvas = Canvas(builtIn.whitePixel).apply { open() }
        val overlay = DebugOverlay(screen)
        overlay.draw(canvas, font, publishedStats(), fixedDelta = 16.milliseconds, voices = 0, left = 0f, top = 62f, width = 402f)
        val panelRight = recordOf(canvas, 0, 0) + 0.5f * recordOf(canvas, 0, 4)
        val visible = screen.visibleArea
        assertTrue(panelRight <= visible.x + visible.width, "Panel right $panelRight inside $visible.")
    }

    @Test
    fun drawStaysInsideTheSafeAreaUnderStretch() {
        // STRETCH on the landscape phone: 59 points kept clear left and right, 21 at the bottom.
        val screen = ScreenMapping(DesignSize(640, 360, ScaleMode.STRETCH))
        screen.update(pixelWidth = 2532, pixelHeight = 1170, pixelDensity = 3f, area = Rect(59f, 0f, 726f, 369f))
        val canvas = Canvas(builtIn.whitePixel).apply { open() }
        val overlay = DebugOverlay(screen)
        overlay.draw(canvas, font, publishedStats(), fixedDelta = 16.milliseconds, voices = 0, left = 59f, top = 0f, width = 726f)
        val panelLeft = recordOf(canvas, 0, 0) - 0.5f * recordOf(canvas, 0, 4)
        val panelTop = recordOf(canvas, 0, 1) - 0.5f * recordOf(canvas, 0, 5)
        val panelWidth = recordOf(canvas, 0, 4)
        // 8 points in from the safe area's corner, which is the design rectangle's, keeping its size in points.
        assertTrue(abs(panelLeft - 8f * screen.scaleX) < 0.01f, "Panel left $panelLeft.")
        assertTrue(abs(panelTop - 8f * screen.scaleY) < 0.01f, "Panel top $panelTop.")
        assertTrue(abs(panelWidth - 624f * screen.scaleX) < 0.01f, "Panel width $panelWidth, side by side.")
        assertTrue(screen.scaleX != screen.scaleY, "STRETCH scales the axes apart here.")
    }

    /**
     * Drawing the overlay, with and without a design size, makes no object once its buffers have
     * grown. The count is the garbage collector's, as in klyph-physics' `AllocationTest`; the
     * drawing needs no window, only the quads it queues.
     */
    @Test
    fun drawAllocatesNothingOnceTheBuffersHaveGrown() {
        val screen = ScreenMapping(DesignSize(320, 180, ScaleMode.FIT))
        screen.update(pixelWidth = 1280, pixelHeight = 800, pixelDensity = 2f)
        val stats = publishedStats()
        val canvas = Canvas(builtIn.whitePixel)
        val frames = 2_000
        for (overlay in listOf(DebugOverlay(), DebugOverlay(screen))) {
            overlay.record(10.milliseconds)
            fun drawFrames() {
                repeat(frames) {
                    canvas.open()
                    overlay.draw(canvas, font, stats, fixedDelta = 16.milliseconds, voices = 3, left = 4f, top = 2f, width = 500f)
                    canvas.finish()
                }
            }
            drawFrames()
            val count = allocationsOf { drawFrames() }
            assertTrue(count < frames / 10, "$frames frames of $overlay made $count objects.")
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
    fun drawShowsOnlyRecordedFramesAlignedRight() {
        val overlay = DebugOverlay()
        overlay.record(5.milliseconds)
        overlay.record(6.milliseconds)
        val canvas = Canvas(builtIn.whitePixel)
        canvas.open()
        val queued = overlay.draw(canvas, font, FrameStats(), fixedDelta = 16.milliseconds, voices = 0)
        val glyphs = (overlay.timings.toString() + overlay.counts).count { it != ' ' && it != '\n' }
        assertEquals(1 + glyphs + 2 + 1, queued)
        // The newest bar ends where the line does: at the graph's right edge.
        val newest = 1 + glyphs + 1
        val line = queued - 1
        val newestRight = recordOf(canvas, newest, 0) + 0.5f * recordOf(canvas, newest, 4)
        val lineRight = recordOf(canvas, line, 0) + 0.5f * recordOf(canvas, line, 4)
        assertEquals(lineRight, newestRight)
    }

    @Test
    fun drawStartsAtTheSafeAreaCorner() {
        val overlay = DebugOverlay()
        overlay.record(10.milliseconds)
        val atCorner = Canvas(builtIn.whitePixel)
        atCorner.open()
        val queued = overlay.draw(atCorner, font, FrameStats(), fixedDelta = 16.milliseconds, voices = 0)
        // A phone in landscape with the camera on the left: the safe area starts 59 points in.
        val inset = Canvas(builtIn.whitePixel)
        inset.open()
        assertEquals(queued, overlay.draw(inset, font, FrameStats(), fixedDelta = 16.milliseconds, voices = 0, left = 59f, top = 20f))
        val panelLeft = recordOf(inset, 0, 0) - 0.5f * recordOf(inset, 0, 4)
        val panelTop = recordOf(inset, 0, 1) - 0.5f * recordOf(inset, 0, 5)
        assertEquals(67f, panelLeft)
        assertEquals(28f, panelTop)
        // Every quad, text, bars and line, moves by the same amount and keeps its size.
        for (i in 0 until queued) {
            assertEquals(recordOf(atCorner, i, 0) + 59f, recordOf(inset, i, 0), "Quad $i moved the wrong way along x.")
            assertEquals(recordOf(atCorner, i, 1) + 20f, recordOf(inset, i, 1), "Quad $i moved the wrong way along y.")
            assertEquals(recordOf(atCorner, i, 4), recordOf(inset, i, 4))
            assertEquals(recordOf(atCorner, i, 5), recordOf(inset, i, 5))
        }
    }

    @Test
    fun drawNeedsAnOpenList() {
        val canvas = Canvas(builtIn.whitePixel)
        assertFailsWith<IllegalStateException> { DebugOverlay().draw(canvas, font, FrameStats(), 16.milliseconds, voices = 0) }
    }

    @Test
    fun barHeightScalesAndClamps() {
        assertTrue(abs(DebugOverlay.barHeight(16_700_000) - 32f) < 1e-3f)
        assertEquals(64f, DebugOverlay.barHeight(100_000_000))
        assertEquals(1f, DebugOverlay.barHeight(0))
    }

    @Test
    fun visibilityToggles() {
        val overlay = DebugOverlay()
        assertFalse(overlay.isVisible)
        assertEquals("DebugOverlay(isVisible=false)", overlay.toString())
        overlay.isVisible = !overlay.isVisible
        assertTrue(overlay.isVisible)
        assertEquals("DebugOverlay(isVisible=true)", overlay.toString())
        overlay.isVisible = !overlay.isVisible
        assertFalse(overlay.isVisible)
    }

    @Test
    fun frameTimesMeanAndMaxCoverTheLastFrames() {
        val times = FrameTimes(3)
        assertEquals(0.0, times.meanNanos())
        assertEquals(0L, times.maxNanos())
        times.add(10)
        times.add(40)
        assertEquals(2, times.count)
        assertEquals(25.0, times.meanNanos())
        assertEquals(40L, times.maxNanos())
        assertEquals(10L, times[0])
        assertEquals(40L, times[1])

        times.add(20)
        times.add(30)
        // 10 is overwritten; the oldest held is now 40.
        assertEquals(3, times.count)
        assertEquals(30.0, times.meanNanos())
        assertEquals(40L, times.maxNanos())
        assertEquals(listOf(40L, 20L, 30L), List(times.count) { times[it] })
        times.add(5)
        times.add(5)
        assertEquals(30L, times.maxNanos())
        assertFailsWith<IndexOutOfBoundsException> { times[3] }
        assertFailsWith<IllegalArgumentException> { FrameTimes(0) }
    }

    @Test
    fun overlayRecordsFrameTotals() {
        val overlay = DebugOverlay()
        repeat(DebugOverlay.FRAME_COUNT + 5) { overlay.record((it + 1).milliseconds) }
        assertEquals(DebugOverlay.FRAME_COUNT, overlay.frameTimes.count)
        assertEquals(6_000_000L, overlay.frameTimes[0])
        assertEquals(65_000_000L, overlay.frameTimes.maxNanos())
        overlay.record(1.nanoseconds)
        assertEquals(1L, overlay.frameTimes[DebugOverlay.FRAME_COUNT - 1])
    }

    @Test
    fun appendFixedRoundsAndPads() {
        fun format(value: Double, decimals: Int, width: Int = 0) = StringBuilder().appendFixed(value, decimals, width).toString()
        assertEquals("16.67", format(16.666, 2))
        assertEquals("  16.67", format(16.666, 2, width = 7))
        assertEquals("0.00", format(0.0, 2))
        assertEquals("0.05", format(0.05, 2))
        assertEquals("1.0", format(0.96, 1))
        assertEquals("1234", format(1234.4, 0))
        assertEquals("   1235", format(1234.5, 0, width = 7))
        assertEquals("-1.50", format(-1.5, 2))
        assertEquals("0.00", format(-0.001, 2))
        assertEquals("123456789", format(123456789.0, 0, width = 3))
        assertEquals("0.000000001", format(1e-9, 9))
        assertEquals("  NaN", format(Double.NaN, 2, width = 5))
        assertEquals("inf", format(Double.POSITIVE_INFINITY, 2))
        assertEquals("-inf", format(-1e30, 2))
        assertEquals("ab12.0", StringBuilder("ab").appendFixed(12.0, 1).toString())
        assertFailsWith<IllegalArgumentException> { format(1.0, 10) }
        assertFailsWith<IllegalArgumentException> { format(1.0, -1) }
    }

    private fun recordOf(canvas: Canvas, quad: Int, float: Int): Float = canvas.quads.records[quad * SPRITE_RECORD_FLOATS + float]

    /** Returns the tint of [quad] as red, green, blue and alpha. */
    private fun colorOf(canvas: Canvas, quad: Int): List<Float> = (12..15).map { recordOf(canvas, quad, it) }

    private fun channelsOf(color: Color): List<Float> = listOf(color.red, color.green, color.blue, color.alpha)
}
