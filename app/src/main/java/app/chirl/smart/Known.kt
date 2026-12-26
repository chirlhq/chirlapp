package app.chirl.smart

import app.chirl.Interaction
import app.chirl.dayWords
import app.chirl.talkLength
import app.chirl.talkSeconds
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/* What this phone knows about a number or a person, from its own calls and texts. Nothing is looked up. */

/** One thing that is known, and what stands behind it. */
data class Known(val title: String, val detail: String)

private fun day(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

/** "Monday" needs a word before it that "today" and "on 3 December" do not. */
private fun on(day: LocalDate, today: LocalDate) = dayWords(day, today).let { if (it.first().isUpperCase()) "on $it" else it }

private val Interaction.out
    get() = label.startsWith("Outgoing")

private fun often(count: Int) = times(count) ?: "once"

/** What the [calls] with one number say about it, or null without any. */
fun knownCalls(calls: List<Interaction>, now: Long, zone: ZoneId): Known? {
    if (calls.isEmpty()) return null
    val today = day(now, zone)
    val week = calls.filter { now - it.timestamp < WEEK }
    // Who called whom matters most, and the last days say more than the years before.
    val (from, about) = if (week.isNotEmpty()) week to "this week" else calls to null
    val theirs = from.filterNot { it.out }
    val some = theirs.ifEmpty { from }
    val who = if (theirs.isEmpty()) "You called" else "Called"
    val last = some.maxBy { it.timestamp }
    val title = "$who ${often(some.size)}" + if (about != null) " $about" else ""
    val talks = some.mapNotNull { talkSeconds(it.label) }
    val blocked = theirs.isNotEmpty() && some.all { it.label.startsWith("Blocked") }
    val answer =
        when {
            blocked -> "Blocked, so your phone stayed quiet"
            talks.size == some.size && talks.size == 1 -> "You talked for " + talkLength(talks.single())
            talks.isNotEmpty() && talks.size == some.size -> "Answered each time"
            talks.isNotEmpty() -> "Answered " + often(talks.size)
            theirs.isEmpty() -> "No answer"
            some.size == 1 -> "You didn’t answer"
            some.size == 2 -> "You didn’t answer either time"
            else -> "You didn’t answer any of them"
        }
    return Known(title, if (about != null) answer else answer + ", last " + on(day(last.timestamp, zone), today))
}

/** Their newest text. A code never shows outside its chat. */
fun knownText(texts: List<Interaction>, now: Long, zone: ZoneId): Known? {
    val last = texts.filter { it.incoming && it.members.isEmpty() }.maxByOrNull { it.timestamp } ?: return null
    val words = last.written.takeIf { last.code == null && it.isNotBlank() }?.let { "“" + brief(it, 60) + "”" }
    return Known("Texted you " + on(day(last.timestamp, zone), day(now, zone)), words ?: if (last.code != null) "A code" else "A photo or a file")
}

/** How far back a text can still say something about a number. */
private const val LOOK_BACK = 90 * 86_400_000L

/** Texts from others that have this [number] in them. [name] says who a sender is. */
fun textsNaming(number: String, address: String, texts: List<Interaction>, now: Long, name: (String) -> String?): List<Arrived> {
    // People write numbers in groups, but hardly ever split the last four digits. This check is cheap.
    val tail = number.filter(Char::isDigit).takeLast(4)
    if (tail.length < 4) return emptyList()
    return texts.asSequence()
        // Their own text says nothing about who they are.
        .filter { it.incoming && now - it.timestamp < LOOK_BACK && it.address != address && tail in it.written && numberIn(it.written, number) != null }
        .take(5)
        .map { (it.sender ?: it.number).let { from -> Arrived(from, name(from), it.written, it.timestamp) } }
        .toList()
}

/** Where the number was written, for the page about it. */
fun knownWritten(found: Written, now: Long, zone: ZoneId): Known =
    Known(writtenIn(found), found.quote?.let { "“$it”" } ?: ("It came " + on(day(found.text.at, zone), day(now, zone))))

/** One line about how close you are: "Talked 3 times this month". Null when nothing ever happened. */
fun talkedOften(events: List<Interaction>, now: Long, zone: ZoneId): String? {
    val today = day(now, zone)
    val month = events.count { talkSeconds(it.label) != null && it.id.startsWith("call-") && day(it.timestamp, zone).let { d -> d.month == today.month && d.year == today.year } }
    if (month > 0) return "Talked ${often(month)} this month"
    return events.maxByOrNull { it.timestamp }?.let { app.chirl.lastWords(it, today) }
}

/** "52 minutes in August", for the longest of these calls. Null when nobody ever answered. */
fun longestTalk(calls: List<Interaction>, now: Long, zone: ZoneId): String? {
    val best = calls.maxByOrNull { talkSeconds(it.label) ?: -1 } ?: return null
    val seconds = talkSeconds(best.label) ?: return null
    val then = day(best.timestamp, zone)
    val today = day(now, zone)
    val time =
        when {
            then.year != today.year -> "in " + then.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
            then.month != today.month -> "in " + then.format(DateTimeFormatter.ofPattern("MMMM"))
            else -> on(then, today)
        }
    return talkLength(seconds) + " " + time
}
