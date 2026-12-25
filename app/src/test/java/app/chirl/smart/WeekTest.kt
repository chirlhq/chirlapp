package app.chirl.smart

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class WeekTest {
    private val today = LocalDate.of(2026, 12, 28)

    @Test
    fun sevenDaysOverTheEndOfTheYear() {
        val week = weekFrom(today, listOf(-3L, 0L, 1L, 1L, 6L, 7L)) { today.plusDays(it) }
        assertEquals((0L..6L).map { today.plusDays(it) }, week.map { it.date })
        assertEquals(LocalDate.of(2027, 1, 3), week.last().date)
        // What is overdue counts today. The eighth day is not on the strip.
        assertEquals(listOf(listOf(-3L, 0L), listOf(1L, 1L), emptyList(), emptyList(), emptyList(), emptyList(), listOf(6L)), week.map { it.items })
    }

    @Test
    fun anEmptyWeekStillHasItsDays() = assertEquals(7, weekFrom(today, emptyList<LocalDate>()) { it }.size)
}
