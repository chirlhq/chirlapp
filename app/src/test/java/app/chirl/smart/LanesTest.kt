package app.chirl.smart

import org.junit.Assert.assertEquals
import org.junit.Test

import app.chirl.Interaction

/** Samples are written by hand. None come from real messages or real senders. */
class LanesTest {
    private fun lane(sender: String, text: String = "Hello", saved: Boolean = false) =
        laneOf(sender, text, saved)

    @Test
    fun traiSuffixSaysWhatASenderIs() {
        assertEquals(Lane.Offers, lane("AD-SHOPIX-P", "New styles are here"))
        assertEquals(Lane.Money, lane("JM-NOVABK-T", "Your statement is ready"))
        assertEquals(Lane.Updates, lane("JM-JIONET-S", "Your data pack renews tomorrow"))
        assertEquals(Lane.Updates, lane("VM-UIDAI-G", "Your Aadhaar is updated"))
    }

    @Test
    fun aLoginCodeIsAnUpdate() {
        assertEquals(Lane.Updates, lane("QP-QUIKPY-T", "482913 is your Quikpy login OTP. Valid for 10 minutes."))
    }

    @Test
    fun peopleArePersonalWhateverTheyWrite() {
        assertEquals(Lane.Personal, lane("+919876500012", "50% off at the mall, coming?"))
        assertEquals(Lane.Personal, lane("9876500012", "Sent you Rs 500 for the cab"))
        assertEquals(Lane.Personal, lane("AD-SHOPIX-P", "Sale today", saved = true))
    }

    @Test
    fun aBusinessWithoutSuffixIsNeverPersonal() {
        assertEquals(Lane.Updates, lane("AX-QUIKPY", "Your profile is updated"))
        assertEquals(Lane.Updates, lane("57575", "Thanks for your feedback"))
    }

    @Test
    fun anOlderSenderIsReadByItsText() {
        assertEquals(Lane.Money, lane("AX-NOVABK", "Rs.2,499.00 debited from A/c XX1234 on 12-12-26 to UPI QUIKPAY."))
        assertEquals(Lane.Updates, lane("AX-QUIKPY", "482913 is your QuikPay login code. Do not share it."))
        assertEquals(Lane.Offers, lane("BZ-SHOPIX", "Flat 40% off on shoes! Shop now. T&C apply"))
        assertEquals(Lane.Offers, lane("VK-LOANZY", "You are pre-approved for a personal loan of Rs 5,00,000. Apply now"))
        assertEquals(Lane.Offers, lane("AD-FOODIE", "Get 100 cashback on your next order, use code TASTY"))
    }

    @Test
    fun aServiceSenderReportingAPaymentIsMoney() {
        assertEquals(Lane.Money, lane("JM-NOVABK-S", "INR 1,200.00 credited to A/c XX4411 on 14-12-26. Avl Bal INR 9,800.00"))
        assertEquals(Lane.Updates, lane("JM-NOVABK-S", "112233 is your OTP for login to NovaBank. Do not share it."))
    }

    private fun texts(vararg bodies: String) =
        bodies.mapIndexed { i, body -> Interaction("$i", "", body, "", number = "AX-NOVABK", timestamp = 100L - i, incoming = true) }

    @Test
    fun aConversationKeepsTheLaneMostOfItsTextsHave() {
        val bank =
            texts(
                "553311 is your OTP for login to NovaBank. Do not share it.",
                "Rs.500.00 debited from A/c XX1234 on 13-12-26.",
                "Rs.1,250.00 debited from A/c XX1234 on 12-12-26.",
                "INR 9,000.00 credited to A/c XX1234 on 11-12-26.",
            )
        assertEquals(Lane.Money, threadLane("AX-NOVABK", bank, saved = false))
    }

    @Test
    fun yourOwnTextsDoNotDecideTheLane() {
        val mine = Interaction("m", "", "STOP", "", number = "AX-SHOPIX", timestamp = 200, incoming = false)
        val sale = Interaction("s", "", "Flat 50% off today only. Shop now", "", number = "AX-SHOPIX", timestamp = 100, incoming = true)
        assertEquals(Lane.Offers, threadLane("AX-SHOPIX", listOf(mine, sale), saved = false))
    }
}
