package app.chirl.sms

import app.chirl.sms.step as nextStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlannedTest {
    private val minute = 60_000L
    private val now = 1_000 * minute
    private val due = Planned("a", "1", "Hi", now, line = 3)

    private fun step(plan: Planned, at: Long = now, app: Boolean = true, lines: List<Int> = listOf(3)) =
        nextStep(plan, at, app, lines)

    @Test fun waitsForItsTime() = assertNull(step(due, now - 1))

    @Test
    fun goesOutOnTimeAndALittleLate() {
        assertEquals(Hold.None, step(due))
        assertEquals(Hold.None, step(due, now + 10 * minute))
    }

    @Test fun neverGoesOutLongAfterItsTime() = assertEquals(Hold.Late, step(due, now + 10 * minute + 1))

    @Test fun neverUsesAnotherSim() = assertEquals(Hold.Line, step(due, lines = listOf(1, 2)))

    @Test
    fun waitsForTheSimsAfterARestart() {
        assertNull(nextStep(due, now, true, emptyList(), starting = true))
        assertEquals(Hold.Line, nextStep(due, now, true, emptyList(), starting = false))
        assertEquals(Hold.Line, nextStep(due, now, true, listOf(1), starting = true))
    }

    @Test fun needsToBeTheSmsApp() = assertEquals(Hold.App, step(due, app = false))

    @Test
    fun anInterruptedSendIsNeverRepeated() {
        assertEquals(Hold.Unsure, step(due.copy(sending = true)))
        assertEquals(Hold.Unsure, step(due.copy(sending = true), now - 5))
    }

    @Test
    fun aHeldTextStaysUntilThePersonActs() {
        for (hold in Hold.entries - Hold.None) assertNull(step(due.copy(hold = hold), now + minute))
    }
}
