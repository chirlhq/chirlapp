package app.chirl.smart

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class QueryTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun time(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun read(text: String) = readQuery(text, time("2026-12-16"), zone)

    @Test fun `missed calls`() {
        val expected = Query(Topic.MissedCalls, false, null, null, listOf())
        assertEquals(expected, read("missed calls"))
    }

    @Test fun `missed calls yesterday`() {
        val expected = Query(Topic.MissedCalls, false, time("2026-12-15"), time("2026-12-16"), listOf())
        assertEquals(expected, read("missed calls yesterday"))
    }

    @Test fun `upi payments today`() {
        val expected = Query(Topic.Payments, true, time("2026-12-16"), time("2026-12-17"), listOf())
        assertEquals(expected, read("upi payments today"))
    }

    @Test fun `calls from riya last week`() {
        val expected = Query(Topic.Calls, false, time("2026-12-07"), time("2026-12-14"), listOf("riya"))
        assertEquals(expected, read("calls from riya last week"))
    }

    @Test fun `messages from bank in december`() {
        val expected = Query(Topic.Messages, false, time("2026-12-01"), time("2027-01-01"), listOf("bank"))
        assertEquals(expected, read("messages from bank in december"))
    }

    @Test fun `photos from akash`() {
        val expected = Query(Topic.Photos, false, null, null, listOf("akash"))
        assertEquals(expected, read("photos from akash"))
    }

    @Test fun `bills this month`() {
        val expected = Query(Topic.Bills, false, time("2026-12-01"), time("2027-01-01"), listOf())
        assertEquals(expected, read("bills this month"))
    }

    @Test fun `unread`() {
        val expected = Query(Topic.UnreadMessages, false, null, null, listOf())
        assertEquals(expected, read("unread"))
    }

    @Test fun `spent this month`() {
        val expected = Query(Topic.MoneySpent, false, time("2026-12-01"), time("2027-01-01"), listOf())
        assertEquals(expected, read("spent this month"))
    }

    @Test fun `money received last month`() {
        val expected = Query(Topic.MoneyReceived, false, time("2026-11-01"), time("2026-12-01"), listOf())
        assertEquals(expected, read("money received last month"))
    }

    @Test fun `akash`() {
        val expected = Query(null, false, null, null, listOf("akash"))
        assertEquals(expected, read("akash"))
    }

    @Test fun `98765`() {
        val expected = Query(null, false, null, null, listOf("98765"))
        assertEquals(expected, read("98765"))
    }

    @Test fun `calls on monday`() {
        val expected = Query(Topic.Calls, false, time("2026-12-14"), time("2026-12-15"), listOf())
        assertEquals(expected, read("calls on monday"))
    }

    @Test fun `last 7 days payments`() {
        val expected = Query(Topic.Payments, false, time("2026-12-10"), time("2026-12-17"), listOf())
        assertEquals(expected, read("last 7 days payments"))
    }

    @Test fun `5 dec`() {
        val expected = Query(null, false, time("2026-12-05"), time("2026-12-06"), listOf())
        assertEquals(expected, read("5 dec"))
    }

    @Test fun `call me maybe`() {
        val expected = Query(null, false, null, null, listOf("call", "me", "maybe"))
        assertEquals(expected, read("call me maybe"))
    }

    @Test fun `bill`() {
        val expected = Query(null, false, null, null, listOf("bill"))
        assertEquals(expected, read("bill"))
    }

    @Test fun `show me all my notes`() {
        val expected = Query(Topic.Notes, false, null, null, listOf())
        assertEquals(expected, read("show me all my notes"))
    }

    @Test fun `outgoing calls to Bob`() {
        val expected = Query(Topic.OutgoingCalls, false, null, null, listOf("bob"))
        assertEquals(expected, read("outgoing calls to Bob"))
    }

    @Test fun `incoming calls`() {
        val expected = Query(Topic.IncomingCalls, false, null, null, listOf())
        assertEquals(expected, read("incoming calls"))
    }

    @Test fun `unread messages by A`() {
        val expected = Query(Topic.UnreadMessages, false, null, null, listOf("a"))
        assertEquals(expected, read("unread messages by A"))
    }

    @Test fun `codes`() {
        val expected = Query(Topic.Codes, false, null, null, listOf())
        assertEquals(expected, read("codes"))
    }

    @Test fun `reminders`() {
        val expected = Query(Topic.Reminders, false, null, null, listOf())
        assertEquals(expected, read("reminders"))
    }

    @Test fun `birthdays`() {
        val expected = Query(Topic.Birthdays, false, null, null, listOf())
        assertEquals(expected, read("birthdays"))
    }

    @Test fun `this week`() {
        val expected = Query(null, false, time("2026-12-14"), time("2026-12-21"), listOf())
        assertEquals(expected, read("this week"))
    }

    @Test fun `on sunday`() {
        val expected = Query(null, false, time("2026-12-13"), time("2026-12-14"), listOf())
        assertEquals(expected, read("on sunday"))
    }

    @Test fun `my friend`() {
        val expected = Query(null, false, null, null, listOf("my", "friend"))
        assertEquals(expected, read("my friend"))
    }

    @Test fun `message`() {
        val expected = Query(null, false, null, null, listOf("message"))
        assertEquals(expected, read("message"))
    }

    @Test fun `money spent with Sam`() {
        val expected = Query(Topic.MoneySpent, false, null, null, listOf("sam"))
        assertEquals(expected, read("money spent with Sam"))
    }

    @Test fun `today lunch`() {
        val expected = Query(null, false, time("2026-12-16"), time("2026-12-17"), listOf("lunch"))
        assertEquals(expected, read("today lunch"))
    }

    @Test fun `UPI spent`() {
        val expected = Query(Topic.MoneySpent, true, null, null, listOf())
        assertEquals(expected, read("UPI spent"))
    }

    @Test fun `blank`() {
        val expected = Query(null, false, null, null, listOf())
        assertEquals(expected, read("  "))
    }

    @Test fun `in january`() {
        val expected = Query(null, false, time("2026-01-01"), time("2026-02-01"), listOf())
        assertEquals(expected, read("in january"))
    }
}

class AskedTest {
    private val now = java.time.Instant.parse("2026-12-25T11:00:00Z").toEpochMilli()

    private fun asked(text: String) = asked(text, now, java.time.ZoneOffset.UTC).map { it.label to it.rest }

    @org.junit.Test
    fun eachPieceOfAQuestionCanBeTakenAway() {
        org.junit.Assert.assertEquals(listOf("Missed calls" to "this week", "Since Monday" to "missed calls"), asked("missed calls this week"))
        org.junit.Assert.assertEquals(listOf("UPI payments" to "today", "Today" to "UPI payments"), asked("UPI payments today"))
        org.junit.Assert.assertEquals(listOf("Photos" to "from Priya", "“Priya”" to "texts from with photos"), asked("texts from Priya with photos"))
        org.junit.Assert.assertEquals(listOf("Today" to ""), asked("today"))
        org.junit.Assert.assertEquals(emptyList<Any>(), asked("Priya"))
    }
}
