package app.chirl.reminders

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ReminderModelTest {
    private val kolkata = ZoneId.of("Asia/Kolkata")
    private val london = ZoneId.of("Europe/London")
    private val nine = LocalDateTime.parse("2026-12-17T09:00")

    private fun wall(time: LocalDateTime, zone: ZoneId = kolkata) =
        Reminder("r", "Call", time.epoch(zone), wall = time.toString())

    @Test
    fun chosenClockTimeFollowsTheDeviceZone() {
        val now = nine.minusDays(1).epoch(kolkata)
        val moved = wall(nine).refreshed(now, london)
        assertEquals(nine.epoch(london), moved.dueAt)
        assertEquals(wall(nine), moved.refreshed(now, kolkata))
    }

    @Test
    fun quickTimesMoveOnOnceTheEveningBegan() {
        assertEquals(listOf("In 1 hour", "Tonight", "Tomorrow morning"), quickTimes(nine).map { it.label })
        assertEquals(LocalDateTime.parse("2026-12-17T20:00"), quickTimes(nine)[1].time)
        val late = quickTimes(LocalDateTime.parse("2026-12-17T20:00"))[1]
        assertEquals(Quick("Tomorrow evening", LocalDateTime.parse("2026-12-18T20:00")), late)
        assertTrue(quickTimes(LocalDateTime.parse("2026-12-17T23:59")).all { it.time > LocalDateTime.parse("2026-12-17T23:59") })
    }

    @Test
    fun quartersStepOverTheHourAndTheDay() {
        fun at(time: String) = LocalDateTime.parse("2026-12-17T$time")
        assertEquals(at("14:15"), at("14:04").quarter(later = true))
        assertEquals(at("14:00"), at("14:04").quarter(later = false))
        assertEquals(at("13:45"), at("14:00").quarter(later = false))
        assertEquals(LocalDateTime.parse("2026-12-18T00:00"), at("23:45").quarter(later = true))
    }

    @Test
    fun remindersStandUnderNowTodayTomorrowAndLater() {
        fun due(id: String, time: String) = Reminder(id, id, LocalDateTime.parse(time).epoch(kolkata))
        val all = listOf(due("d", "2026-12-20T09:00"), due("b", "2026-12-17T18:00"), due("a", "2026-12-16T09:00"), due("c", "2026-12-18T00:00"))
        assertEquals(
            listOf("Now" to listOf("a"), "Today" to listOf("b"), "Tomorrow" to listOf("c"), "Later" to listOf("d")),
            all.byWhen(nine.epoch(kolkata), kolkata).map { (title, group) -> title to group.map { it.id } },
        )
    }

    @Test
    fun relativeRemindersStayAtTheirInstant() {
        val due = nine.epoch(kolkata)
        val snoozed = wall(nine).copy(notified = true).snoozed(due + HOUR)
        assertEquals(due + HOUR, snoozed.refreshed(due, london).dueAt)
        assertFalse(snoozed.notified)
    }

    @Test
    fun skippedDaylightSavingTimeMovesForward() {
        val gap = LocalDateTime.parse("2027-03-28T01:30")
        assertEquals(LocalDateTime.parse("2027-03-28T02:30").epoch(london), gap.epoch(london))
    }

    @Test
    fun leapBirthdayUsesFebruary28AndReturnsTo29() {
        val rule = yearlyRule(LocalDate.parse("2027-02-28"), 540, MonthDay.of(2, 29))
        assertEquals(29, rule.day)
        assertEquals(LocalDateTime.parse("2027-02-28T09:00"), rule.after(nine))
        assertEquals(LocalDateTime.parse("2028-02-29T09:00"), rule.inYear(2028))
        assertEquals(27, yearlyRule(LocalDate.parse("2027-02-27"), 540, MonthDay.of(2, 29)).day)
    }

    @Test
    fun completingMovesYearlyOnAndEndsOneOff() {
        val now = nine.plusHours(2).epoch(kolkata)
        assertFalse(wall(nine).completed(now, kolkata).pending)
        val yearly = wall(nine).copy(yearly = YearlyRule(12, 17, 540), notified = true)
        val next = yearly.completed(now, kolkata)
        assertTrue(next.pending)
        assertFalse(next.notified)
        assertEquals("2027-12-17T09:00", next.wall)
        val early = yearly.completed(nine.minusDays(1).epoch(kolkata), kolkata)
        assertEquals("2027-12-17T09:00", early.wall)
    }

    @Test
    fun unansweredYearlyReminderReturnsNextYearWithoutRepeatingToday() {
        val yearly = wall(nine).copy(yearly = YearlyRule(12, 17, 540), notified = true)
        assertTrue(yearly.refreshed(nine.plusDays(40).epoch(kolkata), kolkata).notified)
        val later = yearly.refreshed(nine.plusYears(1).plusHours(1).epoch(kolkata), kolkata)
        assertFalse(later.notified)
        assertEquals("2027-12-17T09:00", later.wall)
    }

    @Test
    fun readsTypedBirthdaysAndRejectsOthers() {
        val expected = MonthDay.of(5, 4)
        listOf("1990-05-04", "--05-04", "4/5/1990", "04-05-1990", "4 May 1990", "4 may", "May 4, 1990")
            .forEach { assertEquals(it, expected, parseBirthday(it, Locale.UK)) }
        assertEquals(expected, parseBirthday("5/4/1990", Locale.US))
        listOf("", "spring", "40/40/1990").forEach { assertNull(it, parseBirthday(it, Locale.UK)) }
    }

    @Test
    fun readsRemindersSavedByTheFirstRelease() {
        val old = Json.decodeFromString<Reminder>("""{"id":"a","text":"Call","dueAt":5}""")
        assertTrue(old.pending)
        assertEquals(5, old.refreshed(1, kolkata).dueAt)
    }

    @Test
    fun aBillIsRememberedTheMorningBefore() {
        val due = java.time.LocalDate.of(2026, 12, 28)
        assertEquals("2026-12-27T09:00", billMorning(due, java.time.LocalDateTime.of(2026, 12, 25, 12, 0)).toString())
        assertEquals("2026-12-28T09:00", billMorning(due, java.time.LocalDateTime.of(2026, 12, 27, 9, 0)).toString())
        assertEquals(null, billMorning(due, java.time.LocalDateTime.of(2026, 12, 28, 9, 0)))
    }
}
