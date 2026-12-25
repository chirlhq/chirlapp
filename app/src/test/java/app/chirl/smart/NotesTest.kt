package app.chirl.smart

import app.chirl.Interaction
import app.chirl.Note
import app.chirl.reminders.Reminder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class NotesTest {
    private val zone = ZoneOffset.UTC

    private fun at(time: String) = Instant.parse("${time}:00Z").toEpochMilli()

    // A Thursday.
    private val now = at("2026-12-24T14:00")

    private fun note(text: String, written: Long = now, id: String = "n", who: String = "priya") = Note(id, who, text, written)

    private fun plan(text: String, written: Long = now) = notePlan(note(text, written), now, zone)

    @Test
    fun aDayInANoteIsFoundWithItsSentence() {
        val text = "Vegetarian. Loves filter coffee.\nHer sister Anu moves in on Saturday. Offer to help."
        val found = plan(text)!!
        assertEquals("Her sister Anu moves in on Saturday", found.plan.text)
        assertEquals(at("2026-12-26T09:00"), found.plan.remind)
        assertEquals("Saturday", text.substring(found.mark))
    }

    @Test
    fun theSoonestDayCounts() = assertEquals("Lunch tomorrow", plan("Party on 31 December. Lunch tomorrow.")?.plan?.text)

    @Test
    fun aDaySaidTwiceIsMarkedOnce() {
        val text = "Moves in on Saturday 26 December"
        assertEquals("Saturday 26 December", text.substring(plan(text)!!.mark))
    }

    @Test
    fun plainWordsAreNoDays() {
        listOf(
            "She sat with us", "Sun cream for the trip", "They wed in Goa", "Locker number is 218", "New job starts in January",
            "Album is from 1998", "Meet at 6", "Moved in last Saturday", "Married 12 March 1990", "",
        ).forEach { assertNull(it, plan(it)) }
    }

    @Test
    fun shortNamesCountWhereADayStands() {
        assertEquals(at("2026-12-26T09:00"), plan("Dinner on Sat")?.plan?.at)
        assertEquals(at("2026-12-27T17:00"), plan("Sun 5pm, the match")?.plan?.at)
    }

    @Test
    fun aDayThatWentByIsNotOffered() = assertNull(plan("Moves in on Saturday", at("2026-12-12T10:00")))

    @Test
    fun aDayCountsFromWhenItWasWritten() {
        val old = note("Vegetarian", at("2026-11-01T10:00"))
        val told = old.rewritten("Vegetarian. Moves in on Saturday", now)
        assertEquals(at("2026-12-26T09:00"), notePlan(told, now, zone)?.plan?.at)
        // Another word a week later must not move the day to the next Saturday.
        val later = at("2026-12-31T10:00")
        assertEquals(now, told.rewritten("Vegetarian. Moves in on Saturday with a cat", later).said)
        assertEquals(old.timestamp, told.timestamp)
    }

    @Test
    fun aDayWithAReminderIsNotOfferedAgain() {
        val one = note("Moves in on Saturday")
        fun ahead(vararg set: Reminder) = notesAhead(listOf(one), set.toList(), now, zone).map { it.first.id }
        assertEquals(listOf("n"), ahead())
        assertEquals(listOf("n"), ahead(Reminder("r", "Call Priya", at("2026-12-25T09:00"), "priya")))
        assertEquals(emptyList<String>(), ahead(Reminder("r", "Help Anu", at("2026-12-26T18:00"), "priya", sourceId = "n")))
        assertEquals(emptyList<String>(), ahead(Reminder("r", "Moves in on Saturday", 5, "priya", completedAt = 9)))
    }

    @Test
    fun daysFarAwayWait() = assertEquals(emptyList<Any>(), notesAhead(listOf(note("Birthday 12 March")), emptyList(), now, zone))

    @Test
    fun notesStandByDateWithTheNewestFirst() {
        val all =
            listOf(
                note("a", at("2026-12-03T09:00"), "a"), note("b", now, "b"), note("c", at("2026-12-12T09:00"), "c"),
                note("d", at("2026-11-21T09:00"), "d"), note("e", at("2025-12-24T09:00"), "e"), Note("f", "", "no date"),
            )
        assertEquals(
            listOf("Today" to "b", "This month" to "ca", "Earlier" to "def"),
            notesByTime(all, LocalDate.of(2026, 12, 24), zone).map { (title, group) -> title to group.joinToString("") { it.id } },
        )
        assertEquals(emptyList<Any>(), notesByTime(emptyList(), LocalDate.of(2026, 12, 24), zone))
    }

    @Test
    fun searchReadsWordsAndNames() {
        val all = listOf(note("Loves filter coffee", id = "a"), note("Coffee beans", id = "b", who = ""), note("Locker 218", id = "c", who = "mum"))
        fun found(query: String) = findNotes(all, query) { mapOf("priya" to "Priya Nair", "mum" to "Mum")[it] }.map { it.id }
        assertEquals(listOf("a", "b"), found("coffee "))
        assertEquals(listOf("a"), found("priya coffee"))
        assertEquals(listOf("c"), found("mum"))
        assertEquals(listOf("a", "b", "c"), found(" "))
        assertEquals(emptyList<String>(), found("tea"))
    }

    @Test
    fun aNoteDuringACallIsFromTheCall() {
        val call = listOf(Interaction("call-1", "priya", "Incoming call, 6m 0s", "", timestamp = now))
        assertTrue(fromCall(note("x", now + 7 * 60_000), call))
        assertFalse(fromCall(note("x", now + 9 * 60_000), call))
        assertFalse(fromCall(note("x", now - 1), call))
        assertFalse(fromCall(note("x", now + 1), listOf(call[0].copy(label = "Missed call"))))
    }
}
