package klyph.app

import klyph.entity.Commands

/**
 * Actions run together, in the order they were added, with [commands] applied after each one, as
 * `App.onSuspend` runs its actions.
 *
 * [runAll] runs only the actions added before it was called: one an action adds waits for the next
 * call. An action that throws stops the run, and the actions after it do not run.
 */
internal class ActionList<T>(private val commands: Commands) {
    private val actions = ArrayList<(T) -> Unit>()

    /** Number of actions added so far. */
    val size: Int
        get() = actions.size

    /** Adds [action] after the ones added before it. */
    fun add(action: (T) -> Unit) {
        actions += action
    }

    /** Runs every action added so far on [target], in order, applying [commands] after each one. */
    fun runAll(target: T) {
        val count = actions.size
        for (i in 0 until count) {
            actions[i](target)
            if (!commands.isEmpty()) commands.apply()
        }
    }

    override fun toString(): String = "ActionList(size=${actions.size})"
}
