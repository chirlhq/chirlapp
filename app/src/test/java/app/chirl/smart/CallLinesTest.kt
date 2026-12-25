package app.chirl.smart

import app.chirl.Interaction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallLinesTest {
    // A Friday, 13:00.
    private val now = Instant.parse("2026-12-25T13:00:00Z").toEpochMilli()
    private val today = LocalDate.of(2026, 12, 25)
    private val hour = 3_600_000L
    private var next = 0

    private fun call(label: String, at: String, who: String = "akash", number: String = "415") =
        Interaction("call-${next++}", who, label, "", number, Instant.parse("${at}:00Z").toEpochMilli(), missed = label.startsWith("Missed"), incoming = !label.startsWith("Outgoing"), address = number)

    private fun text(body: String, at: String, mine: Boolean = false) =
        Interaction("sms-${next++}", "akash", body, "", "415", Instant.parse("${at}:00Z").toEpochMilli(), incoming = !mine, address = "415")

    private fun line(vararg calls: Interaction, dated: Boolean = false) = callSaid(calls.toList(), ZoneOffset.UTC, today.takeIf { dated }).words

    @Test
    fun underADayOnlyTheTimeIsSaid() {
        assertEquals("12:49, for 6 min", line(call("Outgoing call, 6m 0s", "2026-12-25T12:49")))
        assertEquals("10:15, for 40 sec", line(call("Incoming call, 0m 40s", "2026-12-25T10:15")))
        assertEquals("10:15, video for 3 min", line(call("Incoming video call, 2m 40s", "2026-12-25T10:15")))
        assertEquals("16:02, no answer", line(call("Outgoing call", "2026-12-24T16:02")))
        assertEquals("Missed at 20:40", line(call("Missed call", "2026-12-24T20:40")))
        assertEquals("Declined at 20:40", line(call("Declined call", "2026-12-24T20:40")))
    }

    @Test
    fun severalInARowAreOneLine() {
        val two = arrayOf(call("Missed call", "2026-12-25T12:32"), call("Missed call", "2026-12-25T12:30"))
        assertEquals(CallSaid("Missed twice", ", last at 12:32"), callSaid(two.toList(), ZoneOffset.UTC))
        assertEquals("Missed 3 times, last at 12:32", line(*two, two[1]))
        assertEquals("Tried twice, last at 16:02", line(call("Outgoing call", "2026-12-24T16:02"), call("Outgoing call", "2026-12-24T16:00")))
    }

    @Test
    fun withoutAHeadingTheDayIsSaid() {
        assertEquals("Missed on Wednesday, 20:40", line(call("Missed call", "2026-12-23T20:40"), dated = true))
        assertEquals("Missed yesterday, 20:40", line(call("Missed call", "2026-12-24T20:40"), dated = true))
        assertEquals("Missed at 12:32", line(call("Missed call", "2026-12-25T12:32"), dated = true))
        assertEquals("Yesterday, 18:20, for 4 min", line(call("Outgoing call, 4m 0s", "2026-12-24T18:20"), dated = true))
        assertEquals("3 December, 18:20, no answer", line(call("Outgoing call", "2026-12-03T18:20"), dated = true))
    }

    @Test
    fun aSearchSaysTheDayOfEveryCall() {
        val two = listOf(call("Missed call", "2026-12-25T12:32"), call("Missed call", "2026-12-25T12:30"))
        assertEquals("Missed twice, today at 12:32", callSaid(two, ZoneOffset.UTC, today, always = true).words)
        assertEquals("Missed today at 12:32", callSaid(two.take(1), ZoneOffset.UTC, today, always = true).words)
    }

    @Test
    fun aCallWaitsUntilYouReachThem() {
        val missed = call("Missed call", "2026-12-24T20:40")
        val theirs = call("Incoming call, 24m 0s", "2026-12-25T10:15")
        val tried = call("Outgoing call", "2026-12-25T10:20")
        val mine = call("Outgoing call, 1m 0s", "2026-12-25T10:30")
        assertEquals(listOf(listOf(missed)), notCalledBack(listOf(tried, theirs, missed), now))
        assertEquals(emptyList<Any>(), notCalledBack(listOf(mine, missed), now))
        // They rang again and you talked, so nothing on Activity waits.
        assertEquals(emptyList<Any>(), unanswered(listOf(theirs, missed), now))
        assertEquals(listOf(listOf(missed)), unanswered(listOf(tried, missed), now))
        assertEquals("a hidden number cannot be called", emptyList<Any>(), notCalledBack(listOf(call("Missed call", "2026-12-25T10:00", "", "")), now))
        assertEquals("older than a week", emptyList<Any>(), notCalledBack(listOf(call("Missed call", "2026-12-10T10:00")), now))
    }

    @Test
    fun aCallerIsOneRowHoweverOftenTheyTried() {
        val a = call("Missed call", "2026-12-25T12:32")
        val other = call("Missed call", "2026-12-25T12:31", "", "987")
        val b = call("Missed call", "2026-12-24T09:00")
        assertEquals(listOf(listOf(a, b), listOf(other)), notCalledBack(listOf(a, other, b), now))
    }

    @Test
    fun theirWordsSayWhyTheyCalled() {
        val missed = call("Missed call", "2026-12-25T12:32")
        val asked = text("Call me later", "2026-12-25T07:46")
        assertEquals(asked, wordsBefore(missed, listOf(missed, asked)))
        assertNull(wordsBefore(missed, listOf(missed, text("Old", "2026-12-24T07:46"))))
        assertNull(wordsBefore(missed, listOf(missed, text("Mine", "2026-12-25T11:46", mine = true))))
        assertEquals("Texted “Call me later” at 07:46.", lastBetween(missed, listOf(missed, asked), now, ZoneOffset.UTC))
        val talked = call("Incoming call, 24m 0s", "2026-12-25T10:15")
        assertEquals("You talked this morning for 24 minutes.", lastBetween(missed, listOf(missed, talked, asked), now, ZoneOffset.UTC))
        assertNull(lastBetween(missed, listOf(missed), now, ZoneOffset.UTC))
    }

    @Test
    fun aLongTextIsCutAtAWord() {
        assertEquals("Look at this", brief(" Look  at this "))
        assertEquals("Can you call me when you are…", brief("Can you call me when you are, please, at home"))
    }

    @Test
    fun thePanelHasThePeopleYouTalkTo() {
        fun talk(who: String, times: Int) = List(times) { call("Incoming call, 2m 0s", "2026-12-20T10:15", who) }
        val calls = talk("a", 1) + talk("b", 3) + talk("c", 2) + talk("", 9) + call("Missed call", "2026-12-20T10:15", "d")
        assertEquals(listOf("b", "c", "a"), closest(calls, now, emptySet()))
        assertEquals(listOf("a", "b"), closest(calls, now, setOf("a"), most = 2))
        assertEquals(emptyList<String>(), closest(calls, now + 90 * 24 * hour, emptySet()))
    }
}
