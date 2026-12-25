package app.chirl.smart

import app.chirl.Interaction
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpendingTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 24)

    private fun text(id: String, day: Int, body: String, from: String = "AD-NOVABK-S", month: Int = 12) =
        Interaction(
            id, "", body, "", from,
            LocalDate.of(2026, month, day).atTime(LocalTime.NOON).toInstant(zone).toEpochMilli(),
            incoming = true,
        )

    private fun paid(id: String, day: Int, minor: Long, account: String? = "4021", kind: MoneyKind = MoneyKind.Spent, currency: String = "INR", channel: Channel = Channel.Card, month: Int = 12) =
        Payment(text(id, day, "", month = month), MoneyText(kind, Amount(minor, currency), null, channel, null, account, null, null))

    @Test
    fun weeksStartOnTheFirstAndEndToday() {
        val all = listOf(paid("a", 2, 420_000), paid("b", 7, 100), paid("c", 24, 224_000), paid("old", 30, 9_900, month = 11))
        val result = spending(all, today, zone)
        assertEquals(listOf(1 to 7, 8 to 14, 15 to 21, 22 to 24), result.weeks.map { it.from to it.to })
        assertEquals(listOf(420_100L, 0L, 0L, 224_000L), result.weeks.map { it.spent.minor })
        assertEquals(644_100L, result.total.minor)
        assertEquals(3, result.texts)
    }

    @Test
    fun moneyThatCameInAndOtherCurrenciesAreNotSpent() {
        val all = listOf(paid("a", 2, 100), paid("b", 3, 200), paid("c", 4, 999, currency = "USD"), paid("d", 5, 5_000, kind = MoneyKind.Received))
        assertEquals(Amount(300, "INR"), spending(all, today, zone).total)
        assertEquals(Amount(0, "INR"), spending(emptyList(), today, zone).total)
    }

    @Test
    fun accountsAreNamedAndTheNewestIsFirst() {
        val all = listOf(paid("a", 2, 100), paid("b", 9, 200, account = "XX2231", channel = Channel.Upi), paid("c", 4, 1, account = null))
        assertEquals(listOf("NOVABK account 2231", "NOVABK card 4021"), accounts(all).map { it.name })
    }

    @Test
    fun aCouponHasATitleACodeAndAnEnd() {
        val offer = readOffer(text("o", 24, "Hello! 40% off vegetables with code GREEN40. Ends Sunday. T&C apply", "JX-FRESHO-P"), zone)!!
        assertEquals("40% off vegetables", offer.title)
        assertEquals("GREEN40", offer.code)
        assertEquals(LocalDate.of(2026, 12, 27), offer.ends)
        val other = readOffer(text("p", 24, "Buy two books, get one. Use code THIRDFREE till 31 December", "JD-KITABO-P"), zone)!!
        assertEquals("Buy two books, get one", other.title)
        assertEquals(LocalDate.of(2026, 12, 31), other.ends)
    }

    @Test
    fun aSaleWithoutACodeAndABankAreNotCoupons() {
        assertNull(readOffer(text("a", 24, "Flat 50% off, use the code at checkout", "JX-FRESHO-P"), zone))
        assertNull(readOffer(text("b", 24, "Rs 500 spent. Use code 482913 to log in", "AD-NOVABK-T"), zone))
    }

    @Test
    fun anEndedCouponIsLeftOut() {
        val now = today.atTime(LocalTime.NOON).toInstant(zone).toEpochMilli() + 1
        val ended = text("a", 20, "40% off with code GREEN40 till 22 December", "JX-FRESHO-P")
        val open = text("b", 20, "30% off with code GREEN30 till 26 December", "JX-MOREE-P")
        assertEquals(listOf("GREEN30"), offers(listOf(ended, open), now, zone).map { it.code })
    }

    @Test
    fun aTicketSaysHowSureTheSeatIs() {
        fun status(words: String) = readTrip("PNR 4125558890, Train 01234, 26-12-26, PUNE-MUMBAI, $words", "JM-RAILTK-S")?.status
        assertEquals("Booked", status("C2 41. Status: booked."))
        assertEquals("Waiting 12", status("GNWL 30/WL 12"))
        assertEquals("RAC 4", status("RAC 4"))
        assertEquals("Confirmed", status("CNF/C2/41"))
        assertNull(status("Dep 07:15"))
    }

    @Test
    fun earlierBillsComeFromTheSameSenderAndAccount() {
        fun bill(id: String, day: Int, month: Int) = paid(id, day, 100, kind = MoneyKind.Bill, month = month)
        val now = bill("now", 20, 12)
        val before = earlierBills(now, listOf(now, bill("oct", 20, 10), bill("nov", 20, 11), paid("p", 1, 5)))
        assertEquals(listOf("nov", "oct"), before.map { it.id })
        assertTrue(earlierBills(before.last(), before).isEmpty())
    }
}
