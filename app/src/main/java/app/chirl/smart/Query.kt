package app.chirl.smart

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Month
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters.previousOrSame

enum class Topic {
    Calls, MissedCalls, LongCalls, OutgoingCalls, IncomingCalls, Messages, UnreadMessages, Payments, MoneySpent,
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
        "long calls" to Topic.LongCalls, "texts" to Topic.Messages,
        "missed calls" to Topic.MissedCalls, "outgoing calls" to Topic.OutgoingCalls,
        "incoming calls" to Topic.IncomingCalls, "unread messages" to Topic.UnreadMessages,
        "unread" to Topic.UnreadMessages, "money spent" to Topic.MoneySpent,
        "money received" to Topic.MoneyReceived, "spent" to Topic.MoneySpent,
        "upi payment" to Topic.Payments, "upi payments" to Topic.Payments,
        "calls" to Topic.Calls, "messages" to Topic.Messages, "payments" to Topic.Payments,
        "bills" to Topic.Bills, "codes" to Topic.Codes, "photos" to Topic.Photos,
        "notes" to Topic.Notes, "reminders" to Topic.Reminders, "birthdays" to Topic.Birthdays,
    )
private val fillers = "from to with by in on the my show me all about".split(" ").toSet()

fun readQuery(text: String, now: Long, zone: ZoneId): Query = read(text, now, zone).query

/** A query, and which of the typed words named its topic and its days, by their place. */
private class Reading(val query: Query, val topicAt: Set<Int>, val daysAt: Set<Int>)

private fun read(text: String, now: Long, zone: ZoneId): Reading {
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

    val topicAt = HashSet<Int>()
    val daysAt = HashSet<Int>()
    var i = 0
    while (i < tokens.size) {
        val from = i
        val before = Triple(topic, upi, start)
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
            // "Texts from Priya with photos" is about the photos.
            topic == Topic.Messages && word == "photos" -> topic = Topic.Photos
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
        if (start != before.third) daysAt += from until i
        else if (topic != before.first || upi != before.second) topicAt += from until i
    }
    fun millis(date: LocalDate?) = date?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
    val remaining = if (topic != null || start != null) words.filterNot { it in fillers } else words
    return Reading(Query(topic, upi, millis(start), millis(end), remaining), topicAt, daysAt)
}

/** What a question was understood as: the thing, and the days, each as the person would say it. */
data class Heard(val what: String, val days: String?)

/** One thing a question was understood as. [rest] is the question without it. */
data class Asked(val label: String, val rest: String)

/** What a question means, piece by piece, so that each can be taken away: "Missed calls", "Since Monday". */
fun asked(text: String, now: Long, zone: ZoneId): List<Asked> {
    val reading = read(text, now, zone)
    val query = reading.query
    val heard = query.copy(words = emptyList()).heard(now, zone) ?: return emptyList()
    val tokens = text.trim().split(Regex("""\s+""")).filter(String::isNotEmpty)
    fun without(places: Set<Int>) = tokens.filterIndexed { i, _ -> i !in places }.dropLastWhile { it.lowercase() in fillers }.joinToString(" ")
    val said = tokens.indices.filter { it !in reading.topicAt && it !in reading.daysAt && tokens[it].lowercase() in query.words }.toSet()
    return buildList {
        if (reading.topicAt.isNotEmpty()) add(Asked(heard.what.replaceFirstChar(Char::uppercase), without(reading.topicAt)))
        if (said.isNotEmpty()) add(Asked("“" + said.sorted().joinToString(" ") { tokens[it] } + "”", without(said)))
        heard.days?.let { add(Asked(it.replaceFirstChar(Char::uppercase), without(reading.daysAt))) }
    }
}

/** Null when the words are only searched for, so there is nothing to explain. */
fun Query.heard(now: Long, zone: ZoneId): Heard? {
    if (topic == null && from == null && !channelUpi) return null
    val what =
        when (topic) {
            Topic.MissedCalls -> "missed calls"
            Topic.LongCalls -> "long calls"
            Topic.OutgoingCalls -> "outgoing calls"
            Topic.IncomingCalls -> "incoming calls"
            Topic.UnreadMessages -> "unread texts"
            Topic.Messages -> "texts"
            Topic.MoneySpent -> "money spent"
            Topic.MoneyReceived -> "money received"
            Topic.Payments, null -> if (channelUpi) "UPI payments" else if (topic == null) "everything" else "payments"
            else -> topic.name.lowercase()
        } + if (words.isEmpty()) "" else " with “" + words.joinToString(" ") + "”"
    if (from == null) return Heard(what, null)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val first = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
    val end = until?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    fun named(day: LocalDate) =
        when {
            day == today -> "today"
            day == today.minusDays(1) -> "yesterday"
            day > today.minusDays(7) -> day.format(java.time.format.DateTimeFormatter.ofPattern("EEEE"))
            else -> day.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM"))
        }
    return Heard(
        what,
        when {
            end == first.plusDays(1) -> named(first).let { if (it == "today" || it == "yesterday") it else "on $it" }
            end == null || end > today -> "since " + named(first)
            else -> "from " + named(first) + " to " + named(end.minusDays(1))
        },
    )
}
