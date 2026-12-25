package app.chirl.smart

import org.junit.Assert.*
import org.junit.Test

class ScamTest {
    private val mobile = "+915555010199"

    private fun marked(text: String, sender: String = mobile) = scamSigns(sender, text).isNotEmpty()

    @Test
    fun commonScamsAreMarked() {
        assertEquals(
            listOf(
                "It talks about your bank or KYC",
                "It came from an ordinary phone number",
                "It rushes or threatens you",
                "It wants you to open a link",
            ),
            scamSigns(mobile, "Dear customer, your bank account will be blocked. Update KYC now: bank-kyc.example.com/pay"),
        )
        assertTrue(marked("Electricity will be disconnected tonight. Your power supply will be cut, call 5555010188"))
        assertTrue(marked("Your parcel is on hold at customs. Pay the fee: https://parcel.example.com"))
        assertTrue(marked("Congratulations, you have won a lucky draw! Claim: www.prize.example.com"))
        assertTrue(marked("Part time job, earn Rs 5000 daily. WhatsApp 5555010177"))
        assertTrue(marked("Your debit card is blocked. Share the OTP to unblock"))
    }

    @Test
    fun ordinaryTextsAreNot() {
        assertFalse(marked("Your parcel came today, call me on 5555010188"))
        assertFalse(marked("Come home immediately, dinner is ready"))
        assertFalse(marked("Look at this www.example.com, urgent!"))
        assertFalse(marked("I opened a bank account yesterday, form is at www.example.com"))
        assertFalse(marked("Electricity will be back soon"))
        assertFalse(marked("My debit card is blocked, never share your OTP"))
    }

    @Test
    fun businessSendersAreNot() {
        val text = "Your debit card is blocked. Visit https://www.example.com urgently"
        assertFalse(marked(text, "VM-NOVABK"))
        assertFalse(marked(text, "57575"))
        assertTrue(marked(text))
    }
}
