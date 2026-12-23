package klyph.app

import klyph.platform.LifecycleSignal
import klyph.scene.SceneHarness
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Ends a run through [endRun] as `FrameLoop` does after its last frame, with the `App.onSave`
 * actions in an [ActionList], a real [SceneStack][klyph.scene.SceneStack] driven by
 * [SceneHarness] and SHUTDOWN systems, and no window.
 */
class RunEndTest {
    private val harness = SceneHarness()
    private val log = harness.log
    private val saveActions = ActionList<Unit>(harness.commands)
    private val lifecycle = AppLifecycle(
        save = { saveActions.runAll(Unit) },
        suspend = { log += "suspend" },
        audio = RecordingAudioSwitch(log),
    )

    init {
        harness.addSystem(Phase.SHUTDOWN) { log += "shutdown" }
        harness.stack.push(harness.scene("play"))
        harness.applyTransitions()
    }

    private fun end() {
        endRun(lifecycle, exitScenes = { harness.stack.exitEveryScene(harness) }, shutdown = { harness.run(Phase.SHUTDOWN) })
    }

    @Test
    fun theSaveActionsRunInOrderWhileTheScenesStillExistAndBeforeShutdown() {
        saveActions.add { log += "first save, top scene ${harness.stack.currentOrNull?.name}" }
        saveActions.add { harness.commands.spawn {} }
        // The entity the action before queued is in the world: commands apply after each action.
        saveActions.add { log += "third save, ${harness.world.entityCount} entity" }
        end()
        assertEquals(listOf("enter play", "first save, top scene play", "third save, 1 entity", "exit play", "shutdown"), log)
    }

    @Test
    fun aThrowingSaveActionSkipsTheActionsAfterItTheScenesExitsAndShutdown() {
        val failure = IllegalStateException("The save folder is full.")
        saveActions.add { log += "first save" }
        saveActions.add { throw failure }
        saveActions.add { log += "third save" }
        assertEquals(failure, assertFailsWith<IllegalStateException> { end() })
        assertEquals(listOf("enter play", "first save"), log)
    }

    @Test
    fun theEndAfterTheBackgroundRunsNoSecondSave() {
        saveActions.add { log += "save" }
        // A quit that arrives in the background ends the loop with no frame after the trip.
        lifecycle.handle(LifecycleSignal.WILL_ENTER_BACKGROUND)
        lifecycle.handle(LifecycleSignal.DID_ENTER_BACKGROUND)
        end()
        assertEquals(listOf("enter play", "save", "suspend", "pause", "exit play", "shutdown"), log)
    }
}
