package app.chirl.smart

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class CallPlanTest {
    private fun at(time: String) = Instant.parse("2026-12-24T$time:00Z").toEpochMilli()

    private fun plan(now: String, vararg lines: Pair<String, String>) =
        callPlan(lines.map { it.first to at(it.second) }, at(now), ZoneOffset.UTC)

    @Test
    fun aTimeInTheNoteIsRemindedHalfAnHourBefore() =
        assertEquals(
            CallPlan("Meet near Indiranagar Metro at 6", at("18:00"), at("17:30")),
            plan("15:10", "Meet near Indiranagar Metro at 6" to "15:01", "Pick up filter coffee on the way" to "15:03"),
        )

    @Test
    fun aCloseTimeIsRemindedWhenItComes() = assertEquals(at("18:00"), plan("17:45", "Meet at 6" to "17:40")?.remind)

    @Test
    fun theNewestPlanCounts() =
        assertEquals("No, at 7", plan("15:10", "Meet at 6" to "15:01", "No, at 7" to "15:04")?.text)

    @Test
    fun wordsWithoutATimeAreNoPlan() {
        assertNull(plan("15:10", "Pick up filter coffee" to "15:01"))
        assertNull(plan("15:10"))
    }

    @Test
    fun aDayWithoutATimeIsSaidThatMorning() {
        val saturday = Instant.parse("2026-12-26T09:00:00Z").toEpochMilli()
        assertEquals(CallPlan("Anu moves in on Saturday", saturday, saturday), plan("15:10", "Anu moves in on Saturday" to "15:01"))
    }

    @Test
    fun aTimeThatWentByIsNoPlan() = assertNull(plan("18:30", "Meet today at 6" to "15:01"))
}
