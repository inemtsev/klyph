package samples.event

import klyph.event.Events
import klyph.event.WindowSafeAreaChanged
import klyph.math.Rect
import samples.Sample
import samples.assertPrints
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScoreChanged(val points: Int) {
    override fun toString(): String = "ScoreChanged($points)"
}

class EventBus {
    @Sample
    fun publish() {
        val events = Events()
        events.publish(ScoreChanged(10))
        events.publish(ScoreChanged(25))

        var total = 0
        events.forEach<ScoreChanged> { total += it.points }
        assertPrints(total, "35")
    }

    @Sample
    fun any() {
        val events = Events()
        assertFalse(events.any<ScoreChanged>())
        events.publish(ScoreChanged(10))
        assertTrue(events.any<ScoreChanged>())
    }

    @Sample
    fun windowSafeAreaChanged() {
        val events = Events()
        // The engine publishes this as an iPhone turns into landscape, the camera on the left.
        events.publish(WindowSafeAreaChanged(Rect(x = 59f, y = 0f, width = 734f, height = 372f)))

        // A HUD that keeps its corner 8 points inside the safe area moves with it.
        var scoreX = 8f
        events.forEach<WindowSafeAreaChanged> { scoreX = it.safeArea.x + 8f }
        assertPrints(scoreX, "67.0")
    }
}
