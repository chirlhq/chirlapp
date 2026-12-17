package dev.connect.app.phone

import android.provider.CallLog.Calls
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class CallStoryTest {
    private fun missed(at: Long) = Moment.Talk("Missed call", true, at)

    private fun text(at: Long) = Moment.Text("t$at", false, at)

    @Test
    fun newestIsLastAndTheNoteStaysNextToTheCall() {
        val note = Moment.Memo("Ask about the rent", 1)
        assertEquals(listOf(text(5), text(9), note), story(listOf(text(9), text(5)), note, 0).moments)
    }

    @Test
    fun onlyTheLatestAreKept() =
        assertEquals((8L..10L).map(::text), story((1L..10L).map(::text), null, 0).moments)

    @Test
    fun theLastTextStaysWhenManyCallsFollowedIt() {
        val calls = (5L..9L).map { Moment.Talk("You talked for a minute", false, it) }
        assertEquals(listOf(text(2), calls[3], calls[4]), story(calls + text(1) + text(2), null, 0).moments)
    }

    @Test
    fun missedCallsInARowAreOneLine() {
        val result = story(listOf(missed(1), text(2), missed(3), missed(4), missed(5)), null, 0)
        assertEquals(listOf(missed(1), text(2), Moment.Talk("3 missed calls", true, 5)), result.moments)
    }

    @Test
    fun callsSayWhatHappened() {
        assertEquals("You talked for 6 minutes", talkWords(Calls.INCOMING_TYPE, 370))
        assertEquals("You talked for a minute", talkWords(Calls.OUTGOING_TYPE, 89))
        assertEquals("You talked for 1 second", talkWords(Calls.OUTGOING_TYPE, 1))
        assertEquals("You called, no answer", talkWords(Calls.OUTGOING_TYPE, 0))
        assertEquals("Missed call", talkWords(Calls.MISSED_TYPE, 0))
    }

    @Test
    fun lastSpokeUsesCalendarDays() {
        val today = LocalDate.of(2026, 12, 17)
        fun said(date: String) =
            spokeWords(java.time.Instant.parse(date + "T23:30:00Z").toEpochMilli(), today, ZoneOffset.UTC)
        assertEquals("Last spoke today", said("2026-12-17"))
        assertEquals("Last spoke yesterday", said("2026-12-16"))
        assertEquals("Last spoke 12 days ago", said("2026-12-05"))
        assertEquals("Last spoke 3 months ago", said("2026-09-10"))
        assertNull(spokeWords(0, today, ZoneOffset.UTC))
    }

    @Test
    fun shortNamesStillSayWho() {
        assertEquals("Riya", shortName("Riya Shah"))
        assertEquals("Dr Mehta", shortName("Dr Mehta"))
        assertEquals("A. Khan", shortName("A. Khan"))
        assertEquals("Mum", shortName("Mum"))
    }
}
