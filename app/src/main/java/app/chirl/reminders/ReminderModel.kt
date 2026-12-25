package app.chirl.reminders

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
enum class ReminderKind(val label: String) {
    Personal("Personal reminder"),
    Birthday("Birthday"),
    Note("From a private note"),
    Call("Missed call"),
    Bill("Bill"),
}

/** A date that repeats each year. 29 February falls on the 28th in other years. */
@Serializable
data class YearlyRule(val month: Int, val day: Int, val minute: Int) {
    fun inYear(year: Int): LocalDateTime {
        val target = YearMonth.of(year, month)
        return target
            .atDay(minOf(day, target.lengthOfMonth()))
            .atTime(minute / 60, minute % 60)
    }

    fun after(time: LocalDateTime): LocalDateTime =
        generateSequence(time.year) { it + 1 }.map(::inYear).first { it > time }

    fun latest(time: LocalDateTime): LocalDateTime =
        inYear(time.year).takeIf { it <= time } ?: inYear(time.year - 1)
}

/**
 * [wall] is the chosen local date and time. It keeps its clock time when the device changes zone.
 * When it is null, [dueAt] is a fixed instant, as for "In 1 hour" and snoozes.
 */
@Serializable
data class Reminder(
    val id: String,
    val text: String,
    val dueAt: Long,
    val personId: String = "",
    val number: String = "",
    val kind: ReminderKind = ReminderKind.Personal,
    val sourceId: String = "",
    val wall: String? = null,
    val yearly: YearlyRule? = null,
    val notified: Boolean = false,
    val completedAt: Long = 0,
    val version: Int = 0,
) {
    val pending
        get() = completedAt == 0L
}

private fun local(epoch: Long, zone: ZoneId): LocalDateTime =
    Instant.ofEpochMilli(epoch).atZone(zone).toLocalDateTime()

fun LocalDateTime.epoch(zone: ZoneId): Long = atZone(zone).toInstant().toEpochMilli()

private fun Reminder.at(time: LocalDateTime, zone: ZoneId) =
    copy(wall = time.toString(), dueAt = time.epoch(zone), notified = false)

/** Applies the current zone and moves an unanswered yearly reminder on to its newest occurrence. */
fun Reminder.refreshed(now: Long, zone: ZoneId): Reminder {
    if (!pending) return this
    val placed = wall?.let { copy(dueAt = LocalDateTime.parse(it).epoch(zone)) } ?: this
    val latest = yearly?.latest(local(now, zone)) ?: return placed
    return if (latest > local(placed.dueAt, zone)) placed.at(latest, zone) else placed
}

fun Reminder.completed(now: Long, zone: ZoneId): Reminder =
    if (yearly == null) copy(completedAt = now)
    else at(yearly.after(local(maxOf(now, dueAt), zone)), zone)

fun Reminder.snoozed(until: Long): Reminder = copy(dueAt = until, wall = null, notified = false)

const val HOUR = 3_600_000L
val EVENING: LocalTime = LocalTime.of(20, 0)
val MORNING: LocalTime = LocalTime.of(9, 0)

/** The morning before a bill is due, or of that day when it is too late for that. Null when both are over. */
internal fun billMorning(due: LocalDate, now: LocalDateTime): LocalDateTime? =
    due.atTime(MORNING).let { day -> listOf(day.minusDays(1), day).find { it > now } }

/** One tap instead of a day and a time. [exact] is set when it is a moment and not a clock time. */
data class Quick(val label: String, val time: LocalDateTime, val exact: Boolean = false)

/** Soon, this evening and tomorrow morning. Once the evening has begun, it is tomorrow's. */
fun quickTimes(now: LocalDateTime): List<Quick> {
    val today = now.toLocalDate()
    val tonight = today.atTime(EVENING)
    return listOf(
        Quick("In 1 hour", now.plusHours(1), exact = true),
        if (now < tonight) Quick("Tonight", tonight) else Quick("Tomorrow evening", tonight.plusDays(1)),
        Quick("Tomorrow morning", today.plusDays(1).atTime(MORNING)),
    )
}

/** The next quarter of an hour, or the one before. */
fun LocalDateTime.quarter(later: Boolean): LocalDateTime {
    val start = truncatedTo(ChronoUnit.HOURS).plusMinutes(minute / 15 * 15L)
    return if (later) start.plusMinutes(15) else if (start < this) start else start.minusMinutes(15)
}

/** What waits, soonest first, under the names the page gives them. */
fun List<Reminder>.byWhen(now: Long, zone: ZoneId): List<Pair<String, List<Reminder>>> {
    val today = local(now, zone).toLocalDate()
    return sortedBy { it.dueAt }
        .groupBy {
            val day = local(it.dueAt, zone).toLocalDate()
            when {
                it.dueAt <= now -> "Now"
                day == today -> "Today"
                day == today.plusDays(1) -> "Tomorrow"
                else -> "Later"
            }
        }
        .toList()
}

/** Birthdays are stored as typed, so accept the usual forms and return null for anything else. */
fun parseBirthday(raw: String, locale: Locale = Locale.getDefault()): MonthDay? {
    val value = raw.trim().replace(Regex("\\s+"), " ")
    val monthFirst = locale.country == "US"
    val patterns =
        listOf("yyyy-M-d", "--MM-dd", "d MMM yyyy", "d MMMM yyyy", "d MMM", "d MMMM") +
            listOf("MMM d yyyy", "MMMM d yyyy", "MMM d", "MMMM d") +
            listOf("/", "-", ".").flatMap { s ->
                if (monthFirst) listOf("M${s}d${s}yyyy", "M${s}d")
                else listOf("d${s}M${s}yyyy", "d${s}M")
            }
    val cleaned = value.replace(",", "")
    for (pattern in patterns) {
        val format: DateTimeFormatter =
            DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern(pattern)
                .toFormatter(locale)
        try {
            return MonthDay.from(format.parse(cleaned))
        } catch (_: DateTimeParseException) {
            /* Try the next form. */
        } catch (_: java.time.DateTimeException) {
            return null
        }
    }
    return null
}

/** Keeps a 29 February birthday when the date on screen is its 28 February stand-in. */
fun yearlyRule(date: LocalDate, minute: Int, birthday: MonthDay?): YearlyRule {
    val original = birthday?.let { YearlyRule(it.monthValue, it.dayOfMonth, minute) }
    return original?.takeIf { it.inYear(date.year).toLocalDate() == date }
        ?: YearlyRule(date.monthValue, date.dayOfMonth, minute)
}
