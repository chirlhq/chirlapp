package dev.connect.app.smart

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters.previousOrSame

enum class Topic {
    Calls, MissedCalls, OutgoingCalls, IncomingCalls, Messages, UnreadMessages, Payments, MoneySpent,
    MoneyReceived, Bills, Codes, Photos, Notes, Reminders, Birthdays
}

data class Query(
    val topic: Topic?,
    val channelUpi: Boolean,
    val from: Long?,
    val until: Long?,
    val words: List<String>,
)

private val topics =
    mapOf(
        "missed calls" to Topic.MissedCalls, "outgoing calls" to Topic.OutgoingCalls,
        "incoming calls" to Topic.IncomingCalls, "unread messages" to Topic.UnreadMessages,
        "unread" to Topic.UnreadMessages, "money spent" to Topic.MoneySpent,
        "money received" to Topic.MoneyReceived, "spent" to Topic.MoneySpent,
        "upi payment" to Topic.Payments, "upi payments" to Topic.Payments,
        "calls" to Topic.Calls, "messages" to Topic.Messages, "payments" to Topic.Payments,
        "bills" to Topic.Bills, "codes" to Topic.Codes, "photos" to Topic.Photos,
        "notes" to Topic.Notes, "reminders" to Topic.Reminders, "birthdays" to Topic.Birthdays,
    )
private val fillers = "from to with by in on the my show me all".split(" ").toSet()

fun readQuery(text: String, now: Long, zone: ZoneId): Query {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val tokens = text.lowercase().split(Regex("""\s+""")).filter(String::isNotEmpty)
    val words = mutableListOf<String>()
    var topic: Topic? = null
    var upi = false
    var start: LocalDate? = null
    var end: LocalDate? = null

    fun month(word: String) = Month.values().firstOrNull {
        val name = it.name.lowercase()
        word == name || word == name.take(3) || (word == "sept" && it == Month.SEPTEMBER)
    }

    fun period(date: LocalDate, until: LocalDate = date.plusDays(1)) {
        start = date
        end = until
    }

    var i = 0
    while (i < tokens.size) {
        val word = tokens[i++]
        val next = tokens.getOrNull(i).orEmpty()
        val pair = "$word $next"
        val count = next.toLongOrNull()
        val day = word.toIntOrNull()
        val named = month(word)
        val following = month(next)
        val weekday = DayOfWeek.values().firstOrNull { it.name.equals(word, true) }
        when {
            topic == null && pair in topics -> {
                topic = topics[pair]
                upi = upi || word == "upi"
                i++
            }
            topic == null && word in topics -> topic = topics[word]
            word == "upi" -> upi = true
            start != null -> words.add(word)
            word == "today" -> period(today)
            word == "yesterday" -> period(today.minusDays(1))
            weekday != null -> period(today.with(previousOrSame(weekday)))
            pair == "last week" || pair == "this week" -> {
                val monday = today.with(previousOrSame(DayOfWeek.MONDAY))
                val first = if (word == "last") monday.minusWeeks(1) else monday
                period(first, first.plusWeeks(1))
                i++
            }
            pair == "last month" || pair == "this month" -> {
                val first = today.withDayOfMonth(1).minusMonths(if (word == "last") 1L else 0L)
                period(first, first.plusMonths(1))
                i++
            }
            word == "last" && count != null && count in 1L..365000L && tokens.getOrNull(i + 1) == "days" -> {
                period(today.minusDays(count - 1), today.plusDays(1))
                i += 2
            }
            following != null && day != null && day in 1..following.maxLength() -> {
                var date = today.withDayOfMonth(1).withMonth(following.value)
                while (date.lengthOfMonth() < day || date.withDayOfMonth(day) > today) date = date.minusYears(1)
                period(date.withDayOfMonth(day))
                i++
            }
            named != null && (word != "may" || tokens.getOrNull(i - 2) == "in") -> {
                val first = today.withDayOfMonth(1).withMonth(named.value)
                val date = if (first > today) first.minusYears(1) else first
                period(date, date.plusMonths(1))
            }
            else -> words.add(word)
        }
    }
    fun millis(date: LocalDate?) = date?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
    val remaining = if (topic != null || start != null) words.filterNot { it in fillers } else words
    return Query(topic, upi, millis(start), millis(end), remaining)
}
