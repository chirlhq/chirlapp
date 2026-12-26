package app.chirl.smart

import app.chirl.Interaction
import app.chirl.Media
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownTest {
    // A Saturday.
    private val now = time("2026-12-26T12:00")
    private val number = "+915555010186"

    private fun time(at: String) = LocalDateTime.parse(at).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun call(label: String, at: String) =
        Interaction("call-$at", "", label, "", number, time(at), incoming = !label.startsWith("Outgoing"), missed = label == "Missed call", address = number)

    private fun text(from: String, body: String, at: String) = Interaction("sms-$at", "", body, "", from, time(at), incoming = true, address = from)

    private fun calls(vararg calls: Interaction) = knownCalls(calls.toList(), now, ZoneOffset.UTC)

    @Test
    fun missedCallsOfThisWeek() {
        val one = call("Missed call", "2026-12-26T11:32")
        val two = call("Missed call", "2026-12-22T16:20")
        val three = call("Declined call", "2026-12-21T16:20")
        assertEquals(Known("Called once this week", "You didn’t answer"), calls(one))
        assertEquals(Known("Called twice this week", "You didn’t answer either time"), calls(one, two))
        assertEquals(Known("Called 3 times this week", "You didn’t answer any of them"), calls(one, two, three))
    }

    @Test
    fun answeredCallsAndYourOwn() {
        assertEquals(Known("Called once this week", "You talked for 5 minutes"), calls(call("Incoming call, 5m 0s", "2026-12-26T09:00")))
        assertEquals(Known("Called twice this week", "Answered once"), calls(call("Incoming call, 5m 0s", "2026-12-26T09:00"), call("Missed call", "2026-12-25T09:00")))
        assertEquals(Known("You called once this week", "No answer"), calls(call("Outgoing call", "2026-12-26T09:00")))
        // Your call back does not hide that they called.
        assertEquals("Called once this week", calls(call("Outgoing call", "2026-12-26T09:00"), call("Missed call", "2026-12-25T09:00"))?.title)
    }

    @Test
    fun blockedCallsMadeNoSound() =
        assertEquals("Blocked, so your phone stayed quiet", calls(call("Blocked call", "2026-12-26T09:00"))?.detail)

    @Test
    fun olderCallsSayWhen() {
        assertEquals(Known("Called once", "You didn’t answer, last on 3 December"), calls(call("Missed call", "2026-12-03T09:00")))
        assertNull(calls())
    }

    @Test
    fun aTextNeverShowsItsCode() {
        val plain = text(number, "Reached the gate", "2026-12-26T09:00")
        assertEquals(Known("Texted you today", "“Reached the gate”"), knownText(listOf(plain), now, ZoneOffset.UTC))
        val code = plain.copy(label = "482913 is your code", code = findCode("482913 is your login OTP"))
        assertEquals("A code", knownText(listOf(code), now, ZoneOffset.UTC)?.detail)
        val photo = plain.copy(label = "Photo", caption = "", media = listOf(Media(1, "image/jpeg", null)))
        assertEquals("A photo or a file", knownText(listOf(photo), now, ZoneOffset.UTC)?.detail)
        assertNull(knownText(listOf(plain.copy(incoming = false)), now, ZoneOffset.UTC))
    }

    @Test
    fun findsTheTextThatNamesTheNumber() {
        val texts =
            listOf(
                text("AD-PARCEL-S", "Your rider Ravi, 55550 10186 is on the way.", "2026-12-26T11:00"),
                text("AD-PARCEL-S", "Order 0186 is packed.", "2026-12-26T10:00"),
                text(number, "Call me on 55550 10186", "2026-12-26T09:00"),
                text("+915555010100", "Try 55550 10186", "2025-12-26T09:00"),
            )
        val found = textsNaming(number, number, texts, now) { null }
        assertEquals(1, found.size)
        val written = findWritten(number, found, now)!!
        assertEquals(Known("In a text from Parcel", "“Your rider Ravi”"), knownWritten(written, now, ZoneOffset.UTC))
        assertTrue(textsNaming("121", "121", texts, now) { null }.isEmpty())
        assertTrue(textsNaming("", "", texts, now) { null }.isEmpty())
    }

    @Test
    fun saysHowOftenYouTalked() {
        val month = listOf("2026-12-24T09:00", "2026-12-12T09:00", "2026-12-02T09:00").map { call("Incoming call, 5m 0s", it) }
        assertEquals("Talked 3 times this month", talkedOften(month, now, ZoneOffset.UTC))
        assertEquals("Talked once this month", talkedOften(month.take(1) + call("Missed call", "2026-12-26T09:00"), now, ZoneOffset.UTC))
        // The same month of another year is not this month.
        assertEquals("Talked on 24 December 2025", talkedOften(listOf(call("Incoming call, 5m 0s", "2025-12-24T09:00")), now, ZoneOffset.UTC))
        assertNull(talkedOften(emptyList(), now, ZoneOffset.UTC))
    }

    @Test
    fun namesTheLongestTalk() {
        val long = call("Incoming call, 52m 0s", "2026-08-03T09:00")
        assertEquals("52 minutes in August", longestTalk(listOf(call("Missed call", "2026-12-26T09:00"), long), now, ZoneOffset.UTC))
        assertEquals("52 minutes on Tuesday", longestTalk(listOf(call("Incoming call, 52m 0s", "2026-12-22T09:00")), now, ZoneOffset.UTC))
        assertEquals("52 minutes in August 2025", longestTalk(listOf(call("Incoming call, 52m 0s", "2025-08-03T09:00")), now, ZoneOffset.UTC))
        assertNull(longestTalk(listOf(call("Missed call", "2026-12-26T09:00")), now, ZoneOffset.UTC))
        assertNull(longestTalk(emptyList(), now, ZoneOffset.UTC))
    }
}
