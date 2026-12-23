package klyph.sandbox

import klyph.app.App
import klyph.app.Phase
import klyph.event.MemoryWarningReceived

/**
 * Adds the phone check of the lifecycle: a line when `app.isActive` changes, one when the save
 * actions run and one for a memory warning, and a suspend action that writes `suspended.txt` with
 * the frame count when the app left.
 */
internal fun App.addLifecycleChecks() {
    var wasActive = true
    addSystem(Phase.INPUT) { app ->
        if (app.isActive != wasActive) {
            wasActive = app.isActive
            println("Active ${app.isActive} at frame ${app.time.frameCount + 1}.")
        }
        if (app.events.any<MemoryWarningReceived>()) println("Memory warning at frame ${app.time.frameCount + 1}.")
    }
    onSave { app -> println("Save actions ran after ${app.time.frameCount} frames, active ${app.isActive}.") }
    onSuspend { app ->
        app.storage.writeText("suspended.txt", "${app.time.frameCount}\n")
        println("Suspended after ${app.time.frameCount} frames, wrote suspended.txt to ${app.storage}.")
    }
}
