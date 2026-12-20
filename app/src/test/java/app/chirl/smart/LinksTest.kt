package app.chirl.smart

import org.junit.Assert.assertEquals
import org.junit.Test

/** Samples are written by hand. None come from real messages. */
class LinksTest {
    private fun targets(text: String) = findLinks(text).map { it.target }

    @Test
    fun findsAddresses() {
        assertEquals(listOf("https://example.com/track/123"), targets("Track it at https://example.com/track/123."))
        assertEquals(listOf("https://www.novabank.in"), targets("Visit www.novabank.in, or call us"))
        assertEquals(listOf("https://bit.ly/3xYz"), targets("Offer ends today bit.ly/3xYz"))
        assertEquals(listOf("mailto:help@example.com"), targets("Write to help@example.com."))
        assertEquals(listOf("https://quikpay.co.in/kyc"), targets("Update KYC: quikpay.co.in/kyc"))
    }

    @Test
    fun leavesMoneyAndAccountsAlone() {
        assertEquals(emptyList<String>(), targets("Rs.2,499.00 debited from A/c XX1234 on 12.12.26"))
        assertEquals(emptyList<String>(), targets("See you at 5.30, ok?"))
        assertEquals(emptyList<String>(), targets("Version 0.9.16 is out"))
    }

    @Test
    fun rangeCoversOnlyTheAddress() {
        val text = "Go to example.com."
        val link = findLinks(text).single()
        assertEquals("example.com", text.substring(link.range))
    }
}
