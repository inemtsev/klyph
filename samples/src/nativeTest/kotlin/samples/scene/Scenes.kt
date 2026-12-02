package samples.scene

import klyph.app.Phase
import klyph.scene.buildScene
import klyph.scene.elapsedSeconds
import samples.Sample
import samples.assertPrints
import kotlin.time.Duration.Companion.seconds

class Lives(var count: Int) {
    override fun toString(): String = "Lives($count)"
}

class Scenes {
    @Sample
    fun buildScene() {
        val gameOver = buildScene("gameOver") {}
        val play = buildScene("play") {
            onEnter { app -> app.resources.insert(Lives(3)) }
            onExit { app -> app.resources.remove<Lives>() }
            addSystem(Phase.UPDATE) { app ->
                if (app.resources.get<Lives>().count == 0) app.scenes.replace(gameOver)
            }
            // A second action runs after the first, so it finds the lives already there.
            onEnter { app -> println("Starting with ${app.resources.get<Lives>()}") }
        }
        assertPrints(play.name, "play")
        assertPrints(play, "Scene(name=play, systems=1)")
        assertPrints(gameOver, "Scene(name=gameOver, systems=0)")
    }

    @Sample
    fun onPrepare() {
        val play = buildScene("play") {
            // Written first, but it runs after every onPrepare action, so the lives are there.
            onEnter { app -> println("Starting with ${app.resources.get<Lives>()}") }
            onPrepare { app -> app.resources.insert(Lives(3)) }
        }
        assertPrints(play, "Scene(name=play, systems=0)")
    }

    @Sample
    fun elapsed() {
        val gameOver = buildScene("gameOver") {}
        val play = buildScene("play") {
            addSystem(Phase.UPDATE) { app ->
                // The round ends after one minute of play. The clock stands still while a pause scene is on top.
                if (app.scenes.current.elapsed >= 60.seconds) app.scenes.replace(gameOver)
            }
        }
        // The engine runs the clock while the scene is on top of the stack, so a new scene reads zero.
        assertPrints(play.elapsed, "0s")
        assertPrints(play.elapsedSeconds, "0.0")
    }

    @Sample
    fun current() {
        val ready = buildScene("ready") {
            addSystem(Phase.UPDATE) { app ->
                // A scene's systems run only while it is on top, so current is the scene they belong to.
                if (app.scenes.current.elapsed >= 3.seconds) app.scenes.pop()
            }
        }
        assertPrints(ready, "Scene(name=ready, systems=1)")
    }
}
