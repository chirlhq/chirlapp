package app.chirl.smart

import org.junit.Assert.assertEquals
import org.junit.Test

/** Samples are written by hand. None come from real messages. */
class CodePurposeTest {
    @Test
    fun saysWhatTheCodeIsFor() {
        listOf(
                "OTP for transaction of Rs. 1,499.00 at AMAZON on card ending 1234 is 773920." to "Payment ₹1,499",
                "Dear Customer, 119203 is the One Time Password for INR 150000.00 on your card XX4411." to "Payment ₹1,50,000",
                "482016 is your OTP for login to NovaBank NetBanking. Valid for 10 minutes." to "Login",
                "Use 556677 to reset your password. Do not share it." to "Password reset",
                "Your Swiggy delivery code is 4410." to "Delivery",
                "Share OTP 3391 with the driver to start the ride" to "Delivery",
                "Your WhatsApp Business account is being registered. Your code is 654 321" to "Sign-up",
                "Your code is 7712" to null,
                "OTP 4471 for payment of ₹250.50 to QuikPay" to "Payment ₹250.50",
            )
            .forEach { (text, purpose) -> assertEquals(text, purpose, codePurpose(text)) }
    }
}
