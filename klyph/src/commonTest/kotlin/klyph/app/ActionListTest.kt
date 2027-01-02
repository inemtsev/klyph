package klyph.app

import klyph.entity.Commands
import klyph.entity.World
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The list `App.onSuspend` keeps its actions in, run with a world's commands and no window. */
class ActionListTest {
    private val world = World()
    private val commands = Commands(world)
    private val actions = ActionList<MutableList<String>>(commands)
    private val log = mutableListOf<String>()

    @Test
    fun actionsRunInTheOrderAdded() {
        actions.add { it += "first" }
        actions.add { it += "second" }
        actions.add { it += "third" }
        actions.runAll(log)
        assertEquals(listOf("first", "second", "third"), log)
    }

    @Test
    fun commandsApplyAfterEachAction() {
        actions.add { commands.spawn {} }
        // The entity the first action queued is in the world when the second one runs.
        actions.add { it += "entities=${world.entityCount}" }
        actions.runAll(log)
        assertEquals(listOf("entities=1"), log)
    }

    @Test
    fun anActionAddedDuringARunWaitsForTheNextOne() {
        actions.add { list ->
            list += "saver"
            if (actions.size == 1) actions.add { it += "late" }
        }
        actions.runAll(log)
        assertEquals(listOf("saver"), log)
        actions.runAll(log)
        assertEquals(listOf("saver", "saver", "late"), log)
    }

    @Test
    fun aThrowingActionStopsTheRun() {
        val failure = IllegalStateException("The save folder is full.")
        actions.add { it += "first" }
        actions.add { throw failure }
        actions.add { it += "third" }
        assertEquals(failure, assertFailsWith<IllegalStateException> { actions.runAll(log) })
        assertEquals(listOf("first"), log)
    }
}
