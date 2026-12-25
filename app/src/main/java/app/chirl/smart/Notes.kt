package app.chirl.smart

import app.chirl.Interaction
import app.chirl.Note
import app.chirl.reminders.Reminder
import app.chirl.talkSeconds
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** A day found inside a note. [mark] is where its words stand in the note. */
data class NotePlan(val plan: CallPlan, val mark: IntRange)

private val sentence = Regex("""\S.*?(?:[.!?](?=\s)|$)""", RegexOption.MULTILINE)

/** When the days in this note count from. */
private val Note.base
    get() = if (said > 0) said else timestamp

/** The soonest day in a note that is still ahead, with the sentence it stands in. */
fun notePlan(note: Note, now: Long, zone: ZoneId): NotePlan? =
    sentence.findAll(note.text.take(LONGEST))
        .mapNotNull { part ->
            // "Saturday 26 December" is one day, said twice.
            val mark =
                daysSaid(part.value)
                    .reduceOrNull { all, next -> if (next.first - all.last <= 2) all.first..maxOf(all.last, next.last) else all }
                    ?: return@mapNotNull null
            val words = part.value.trimEnd().removeSuffix(".")
            val plan = planSaid(words, note.base, now, zone) ?: return@mapNotNull null
            NotePlan(plan, mark.first + part.range.first..mark.last + part.range.first)
        }
        .minByOrNull { it.plan.at }

/** A pasted document must not slow down every letter. */
private const val LONGEST = 5_000
private const val MONTH = 30 * 86_400_000L

private fun Reminder.covers(note: Note, plan: CallPlan, zone: ZoneId): Boolean {
    fun day(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    // A plan from the call screen has the same words, but does not say which note it came from.
    return if (sourceId == note.id) day(dueAt) == day(plan.remind) || text == plan.text
    else personId == note.personId && text == plan.text
}

/** The reminder that is already set for this plan, also when it is done. */
fun reminderOf(note: Note, plan: CallPlan, reminders: List<Reminder>, zone: ZoneId): Reminder? =
    reminders.filter { it.covers(note, plan, zone) }.maxByOrNull { it.pending }

/** Days in notes within a month that have no reminder yet, soonest first. */
fun notesAhead(notes: List<Note>, reminders: List<Reminder>, now: Long, zone: ZoneId): List<Pair<Note, NotePlan>> =
    notes.mapNotNull { note -> notePlan(note, now, zone)?.let { note to it } }
        .filter { (note, found) -> found.plan.at < now + MONTH && reminderOf(note, found.plan, reminders, zone) == null }
        .sortedBy { (_, found) -> found.plan.at }

/** The same note with new words. Days that were there before keep the time they were written. */
fun Note.rewritten(text: String, now: Long): Note {
    fun days(all: String) = daysSaid(all).map { all.substring(it).lowercase() }
    val days = days(text)
    return copy(text = text, said = if (days == days(this.text)) said else now)
}

/** All notes, the newest first, under the names of three stretches of time. */
fun notesByTime(notes: List<Note>, today: LocalDate, zone: ZoneId): List<Pair<String, List<Note>>> =
    notes.sortedByDescending { it.timestamp }
        .groupBy {
            val day = Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate()
            when {
                day >= today -> "Today"
                day.year == today.year && day.month == today.month -> "This month"
                else -> "Earlier"
            }
        }
        .toList()

/** Notes with every word of [query] in their words or in the name of the person. */
fun findNotes(notes: List<Note>, query: String, name: (String) -> String?): List<Note> {
    val words = query.trim().split(' ').filter { it.isNotEmpty() }
    return notes.filter { note ->
        words.all { note.text.contains(it, true) || name(note.personId)?.contains(it, true) == true }
    }
}

/** True for a note written during a call with that person, or on the page right after it. */
fun fromCall(note: Note, calls: List<Interaction>): Boolean =
    calls.any { call ->
        val talked = talkSeconds(call.label) ?: return@any false
        note.timestamp - call.timestamp in 0..(talked + AFTER) * 1000
    }

private const val AFTER = 120L
