package app.chirl.smart

import app.chirl.Interaction
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Samples are written by hand. Every bank, card and amount here is made up. */
class CardDuesTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 20)
    private var next = 0

    private fun text(body: String, time: String, from: String = "JM-NOVABK-S") =
        Interaction(
            "sms-due-${next++}", "", body, "", from,
            LocalDateTime.parse(time).atZone(zone).toInstant().toEpochMilli(), incoming = true,
        )

    private fun dues(vararg texts: Interaction) = cardDues(ledger(texts.toList(), zone), today)

    private val statement =
        "Your NovaBank Credit Card XX4411 statement is ready. Total amount due Rs. 12,450.00, minimum due Rs. 620.00, due on 05-01-2027."

    @Test
    fun showsEachCardOnceFromItsNewestStatement() {
        val list =
            dues(
                text(statement, "2026-12-18T09:00"),
                text(statement.replace("12,450.00", "8,100.00").replace("05-01-2027", "05-12-2026"), "2026-11-18T09:00"),
                text("Credit Card XX7788 total due Rs 3,200.00 min due Rs 160.00 due by 28 Dec", "2026-12-15T09:00", "AX-QUIKBK"),
            )
        assertEquals(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 5)), list.map { it.money.due })
        assertEquals(Amount(1245000, "INR"), list[1].money.amount)
    }

    @Test
    fun aPaymentForThatCardClearsIt() {
        val list =
            dues(
                text(statement, "2026-12-18T09:00"),
                text("Payment of Rs 12,450.00 received towards your NovaBank Credit Card XX4411. Thank you.", "2026-12-19T12:00"),
            )
        assertEquals(emptyList<Payment>(), list)
    }

    @Test
    fun anUnpaidCardStaysForAFewDaysAfterItsDueDate() {
        val late = statement.replace("05-01-2027", "18-12-2026")
        assertEquals(1, dues(text(late, "2026-11-28T09:00")).size)
        assertEquals(0, dues(text(statement.replace("05-01-2027", "10-12-2026"), "2026-11-20T09:00")).size)
    }
}
