package app.chirl

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/* Every way Chirl says a day. A screen never formats a date itself. */

private val DAY_NAME = DateTimeFormatter.ofPattern("EEEE")

private fun format(pattern: String) = DateTimeFormatter.ofPattern(pattern)

internal fun dayOf(epoch: Long): LocalDate = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate()

internal fun LocalDateTime.millis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** "Today", "Yesterday", "Tomorrow", or "20 December". */
internal fun shortDay(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        today.plusDays(1) -> "Tomorrow"
        else -> date.format(format(if (date.year == today.year) "d MMMM" else "d MMMM yyyy"))
    }

/** For the middle of a sentence: "due tomorrow", but "due 20 December". */
internal fun inline(date: LocalDate) = shortDay(date).let { if (it[0].isDigit()) it else it.lowercase() }

/** A day ahead by its name when that is enough: "Monday", or "2 January" when it is further away. */
internal fun nextDay(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    if (date > today.plusDays(1) && date < today.plusDays(7)) date.format(DAY_NAME) else shortDay(date, today)

/** The same in the middle of a sentence. The names of days keep their capital. */
internal fun nextInline(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    nextDay(date, today).let { if (it == "Today" || it == "Tomorrow" || it == "Yesterday") it.lowercase() else it }

/** A day gone by, by its name when that is enough: "Today", "Tuesday", "12 December". */
internal fun lastDay(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    if (date < today.minusDays(1) && date > today.minusDays(7)) date.format(DAY_NAME) else shortDay(date, today)

/** "Saturday 26 December". */
internal fun fullDay(date: LocalDate): String = date.format(format("EEEE d MMMM"))

/** For the end of a list row: "12:59", "Tue", "12 Dec". */
internal fun rowTime(epoch: Long, today: LocalDate = LocalDate.now()): String {
    val day = dayOf(epoch)
    return when {
        day == today -> localTime(epoch)
        day < today && day > today.minusDays(7) -> day.format(format("EEE"))
        day.year == today.year -> day.format(format("d MMM"))
        else -> day.format(format("d MMM yyyy"))
    }
}

/** "today", "tomorrow", "in 4 days", "3 days ago". */
internal fun daysAway(date: LocalDate, today: LocalDate = LocalDate.now()): String =
    when (val days = ChronoUnit.DAYS.between(today, date)) {
        0L -> "today"
        1L -> "tomorrow"
        -1L -> "yesterday"
        else -> if (days > 0) "in $days days" else "${-days} days ago"
    }

/** "at 12:59", "yesterday", "on 3 December". */
internal fun whenLabel(epoch: Long): String {
    val day = dayOf(epoch)
    return if (day == LocalDate.now()) "at " + localTime(epoch) else shortDay(day).let { if (it[0].isDigit()) "on $it" else it.lowercase() }
}
