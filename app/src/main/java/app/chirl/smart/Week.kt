package app.chirl.smart

import java.time.LocalDate

/** One day of the week strip, with what falls on it. */
data class WeekDay<T>(val date: LocalDate, val items: List<T>)

/** Seven days from [today]. What is overdue stands under today, because that is when it is asked for. */
fun <T> weekFrom(today: LocalDate, items: List<T>, day: (T) -> LocalDate): List<WeekDay<T>> {
    val days = items.groupBy { maxOf(day(it), today) }
    return (0L..6L).map { today.plusDays(it) }.map { WeekDay(it, days[it].orEmpty()) }
}
