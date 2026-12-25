package app.chirl.phone

import android.provider.CallLog.Calls
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class CallStoryTest {
    private val now = java.time.Instant.parse("2026-12-24T15:00:00Z").toEpochMilli()

    private fun at(time: String) = java.time.Instant.parse(time + ":00Z").toEpochMilli()

    private fun missed(time: String) = Moment.Talk("Missed call", End.Missed, at(time))

    private fun tried(time: String) = Moment.Talk("You called, no answer", End.Tried, at(time))

    private fun talked(time: String) = Moment.Talk("You talked for 15 minutes", End.Other, at(time))

    private fun text(time: String, mine: Boolean = false) = Moment.Text("Call me later", mine, at(time))

    private fun why(
        vararg events: Moment,
        note: Moment.Memo? = null,
        incoming: Boolean = true,
        saved: Boolean = true,
        known: Boolean = true,
    ) = reasons(story(events.toList(), note, 0, known), incoming, saved, now, ZoneOffset.UTC)

    @Test
    fun aCallAfterAMissedOneIsAnotherTry() {
        assertEquals(
            listOf(
                Reason(Mark.Missed, "Trying again", "You missed them at 12:32"),
                Reason(Mark.Text, "“Call me later”", "Texted today, 07:46"),
            ),
            why(text("2026-12-24T07:46"), missed("2026-12-24T12:32"), talked("2026-12-20T10:57")),
        )
        assertEquals("You missed them yesterday, 21:10", why(missed("2026-12-23T21:10"))[0].detail)
    }

    @Test
    fun missedCallsInARowAreCountedAcrossTexts() =
        assertEquals(
            Reason(Mark.Missed, "Trying again", "You missed 3 calls, the last at 14:00"),
            why(
                missed("2026-12-24T14:00"), text("2026-12-24T13:00"), missed("2026-12-24T12:00"),
                missed("2026-12-24T11:00"), talked("2026-12-24T10:00"), missed("2026-12-24T09:00"),
            )[0],
        )

    @Test
    fun aCallAfterYoursIsACallBack() =
        assertEquals(
            Reason(Mark.Call, "Calling you back", "You tried them at 11:05"),
            why(missed("2026-12-24T09:00"), tried("2026-12-24T11:05"))[0],
        )

    @Test
    fun anOldCallOrYourOwnCallIsOnlyHistory() {
        assertEquals(Reason(Mark.Missed, "Missed call", "Monday, 12:32"), why(missed("2026-12-21T12:32"))[0])
        assertEquals(
            Reason(Mark.Missed, "Missed call", "Today, 12:32"),
            why(missed("2026-12-24T12:32"), incoming = false)[0],
        )
        assertEquals("1 Dec 2026", why(talked("2026-12-01T10:57"))[0].detail)
    }

    @Test
    fun aNoteComesBeforeTheLastText() =
        assertEquals(
            listOf(Mark.Call, Mark.Note, Mark.Text),
            why(
                    talked("2026-12-20T10:57"), text("2026-12-24T07:46", true),
                    note = Moment.Memo("Ask about the keys", at("2026-12-20T11:00")),
                )
                .map { it.mark },
        )

    @Test
    fun newIsSaidOnlyWhenTheHistoryWasRead() {
        assertEquals("New number", why(saved = false).single().title)
        assertEquals(emptyList<Reason>(), why(saved = false, known = false))
        assertEquals(emptyList<Reason>(), why())
        assertEquals(emptyList<Reason>(), why(saved = false, incoming = false))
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
