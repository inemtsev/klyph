package klyph.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class MainRunnerTest {
    /** What a [MainRunner] made by [runner] did, in order. */
    private val log = mutableListOf<String>()
    private val reported = mutableListOf<Throwable>()

    /**
     * Returns a runner whose entry point calls the main function at once, as SDL does after the
     * app has launched, and whose exit only writes to [log], so the test goes on after it.
     */
    private fun runner(entersSdlMain: Boolean): MainRunner = MainRunner(
        entersSdlMain = entersSdlMain,
        enter = { main ->
            log += "enter"
            log += "main returned ${main()}"
        },
        exit = { status -> log += "exit $status" },
        report = { exception ->
            log += "report"
            reported += exception
        },
        print = { line -> log += "print $line" },
        exitNow = { status -> log += "exit now $status" },
    )

    @Test
    fun desktopCallsTheBodyAndReturns() {
        runner(entersSdlMain = false).run { log += "body" }
        assertEquals(listOf("body"), log)
    }

    @Test
    fun desktopLetsAnExceptionPropagate() {
        val failure = IllegalStateException("Autopilot scored nothing.")
        val thrown = assertFailsWith<IllegalStateException> { runner(entersSdlMain = false).run { throw failure } }
        assertSame(failure, thrown)
        assertTrue(log.isEmpty())
        assertTrue(reported.isEmpty())
    }

    @Test
    fun sdlMainExitsWithSuccessAfterTheBody() {
        runner(entersSdlMain = true).run { log += "body" }
        assertEquals(listOf("enter", "body", "exit 0", "main returned 0"), log)
        assertTrue(reported.isEmpty())
    }

    @Test
    fun sdlMainReportsAnExceptionAndExitsWithFailure() {
        val failure = IllegalStateException("Autopilot scored nothing.")
        runner(entersSdlMain = true).run {
            log += "body"
            throw failure
        }
        assertEquals(listOf("enter", "body", "report", "exit 1", "main returned 1"), log)
        assertSame(failure, reported.single())
    }

    @Test
    fun nestedRunCallsItsBodyDirectly() {
        val runner = runner(entersSdlMain = true)
        runner.run {
            log += "outer"
            runner.run { log += "inner" }
            log += "outer again"
        }
        assertEquals(listOf("enter", "outer", "inner", "outer again", "exit 0", "main returned 0"), log)
    }

    @Test
    fun exceptionFromANestedRunEndsTheOuterOne() {
        val runner = runner(entersSdlMain = true)
        runner.run {
            runner.run { throw IllegalStateException("Inner failure.") }
        }
        assertEquals(listOf("enter", "report", "exit 1", "main returned 1"), log)
        assertEquals("Inner failure.", reported.single().message)
    }

    @Test
    fun runAfterOneThatEndedEntersSdlMainAgain() {
        // With a real exit there is no second run; this pins that the nesting flag is cleared.
        val runner = runner(entersSdlMain = true)
        runner.run { throw IllegalStateException("First failure.") }
        log.clear()
        runner.run { log += "body" }
        assertEquals(listOf("enter", "body", "exit 0", "main returned 0"), log)
    }

    @Test
    fun terminationInsideSdlMainPrintsTheLineAndExitsAtOnceWithStatusTwo() {
        val runner = runner(entersSdlMain = true)
        runner.run {
            log += "body"
            runner.exitTerminated()
            // The real exit never returns; the fake does, so the body goes on to its end here.
            log += "body went on"
        }
        assertEquals(
            listOf("enter", "body", "print $TERMINATED_LINE", "exit now 2", "body went on", "exit 0", "main returned 0"),
            log,
        )
        assertEquals("klyph: iOS ended the app before it ended by itself, so no SHUTDOWN system ran.", TERMINATED_LINE)
    }

    @Test
    fun terminationOnADesktopOrOutsideABodyDoesNothing() {
        val desktop = runner(entersSdlMain = false)
        desktop.run { desktop.exitTerminated() }
        desktop.exitTerminated()
        val app = runner(entersSdlMain = true)
        app.exitTerminated()
        app.run { log += "body" }
        log.clear()
        app.exitTerminated()
        assertTrue(log.isEmpty(), "$log")
    }
}
