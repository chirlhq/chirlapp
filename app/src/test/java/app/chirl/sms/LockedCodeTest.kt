package app.chirl.sms

import org.junit.Assert.assertEquals
import org.junit.Test

class LockedCodeTest {
    @Test
    fun saysWhatToCheckWithoutTheCode() {
        assertEquals(
            "₹2,499 payment code from NOVABK" to "Use it only if you are paying ₹2,499 right now",
            lockedLines("NOVABK", "Payment ₹2,499"),
        )
        assertEquals("Login code from QUIKPY" to "Not you logging in? Don't share it", lockedLines("QUIKPY", "Login"))
        assertEquals("Code from Priya" to "Unlock to see it", lockedLines("Priya", null))
    }
}
