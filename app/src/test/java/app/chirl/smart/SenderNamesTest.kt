package app.chirl.smart

import org.junit.Assert.assertEquals
import org.junit.Test

/** Samples are written by hand. None come from real messages or real senders. */
class SenderNamesTest {
    private fun name(number: String, vararg texts: String) = friendlySender(number, texts.toList())

    @Test
    fun usesTheNameTheTextsWrite() {
        assertEquals("Novabank", name("AD-NOVABK-T", "Rs.500 spent on Novabank Card XX4021"))
        assertEquals("City Power", name("VM-CITYPW-S", "Hello.", "City Power: your bill is ready"))
        assertEquals("Quikpy", name("QP-QUIKPY-T", "482913 is your Quikpy login OTP"))
    }

    @Test
    fun aNameMustSpellTheSender() {
        assertEquals("NOVABK", name("AD-NOVABK-T", "Metro Bank: your account is ready"))
        assertEquals("NOVABK", name("AD-NOVABK-T", "Never Opt Very Anxiously Before Killing"))
    }

    @Test
    fun withoutANameTheSenderIsReadable() {
        assertEquals("Fresho", name("JX-FRESHO-P", "40% off"))
        assertEquals("HDFCBK", name("VM-HDFCBK-S"))
    }

    @Test
    fun numbersStayNumbers() {
        assertEquals("+915555010199", name("+915555010199", "Novabank"))
        assertEquals("57575", name("57575", "Hello"))
        assertEquals("", name(""))
    }

    @Test
    fun oneSenderHasOneNameInAllItsTexts() {
        fun text(id: Int, from: String, body: String) =
            app.chirl.Interaction("$id", "", body, "", number = from, timestamp = 100L - id, incoming = true)
        val texts =
            listOf(
                text(1, "AD-NOVABK-T", "Rs.500.00 debited from A/c XX2231 to Corner Books via UPI."),
                text(2, "VM-NOVABK-S", "Rs.1,240.00 spent on Novabank Card XX4021 at Corner Books."),
                text(3, "VM-CITYPW-S", "Your bill is ready."),
            )
        assertEquals(mapOf("NOVABK" to "Novabank", "CITYPW" to "CITYPW"), senderNames(texts))
        assertEquals(listOf("Novabank account 2231", "Novabank card 4021"), ledger(texts, java.time.ZoneOffset.UTC).map { it.accountName() })
    }
}
