package dev.connect.app.smart

import dev.connect.app.Interaction
import dev.connect.app.Note
import dev.connect.app.Person
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 17)
    private var next = 0

    private fun at(text: String) =
        LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun text(body: String, from: String, time: String, person: String = "") =
        Interaction(
            "sms-ledger-${next++}", person, body, "", from, at(time), incoming = true,
        )

    private fun call(label: String, time: String, missed: Boolean = false, person: String = "") =
        Interaction("call-${next++}", person, label, "", "+15550100", at(time), missed = missed)

    private val paid = "A/c XX42 debited by Rs.850.00 at Cafe Blue via UPI. Ref 112233"

    @Test
    fun readsOnlyServicesAndNeverAFriend() {
        val list =
            ledger(
                listOf(
                    text(paid, "VM-HDFCBK-S", "2026-12-17T10:00"),
                    text("I paid Rs 200 for lunch from my account", "+919000001230", "2026-12-17T09:00"),
                    text(paid.replace("112233", "9"), "AX-HDFCBK", "2026-12-17T08:00", person = "p"),
                ),
                zone,
            )
        assertEquals(1, list.size)
        assertEquals("HDFCBK", list[0].sender)
        assertEquals(Amount(85000, "INR"), list[0].money.amount)
    }

    @Test
    fun aRepeatedTextCountsOnce() {
        val list =
            ledger(
                listOf(
                    text("$paid.", "VK-HDFCBK", "2026-12-17T10:05"),
                    text(paid, "VM-HDFCBK", "2026-12-17T10:00"),
                ),
                zone,
            )
        assertEquals(1, list.size)
    }

    @Test
    fun twoEqualPaymentsWithTheirOwnReferencesBothStay() {
        val list =
            ledger(
                listOf(
                    text(paid.replace("112233", "445566"), "HDFCBK", "2026-12-17T10:05"),
                    text(paid, "HDFCBK", "2026-12-17T10:00"),
                ),
                zone,
            )
        assertEquals(2, list.size)
    }

    @Test
    fun billsComeInOrderAndLeaveWhenPaidOrPast() {
        fun bill(amount: String, due: String, time: String) =
            text("Your card ending 42 bill of Rs $amount is due by $due", "HDFCBK", time)
        val list =
            ledger(
                listOf(
                    bill("900", "28 Dec 2026", "2026-12-16T10:00"),
                    bill("4280", "20 Dec 2026", "2026-12-15T10:00"),
                    bill("4280", "20 Dec 2026", "2026-12-10T10:00"),
                    bill("100", "1 Dec 2026", "2026-11-20T10:00"),
                ),
                zone,
            )
        val bills = list.bills(today, emptySet())
        assertEquals(listOf(428000L, 90000L), bills.map { it.money.amount!!.minor })
        assertEquals(1, list.bills(today, setOf(bills[0].id)).size)
    }

    @Test
    fun aCorrectionChangesOrRemovesOnlyThatText() {
        val list = ledger(listOf(text(paid, "HDFCBK", "2026-12-17T10:00")), zone)
        val id = list[0].id
        assertEquals(MoneyKind.Received, list.corrected(mapOf(id to "Received"))[0].money.kind)
        assertTrue(list.corrected(mapOf(id to "None")).isEmpty())
        assertEquals(list, list.corrected(mapOf(id to "Something new")))
    }

    @Test
    fun understandsPlainPhrases() {
        val april = Person("a", "April Shah", "+15550100")
        val texts =
            listOf(
                text(paid, "HDFCBK", "2026-12-17T10:00"),
                text(paid.replace("112233", "5"), "HDFCBK", "2026-12-16T10:00"),
            )
        val missed = call("Missed call", "2026-12-17T08:00", missed = true, person = "a")
        val out = call("Outgoing call", "2026-12-16T08:00", person = "a")
        val declined = call("Declined call", "2026-12-16T07:00")
        val all =
            Library(
                listOf(april),
                ledger(texts, zone),
                listOf(Note("n", "a", "Likes tea")),
                emptyList(),
                texts + missed + out + declined,
            )
        val now = at("2026-12-17T12:00")
        fun ask(words: String) = find(words, all, now, zone)
        assertEquals(1, ask("UPI payments today").payments.size)
        assertEquals(2, ask("upi payments").payments.size)
        assertEquals(listOf(missed), ask("Missed calls").events)
        assertEquals(listOf(missed), ask("missed calls from April").events)
        assertEquals(listOf(out), ask("outgoing calls").events)
        assertEquals(listOf(missed, declined), ask("incoming calls").events)
        assertEquals(listOf(april), ask("april").people)
        assertEquals(1, ask("tea").notes.size)
        assertEquals(2, ask("cafe").events.size)
        assertTrue(ask("nothing like this").empty)
        assertTrue(ask("  ").empty)
    }
}
