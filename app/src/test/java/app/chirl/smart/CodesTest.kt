package app.chirl.smart

import org.junit.Assert.*
import org.junit.Test

/** Samples are written by hand. None come from real messages. */
class CodesTest {
    private val sent = 1_000_000_000_000L
    private val minute = 60_000L

    @Test
    fun aCodeIsUsedOnlyWhenItWasCopiedWhileItWorked() {
        val login = codeLife("482913 is your login OTP", sent, sent + 10 * minute)
        assertEquals(CodeStand.Open, login.stand(null, sent + minute))
        assertEquals(CodeStand.Copied, login.stand(sent + minute, sent + 2 * minute))
        assertEquals(CodeStand.Used, login.stand(sent + minute, sent + 11 * minute))
        assertEquals(CodeStand.Ended, login.stand(null, sent + 11 * minute))
        assertEquals(CodeStand.Ended, login.stand(sent + 12 * minute, sent + 13 * minute))
    }

    @Test
    fun aCodeWithoutATimeIsNeverSaidToHaveEnded() {
        val silent = codeLife("771204 is your OTP", sent, null)
        assertEquals(CodeStand.Open, silent.stand(null, sent + 59 * minute))
        assertEquals(CodeStand.Old, silent.stand(null, sent + 61 * minute))
        val door = codeLife("6630 is the delivery code for your Desk lamp", sent, null)
        assertEquals(CodeStand.Open, door.stand(null, sent + 23 * 60 * minute))
    }

    private val codes =
        listOf(
            "482016 is your OTP for login to HDFC Bank NetBanking. Valid for 10 minutes. Do not share it with anyone." to "482016",
            "Your OTP is 4821" to "4821",
            "OTP for transaction of Rs. 1,499.00 at AMAZON on card ending 1234 is 773920. Valid for 5 mins." to "773920",
            "Dear Customer, 119203 is the One Time Password for INR 5000.00 on your Axis Bank card XX4411." to "119203",
            "G-482913 is your Google verification code." to "482913",
            "Your WhatsApp code: 123-456\nDon't share this code with others" to "123456",
            "Your WhatsApp Business account is being registered. Your code is 654 321" to "654321",
            "<#> 8841 is your verification code for Uber. xYz12AbCdEf" to "8841",
            "Use 556677 to verify your account. The code expires in 2 minutes." to "556677",
            "Enter OTP 90817 to complete your Aadhaar authentication" to "90817",
            "Your Swiggy delivery code is 4410. Share it with the delivery partner." to "4410",
            "Share OTP 3391 with the driver to start the ride" to "3391",
            "Your login code is AB12CD" to "AB12CD",
            "आपका ओटीपी 552341 है" to "552341",
            "Your one-time PIN: 20264" to "20264",
            "Your verification code is 2024" to "2024",
            "Telegram code: 58213\n\nYou can also tap this link: https://t.me/login/58213" to "58213",
            "IRCTC: OTP for booking PNR 4412345678 is 667788" to "667788",
            "Password for e-statement login is 88213345" to "88213345",
            "Your code is 7712" to "7712",
            "776655 - your Instagram login code" to "776655",
            "Use 556677 to login to QuikPay. Valid for 10 minutes." to "556677",
            "Enter 908 112 to verify your number on Nova" to "908112",
            "Dear SBI user, OTP to add beneficiary Ravi A/c No. XX9981 is 403928. Never share OTP." to "403928",
        )

    private val ordinary =
        listOf(
            "Rs 850 paid via UPI",
            "Rs 500.00 debited from A/c XX1234 on 12-12-26. Not you? Call 18002586161. Never share your OTP or PIN.",
            "Never share your OTP, PIN or CVV. Block card: SMS BLOCK 1234 to 567676",
            "Use code SAVE50 to get 50% off on your next order",
            "Use this to login next time: the blue door",
            "Use 2 to log in as a guest",
            "Use 4 pm to sign in at the front desk",
            "Use code 2026 at checkout for a flat 500 off",
            "Meet me at 1430 near the pin shop",
            "My address is 12 MG Road, Pune. Pin code is 411001",
            "Delivery to PIN 560001 is delayed",
            "Send it to PIN 560001",
            "The door code is 4821",
            "Wifi password is 88213345",
            "Your order 48213 has been shipped. Track it with code in the app.",
            "Call me on 9876543210, I forgot the code",
            "Your card ending 4411 PIN was changed on 12 Dec 2026",
            "Invoice 7781 is due. Total 4500",
            "Happy new year 2027!",
            "Code review moved to 1530",
            "Your PNR 4412345678 is confirmed, train 12951",
            "I got us a table for 8 at 7:30",
            "EMI of Rs 4500 is due on 05/01/2027 for loan 88213. Do not share OTP with anyone.",
            "Your password was changed on 12/12/2026 at 10:45. If not you call 18001234",
            "Your OTP has expired. Request a new one.",
            "Dress code is black. Table 1204",
        )

    @Test
    fun findsCodes() {
        val missed = codes.filter { (text, code) -> findCode(text)?.value != code }
        assertEquals(emptyList<Any>(), missed.map { it to findCode(it.first) })
    }

    @Test
    fun leavesOrdinaryTextsAlone() =
        assertEquals(emptyList<Any>(), ordinary.filter { findCode(it) != null }.map { it to findCode(it) })

    @Test
    fun readsValidityOnlyWhenStated() {
        fun valid(text: String) = findCode(text)!!.validFor
        assertEquals(600_000L, valid("482016 is your OTP. Valid for 10 minutes."))
        assertEquals(120_000L, valid("Use 556677 to verify. The code expires in 2 minutes."))
        assertEquals(180_000L, valid("OTP 556677 is valid for 180 seconds"))
        assertNull(valid("Your OTP is 4821"))
    }

    @Test
    fun spacesSixDigits() {
        assertEquals("482 016", Code("482016").spaced)
        assertEquals("AB12CD", Code("AB12CD").spaced)
    }

    @Test
    fun tenThousandTextsAreQuick() {
        val texts = List(10_000) { (codes.map { c -> c.first } + ordinary)[it % (codes.size + ordinary.size)] }
        val start = System.nanoTime()
        texts.forEach { findCode(it) }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("$ms ms", ms < 1_000)
    }
}
