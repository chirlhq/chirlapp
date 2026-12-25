package app.chirl.smart

import org.junit.Assert.*
import org.junit.Test

class WrittenTest {
    private val number = "+919800000001"
    private val now = 1_780_000_000_000L
    private val hour = 3_600_000L

    private fun got(body: String, sender: String = "JM-SHOPIX-S", name: String? = null, ago: Long = hour) = Arrived(sender, name, body, now - ago)

    private fun find(vararg texts: Arrived) = findWritten(number, texts.toList(), now)

    @Test
    fun aNumberIsFoundHoweverItIsWritten() {
        for (form in listOf("9800000001", "+919800000001", "+91 98000 00001", "09800000001", "98000-00001", "0091 9800000001", "(+91) 98000.00001", "919800000001"))
            assertNotNull(form, numberIn("Call $form now", number))
        assertNotNull(numberIn("Call 9800000001.", "9800000001"))
        assertNotNull(numberIn("Call +91 9800000001.", "9800000001"))
    }

    @Test
    fun otherDigitsAreNotTheNumber() {
        for (form in listOf("98000000012", "19800000001", "+44 9800000001", "+1 9800000001", "980000000", "Order 77-9800000002"))
            assertNull(form, numberIn("Call $form now", number))
        assertNull(numberIn("Pay 1234 today", "1234"))
        assertNull(numberIn("", number))
        assertNull(numberIn("Call me", ""))
    }

    @Test
    fun aDeliveryTextMayBeTheDriver() {
        val found = find(got("Your order is out for delivery. Ravi will bring your desk lamp, call him on 98000 00001."))!!
        assertEquals("May be your Shopix driver", writtenTitle(found))
        assertEquals("Ravi will bring your desk lamp", found.quote)
    }

    @Test
    fun aDriverComesOnTheDay() {
        val body = "Out for delivery: desk lamp will arrive today. Driver 9800000001"
        assertTrue(find(got(body))!!.driver)
        assertFalse(find(got(body, ago = 5 * 24 * hour))!!.driver)
        assertFalse(find(got("Your order was delivered by 9800000001"))!!.driver)
    }

    @Test
    fun otherTextsOnlySayWhereItStands() {
        assertEquals("In a text from Novabank", writtenTitle(find(got("Your manager can be reached at 9800000001", "VM-NOVABANK-S"))!!))
        assertEquals("Priya sent you this number", writtenTitle(find(got("The plumber is 9800000001", "+919800000002", "Priya Nair"))!!))
        assertEquals("In a text you got", writtenTitle(find(got("The plumber is 9800000001", "+919800000002"))!!))
    }

    @Test
    fun theNewestTextWins() =
        assertEquals("AX-NOVABANK-S", find(got("Ask 9800000001", ago = 9 * hour), got("Ask 9800000001", "AX-NOVABANK-S"))!!.text.sender)

    @Test
    fun aScamDoesNotMakeItsNumberLookHonest() =
        assertNull(
            find(got("Your electricity will be disconnected tonight. Call the officer immediately on 9800000001", "+919800000077"))
        )

    @Test
    fun aCodeIsNeverQuoted() {
        val found = find(got("482913 is your delivery OTP. Give it to your driver on 9800000001."))!!
        assertNull(found.quote)
    }

    @Test
    fun aQuoteIsShortOrLeftOut() {
        assertNull(find(got("Driver: 9800000001"))!!.quote)
        assertTrue(find(got("word ".repeat(60) + "9800000001"))!!.quote!!.length <= 91)
    }

    @Test
    fun repliesReadAsOne() {
        assertEquals("Ravi from Shopix I have your lamp", replyWords(listOf("Ravi from Shopix ", "I have\n your lamp")))
        assertNull(replyWords(emptyList()))
        assertNull(replyWords(listOf(" ")))
        assertNull(replyWords(listOf("482913 is your OTP")))
        assertTrue(replyWords(listOf("word ".repeat(80)))!!.length <= 121)
    }

    @Test
    fun sendersReadAsNames() {
        assertEquals("Shopix", brand("JM-SHOPIX-S"))
        assertEquals("SBI", brand("AX-SBI-S"))
    }
}
