package app.chirl.smart

import app.chirl.Interaction
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRulesTest {
    private val zone = ZoneOffset.UTC
    // A Thursday.
    private val noon = LocalDateTime.of(2026, 12, 24, 12, 0)
    private val now = noon.toInstant(zone).toEpochMilli()
    private val minute = 60_000L

    private fun text(body: String, ago: Long, mine: Boolean = false, person: String = "priya", address: String = "1") =
        Interaction("sms-$body$ago", person, body, "", address, now - ago * minute, incoming = !mine, address = address)

    @Test
    fun textsCloseTogetherAreOneThought() {
        val first = text("Yes", 6)
        assertTrue(goesOn(first, text("Table booked", 5)))
        assertFalse(goesOn(first, text("Great", 5, mine = true)))
        assertFalse(goesOn(text("Yes", 60), text("Later", 5)))
        assertFalse(goesOn(first, null))
        assertFalse(goesOn(first.copy(failed = true), text("Table booked", 5)))
        assertFalse(goesOn(first, text("Table booked", 5).copy(id = "call-1")))
    }

    @Test
    fun aTimeThatWasAgreedCanBeKept() {
        val plan = chatPlan(listOf(text("Yes, see you there", 2), text("Dinner on Friday at 8?", 20, mine = true)), now, zone)
        assertEquals("Dinner on Friday at 8?", plan?.text)
        assertTrue(plan!!.at > now)
    }

    @Test
    fun noPlanBeforeTheyAnswerOrFromStrangersOrLongAgo() {
        val ask = text("Dinner on Friday at 8?", 20, mine = true)
        assertNull(chatPlan(listOf(ask), now, zone))
        assertNull(chatPlan(listOf(text("Meet at 8 tomorrow", 2, person = "")), now, zone))
        assertNull(chatPlan(listOf(text("Meet at 8 tomorrow", 3 * 24 * 60)), now, zone))
        assertNull(chatPlan(emptyList(), now, zone))
    }

    @Test
    fun laterIsNeverTooSoon() {
        assertEquals(listOf("Tonight", "Tomorrow morning"), laterChoices(noon).map { it.name })
        assertEquals(listOf("Tomorrow morning", "Tomorrow evening"), laterChoices(noon.withHour(19).withMinute(45)).map { it.name })
        assertEquals(listOf("This morning", "Tonight"), laterChoices(noon.withHour(1)).map { it.name })
        assertEquals(noon.toLocalDate().plusDays(1).atTime(9, 0), laterChoices(noon)[1].at)
    }

    @Test
    fun thoseYouWriteToMostComeFirst() {
        val texts =
            List(3) { text("a", it + 1L, mine = true, address = "1") } + List(2) { text("b", it + 1L, mine = true, address = "2") } +
                text("once", 1, mine = true, address = "3") + List(5) { text("theirs", it + 1L, address = "4") }
        assertEquals(listOf("1", "2"), writtenMost(texts, now))
    }

    @Test
    fun aRowSaysItShort() {
        val spent = readMoney("Rs.1,240.00 spent on Novabank Card XX4021 at Green Leaf Grocers on 24-12-26.", "AD-NOVABK-T", now, zone)!!
        assertEquals("₹1,240 spent at Green Leaf Grocers", moneyLine(spent))
        val body = "482913 is your Quikpy login OTP. Valid for 10 minutes."
        assertEquals("482 913 is your login code", codeLine(findCode(body)!!, body))
        assertEquals("482 913 is your code", codeLine(Code("482913"), "Hello"))
    }

    @Test
    fun offersThatEndedAreFound() {
        fun offer(body: String, daysAgo: Long) = text(body, daysAgo * 24 * 60, person = "").copy(number = "JX-FRESHO-P")
        val over = offer("40% off vegetables with code GREEN40. Ends 20 December", 10)
        val still = offer("Buy two, get one free till 31 December", 2)
        val open = offer("Weekday tickets at a lower price. Book now and save.", 5)
        assertEquals(listOf(over), ended(listOf(over, still, open), noon.toLocalDate(), zone))
        assertNull(readOffer(still, zone)!!.code)
        assertNotNull(readOffer(over, zone))
        assertNull(readOffer(open, zone))
    }
}
