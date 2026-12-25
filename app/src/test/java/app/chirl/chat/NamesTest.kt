package app.chirl.chat

import app.chirl.Interaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NamesTest {
    @Test
    fun peopleAreListedAsSpoken() {
        assertEquals("Kabir", joinNames(listOf("Kabir")))
        assertEquals("Kabir and Priya", joinNames(listOf("Kabir", "Priya")))
        assertEquals("Kabir, Priya and Mum", joinNames(listOf("Kabir", "Priya", "Mum")))
    }

    @Test
    fun theLastTalkSaysHowLong() {
        val now = System.currentTimeMillis()
        val text = Interaction("sms-1", "p", "Hi", "", timestamp = now)
        val call = Interaction("call-1", "p", "Incoming call, 28m 4s", "", timestamp = now)
        assertEquals("Talked today, 28 min", lastLine(listOf(text, call)))
        assertEquals("Texted today", lastLine(listOf(text)))
        assertNull(lastLine(listOf(text.copy(id = "note-1"))))
    }

    @Test
    fun aCodeCountsDown() {
        assertEquals("4:12", clockLeft(252_000))
        assertEquals("0:00", clockLeft(-5))
        assertEquals("2 h", clockLeft(7_000_000))
    }
}
