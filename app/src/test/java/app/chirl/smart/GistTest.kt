package app.chirl.smart

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GistTest {
    private val zone = ZoneId.of("Europe/London")
    private fun epoch(s: String) = Instant.parse("${s}:00Z").toEpochMilli()
    private val sent = epoch("2026-12-16T14:00")

    private fun checkTime(s: String, expected: String?, from: Long = sent) {
        assertEquals(expected?.let(::epoch), whenSaid(s, from, zone))
    }

    @Test fun tomorrow() = checkTime("tomorrow at 6", "2026-12-17T18:00")
    @Test fun evening() = checkTime("6 pm", "2026-12-16T18:00")
    @Test fun military() = checkTime("18:30", "2026-12-16T18:30")
    @Test fun hinglish() = checkTime("kal 5 baje", "2026-12-17T17:00")
    @Test fun shortWeekdays() {
        checkTime("on Tues", "2026-12-22T09:00")
        checkTime("on Thurs", "2026-12-17T09:00")
    }
    @Test fun weekday() = checkTime("on Friday", "2026-12-18T09:00")
    @Test fun month() = checkTime("20 Dec", "2026-12-20T09:00")
    @Test fun duration() = checkTime("in 2 hours", "2026-12-16T16:00")
    @Test fun half() = checkTime("half past six", "2026-12-16T18:30")
    @Test fun night() = checkTime("at 8", "2026-12-16T20:00")
    @Test fun morning() = checkTime("at 8", "2026-12-16T08:00", epoch("2026-12-16T07:00"))
    @Test fun midnight() = checkTime("12 am", "2026-12-17T00:00")
    @Test fun zero() = checkTime("00:00", "2026-12-17T00:00")
    @Test fun noon() = checkTime("12 pm", "2026-12-17T12:00")
    @Test fun exact() = checkTime("2 pm", "2026-12-17T14:00")
    @Test fun past() = checkTime("today at 10 am", null)
    @Test fun yesterday() = checkTime("yesterday at 6", null)
    @Test fun oldDate() = checkTime("20 Dec 2025", null)
    @Test fun invalidDate() = checkTime("31 Feb", null)
    @Test fun vague() = checkTime("later or soon", null)
    @Test fun may() = checkTime("I may go", null)
    @Test fun sunny() = checkTime("sunny day", null)
    @Test fun second() = checkTime("the second one", null)
    @Test fun price() = checkTime("it costs ₹500 or $6", null)
    @Test fun phone() = checkTime("call +91 98765 43210", null)
    @Test fun version() = checkTime("version 3.30", null)

    @Test fun springDay() = checkTime("tomorrow", "2026-03-29T08:00", epoch("2026-03-28T12:00"))
    @Test fun springHours() = checkTime("in 2 hours", "2026-03-29T02:30", epoch("2026-03-29T00:30"))
    @Test fun autumnOverlap() = checkTime("01:30", "2026-10-25T01:30", epoch("2026-10-25T00:45"))

    private fun line(s: String, mine: Boolean = false) = Line(mine, s, sent)
    private fun note(s: String) = gist(listOf(line(s)), zone)

    @Test fun empty() = assertNull(gist(emptyList(), zone))
    @Test fun emoji() = assertNull(gist(List(20) { line("🙂") }, zone))
    @Test fun short() = assertNull(gist(List(3) { line("sounds good") }, zone))
    @Test fun oneLine() = assertNull(note("This is a single line with more than twelve words in it today"))
    @Test fun otp() = assertNull(note("Send OTP 482016"))
    @Test fun card() = assertNull(note("Pay 4111 1111 1111 1111"))
    @Test fun account() = assertNull(note("Send to account number 12345678"))
    @Test fun link() = assertNull(note("Meet at https://example.com"))
    @Test fun noVerb() = assertNull(note("Tomorrow at 6"))
    @Test fun verb() = assertEquals(1, note("Leave tomorrow")!!.plans.size)
    @Test fun duplicate() = assertEquals(1, note("Bring milk. Bring milk.")!!.plans.size)
    @Test fun cancelled() = assertNull(note("Meet tomorrow. Cancel."))
    @Test fun cannot() = assertNull(gist(listOf(line("Meet tomorrow"), line("Can't make it", true)), zone))
    @Test fun nahi() = assertNull(gist(listOf(line("Kal milte"), line("nahi ho payega")), zone))

    @Test fun source() {
        val result = gist(listOf(line("Hello"), line("Kal 5 baje milte")), zone)!!
        assertEquals(Plan("Kal 5 baje milte", epoch("2026-12-17T17:00"), 1), result.plans.single())
    }

    @Test fun cancellationKeepsElapsedAndNewPlans() {
        val lines = listOf(line("Call at 3"), line("Meet tomorrow"), Line(false, "cancel", sent + 7200000), line("Pay rent"))
        assertEquals(listOf(0, 3), gist(lines, zone)!!.plans.map { it.source })
    }

    @Test fun replies() {
        val lines = listOf(line("Where?"), line("Meet here?", true), line("When? Why?"))
        assertEquals(listOf("When?", "Why?"), gist(lines, zone)!!.questions)
    }

    @Test fun aRequestIsSaidOnce() {
        val said = gist(listOf(line("Can you bring milk? Can we meet tomorrow at 5 pm? Pay rent.")), zone)!!.saidOnce()
        assertEquals(listOf("Can we meet tomorrow at 5 pm?", "Pay rent."), said.plans.map { it.text })
        assertEquals(listOf("Can you bring milk?"), said.questions)
    }

    @Test fun order() {
        val lines = listOf(line("Hi! Bring milk. Send receipts."))
        assertEquals(listOf("Bring milk.", "Send receipts."), gist(lines, zone, 2)!!.sentences)
        assertEquals(emptyList<String>(), gist(lines, zone, 0)!!.sentences)
    }

    @Test fun frequency() {
        val lines = listOf(line("It is in the bag"), line("Blue fabric looks nice"), line("Blue fabric is here now"))
        assertEquals(listOf("Blue fabric is here now"), gist(lines, zone, 1)!!.sentences)
    }

    @Test fun tiesKeepTheFirstSentence() {
        val lines = listOf(line("Bring milk."), line("Pay rent."))
        assertEquals(listOf("Bring milk."), gist(lines, zone, 1)!!.sentences)
    }

    @Test fun duplicatesKeepTheirFirstPosition() {
        val result = note("Bring milk. Pay rent. Bring milk.")!!
        assertEquals(listOf("Bring milk.", "Pay rent."), result.plans.map { it.text })
        assertEquals(result.plans.map { it.text }, result.sentences)
    }

    @Test fun longNote() {
        val text = note("Bring " + "apples ".repeat(50000))!!.sentences.single()
        assertEquals("Bring " + "apples ".repeat(18) + "apples…", text)
    }

    @Test fun manyLines() {
        val lines = List(2000) { line("Send the draft number $it tomorrow") }
        assertEquals(2000, gist(lines, zone)!!.plans.size)
    }
}
