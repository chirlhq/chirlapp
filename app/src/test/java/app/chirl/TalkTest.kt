package app.chirl

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TalkTest {
    @Test
    fun readsHowLongACallWas() {
        assertEquals(372L, talkSeconds("Outgoing call, 6m 12s"))
        assertNull(talkSeconds("Missed call"))
        assertEquals("Talked for 6 minutes", callWords("Outgoing call, 6m 12s"))
        assertEquals("Talked for 1 second", callWords("Incoming call, 0m 1s"))
        assertEquals("Video call for 2 minutes", callWords("Incoming video call, 2m 0s"))
        assertEquals("No answer", callWords("Outgoing call"))
        assertEquals("Missed call", callWords("Missed call"))
    }

    @Test
    fun namesADayInASentence() {
        val today = LocalDate.of(2026, 12, 25)
        assertEquals("today", dayWords(today, today))
        assertEquals("yesterday", dayWords(today.minusDays(1), today))
        assertEquals("Sunday", dayWords(LocalDate.of(2026, 12, 20), today))
        assertEquals("on 18 December", dayWords(LocalDate.of(2026, 12, 18), today))
        assertEquals("on 3 May 2025", dayWords(LocalDate.of(2025, 5, 3), today))
    }
}
