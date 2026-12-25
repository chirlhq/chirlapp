package app.chirl.phone

import android.provider.CallLog.Calls
import org.junit.Assert.*
import org.junit.Test

class CallStoryTest {
    @Test
    fun callsSayWhatHappened() {
        assertEquals("You talked for 6 minutes", talkWords(Calls.INCOMING_TYPE, 370))
        assertEquals("You talked for a minute", talkWords(Calls.OUTGOING_TYPE, 89))
        assertEquals("You talked for 1 second", talkWords(Calls.OUTGOING_TYPE, 1))
        assertEquals("You called, no answer", talkWords(Calls.OUTGOING_TYPE, 0))
        assertEquals("Missed call", talkWords(Calls.MISSED_TYPE, 0))
    }

    @Test
    fun shortNamesStillSayWho() {
        assertEquals("Riya", shortName("Riya Shah"))
        assertEquals("Dr Mehta", shortName("Dr Mehta"))
        assertEquals("A. Khan", shortName("A. Khan"))
        assertEquals("Mum", shortName("Mum"))
    }
}
