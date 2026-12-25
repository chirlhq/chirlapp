package app.chirl.smart

import app.chirl.Interaction
import app.chirl.dayWords
import app.chirl.talkSeconds
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/* What a list says about calls. The time comes first, because the arrow beside it says the rest. */

/** One line about calls: the strong words, such as "Missed twice", and what follows them. */
data class CallSaid(val strong: String, val rest: String) {
    val words
        get() = strong + rest
}

private fun Interaction.day(zone: ZoneId): LocalDate = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()

private fun Interaction.clock(zone: ZoneId): String =
    Instant.ofEpochMilli(timestamp).atZone(zone).toLocalTime().toString().take(5)

/** "twice", "3 times", and nothing for one. */
fun times(count: Int): String? = if (count < 2) null else if (count == 2) "twice" else "$count times"

/** "for 6 min", or seconds for a short one. */
private fun length(seconds: Long) = if (seconds >= 60) "for ${(seconds + 30) / 60} min" else "for $seconds sec"

/** "on Wednesday", "yesterday", "on 3 December". */
private fun spot(day: LocalDate, today: LocalDate) =
    dayWords(day, today).let { if (it.first().isUpperCase()) "on $it" else it }

/**
 * Calls of one kind with one person, the newest first. [today] is null under a heading that names the day
 * already. With it, an older call says its own day, and with [always] a call of today does too.
 */
fun callSaid(calls: List<Interaction>, zone: ZoneId, today: LocalDate? = null, always: Boolean = false): CallSaid {
    val last = calls.first()
    val label = last.label.substringBefore(" /")
    val clock = last.clock(zone)
    val day = last.day(zone)
    val often = times(calls.size)
    // "at 12:32", "yesterday, 20:40", "on Wednesday, 20:40".
    val at = if (today == null || day == today) (if (always) "today at $clock" else "at $clock") else spot(day, today) + ", " + clock
    if (last.missed) return CallSaid(listOfNotNull("Missed", often).joinToString(" "), if (often != null) ", " + (if (always) at else "last $at") else " $at")
    val talked = talkSeconds(label)
    val video = label.contains("video", true)
    val time = if (today == null || day == today) clock else spot(day, today).removePrefix("on ").replaceFirstChar(Char::uppercase) + ", " + clock
    val what =
        when {
            talked != null -> (if (video) "video " else "") + length(talked)
            label.startsWith("Outgoing") && often != null -> return CallSaid("", "Tried $often, last $at")
            label.startsWith("Outgoing") -> "no answer"
            // "Declined call", "Blocked call": what happened is worth more than the time.
            else -> return CallSaid("", listOfNotNull(label.removeSuffix(" call"), often).joinToString(" ") + (if (often != null) ", last " else " ") + at)
        }
    return CallSaid("", "$time, $what")
}

/** How long a missed call is worth a second look. */
const val WEEK = 7 * 24 * 3_600_000L

private val Interaction.who
    get() = personId.ifEmpty { address.ifEmpty { number } }

/**
 * Missed calls that still wait, one list for each caller, the newest first. [events] are newest first, and one
 * that [settles] ends the wait for the calls before it.
 */
fun waitingCalls(events: List<Interaction>, now: Long, settles: (Interaction) -> Boolean): List<List<Interaction>> {
    val waiting = LinkedHashMap<String, MutableList<Interaction>>()
    val settled = HashSet<String>()
    for (event in events) {
        if (now - event.timestamp > WEEK) break
        val who = event.who
        if (who.isEmpty() || event.number.isBlank() || who in settled) continue
        if (event.missed) waiting.getOrPut(who) { ArrayList() } += event
        else if (settles(event)) settled += who
    }
    return waiting.values.toList()
}

private val Interaction.call
    get() = id.startsWith("call-")

private val Interaction.answeredOut
    get() = label.startsWith("Outgoing") && talkSeconds(label) != null

/** Nobody has been in touch since: not by a call that was answered, and not by a text. */
fun unanswered(events: List<Interaction>, now: Long): List<List<Interaction>> =
    // A call out that nobody answered settles nothing.
    waitingCalls(events, now) { !it.call || !it.label.startsWith("Outgoing") || it.answeredOut }

/** You have not reached them since, though they may have reached you. */
fun notCalledBack(calls: List<Interaction>, now: Long): List<List<Interaction>> =
    waitingCalls(calls, now) { it.answeredOut }

/** What they wrote in the hours before a missed call, which is often why they called. */
fun wordsBefore(call: Interaction, events: List<Interaction>): Interaction? =
    // The newest come first, so the search ends at the first one that is too old.
    events.asSequence().takeWhile { call.timestamp - it.timestamp < 12 * 3_600_000L }.firstOrNull {
        !it.call && it.incoming && it.who == call.who && it.members.isEmpty() && it.code == null && it.timestamp <= call.timestamp
    }

/** A sentence, cut at a word when it is long. */
fun brief(words: String, most: Int = 32): String {
    val line = words.trim().replace(Regex("\\s+"), " ")
    if (line.length <= most) return line
    return line.take(most).substringBeforeLast(' ', line.take(most)).trimEnd(',', '.', ';', ':') + "…"
}

/** The last thing between you and a caller besides the missed calls: "Texted “Call me later” at 07:46." */
fun lastBetween(call: Interaction, events: List<Interaction>, now: Long, zone: ZoneId): String? {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val event =
        events.asSequence().takeWhile { now - it.timestamp < WEEK }.firstOrNull {
            it.who == call.who && it.id != call.id && it.members.isEmpty() && it.code == null &&
                if (it.call) talkSeconds(it.label) != null else it.summary.isNotBlank()
        } ?: return null
    val day = event.day(zone)
    if (event.call) {
        val clock = Instant.ofEpochMilli(event.timestamp).atZone(zone).hour
        val part = if (day == today && clock < 12) "this morning" else spot(day, today)
        val seconds = talkSeconds(event.label) ?: return null
        return "You talked $part for " + app.chirl.talkLength(seconds) + "."
    }
    val at = if (day == today) "at " + event.clock(zone) else spot(day, today)
    return (if (event.incoming) "Texted" else "You texted") + " “" + brief(event.summary) + "” $at."
}

/** The people you call most, the ones you marked first. Nobody you have never talked to. */
fun closest(calls: List<Interaction>, now: Long, starred: Set<String>, most: Int = 4): List<String> {
    val recent = calls.filter { it.personId.isNotEmpty() && now - it.timestamp < 60L * 24 * 3_600_000 && talkSeconds(it.label) != null }
    val count = recent.groupingBy { it.personId }.eachCount()
    return count.keys.sortedWith(compareBy<String> { if (it in starred) 0 else 1 }.thenByDescending { count.getValue(it) }).take(most)
}
