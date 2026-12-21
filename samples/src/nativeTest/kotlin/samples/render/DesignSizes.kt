package samples.render

import klyph.render.DesignSize
import klyph.render.ScaleMode
import klyph.render.visibleAreaOf
import samples.Sample
import samples.assertPrints
import kotlin.test.assertTrue

class DesignSizes {
    @Sample
    fun expand() {
        val design = DesignSize(640, 360)
        assertPrints(design, "DesignSize(width=640, height=360, scaleMode=EXPAND)")

        // A 16:9 screen shows the design size and nothing more.
        assertPrints(design.visibleAreaOf(1920, 1080), "Rect(x=0.0, y=0.0, width=640.0, height=360.0)")
        // A 4:3 tablet is relatively taller, so it shows 60 more units above and below.
        assertPrints(design.visibleAreaOf(2048, 1536), "Rect(x=0.0, y=-60.0, width=640.0, height=480.0)")
        // A 19.5:9 phone is relatively wider, so it shows 70 more units left and right.
        assertPrints(design.visibleAreaOf(2340, 1080), "Rect(x=-70.0, y=0.0, width=780.0, height=360.0)")
    }

    @Sample
    fun modes() {
        // A 320 by 180 design in a 16:10 window of 1440 by 900 pixels.
        fun visibleIn(mode: ScaleMode) = DesignSize(320, 180, mode).visibleAreaOf(1440, 900)

        // EXPAND shows 10 more units above and below the design rectangle.
        assertPrints(visibleIn(ScaleMode.EXPAND), "Rect(x=0.0, y=-10.0, width=320.0, height=200.0)")
        // FIT and INTEGER show the design rectangle with black bars around it.
        assertPrints(visibleIn(ScaleMode.FIT), "Rect(x=0.0, y=0.0, width=320.0, height=180.0)")
        assertPrints(visibleIn(ScaleMode.INTEGER), "Rect(x=0.0, y=0.0, width=320.0, height=180.0)")
        // STRETCH spreads the design rectangle over the whole window, taller than drawn.
        assertPrints(visibleIn(ScaleMode.STRETCH), "Rect(x=0.0, y=0.0, width=320.0, height=180.0)")
    }

    @Sample
    fun visibleAreaOf() {
        val design = DesignSize(320, 180)

        // A layout test: the design rectangle is inside the visible area in every window shape.
        // Each is a whole window, with no safe-area insets, as on a desktop.
        for ((width, height) in listOf(1920 to 1080, 1024 to 768, 2532 to 1170, 640 to 640)) {
            val area = design.visibleAreaOf(width, height)
            assertTrue(area.x <= 0f && area.y <= 0f && area.x + area.width >= 320f && area.y + area.height >= 180f)
        }
        // A square window shows 70 more units above and below a 16:9 design.
        assertPrints(design.visibleAreaOf(640, 640), "Rect(x=0.0, y=-70.0, width=320.0, height=320.0)")
    }
}
