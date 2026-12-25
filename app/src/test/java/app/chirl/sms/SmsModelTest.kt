package app.chirl.sms

import app.chirl.Interaction
import org.junit.Assert.*
import org.junit.Test

class SmsModelTest {
    private val three = SendAttempt(1, 1, 3, 0)

    @Test
    fun longTextIsSentOnlyWhenEveryPartIs() {
        val two = three.sentPart(0, true).sentPart(0, true).sentPart(2, true)
        assertFalse(two.allSent)
        assertTrue(two.sentPart(1, true).allSent)
        assertFalse(two.sentPart(9, true).allSent)
    }

    @Test
    fun oneFailedPartFailsTheTextForGood() {
        val failed = three.sentPart(0, true).sentPart(1, false)
        assertTrue(failed.failed)
        assertEquals(failed, failed.sentPart(1, true).sentPart(2, true))
        assertFalse(failed.allSent)
    }

    @Test
    fun deliveredNeedsEveryReportAndToleratesEarlyOnes() {
        val early = SendAttempt(1, 1, 2, 0).deliveredPart(0).deliveredPart(1)
        assertFalse(early.allDelivered)
        assertTrue(early.sentPart(0, true).sentPart(1, true).allDelivered)
    }

    @Test
    fun onlyUnansweredSendsAreLost() {
        assertTrue(three.lost(1, restarted = true))
        assertFalse(three.lost(60_000, restarted = false))
        assertTrue(three.lost(11 * 60_000, restarted = false))
        assertFalse(SendAttempt(1, 1, 1, 0).sentPart(0, true).lost(1, restarted = true))
    }

    @Test
    fun aSendAfterTheRestartIsNotLost() {
        val sent = SendAttempt(1, 1, 1, startedAt = 5_000)
        assertFalse(sent.lost(6_000, restarted = true, booted = 4_000))
        assertTrue(sent.lost(6_000, restarted = true, booted = 5_500))
    }

    @Test
    fun aLateSuccessClearsAFailureNobodyReported() {
        val unheard = three.copy(failed = true, unheard = true)
        assertTrue(unheard.sentPart(0, true).sentPart(1, true).sentPart(2, true).allSent)
        assertTrue(unheard.sentPart(0, true).failed)
        // A real failure is final.
        assertFalse(unheard.sentPart(0, false).sentPart(0, true).sentPart(1, true).sentPart(2, true).allSent)
    }

    @Test
    fun linksKeepEveryRecipientAndEveryWord() {
        assertEquals(SmsLink(listOf("+1", "+2"), "a & b"), smsLink("+1,%2B2?body=a%20%26%20b", null))
        assertEquals(SmsLink(emptyList(), "1+1"), smsLink("?body=1+1", null))
        assertEquals("own", smsLink("+1?body=other", "own").body)
        assertEquals("50%", smsLink("+1?body=50%", null).body)
    }

    @Test
    fun statusReportsAreNotOverstated() {
        assertEquals(Delivery.Delivered, deliveryStatus(0))
        assertEquals(Delivery.Pending, deliveryStatus(0x20))
        assertEquals(Delivery.Failed, deliveryStatus(0x41))
    }

    @Test
    fun aMissingSimIsNeverReplaced() {
        assertEquals(LineChoice.Missing, chooseLine(listOf(2), 2, chosen = 1))
        assertEquals(LineChoice.Ready(1), chooseLine(listOf(1, 2), 2, chosen = 1))
        assertEquals(LineChoice.Ready(2), chooseLine(listOf(1, 2), 2, null))
        assertEquals(LineChoice.Ask, chooseLine(listOf(1, 2), -1, null))
        assertEquals(LineChoice.Ready(7), chooseLine(listOf(7), -1, null))
        assertEquals(LineChoice.Missing, chooseLine(emptyList(), 1, null))
    }

    @Test
    fun conversationsKeepOrderAndCountUnread() {
        fun text(id: String, address: String, unread: Boolean) =
            Interaction(id, "", id, "", address = address, unread = unread)
        val list =
            conversations(listOf(text("3", "a", true), text("2", "b", false), text("1", "a", true)))
        assertEquals(listOf("a", "b"), list.map { it.address })
        assertEquals("3", list[0].latest.id)
        assertEquals(listOf(2, 0), list.map { it.unread })
    }

    @Test
    fun composeLinksNeedExactlyOneRecipient() {
        assertEquals(ComposeRequest("+123", "hi"), composeRequest("+123?body=hi", null))
        assertEquals(ComposeRequest("+123", "own"), composeRequest("+123?body=hi", "own"))
        assertNull(composeRequest("+1,+2", null))
        assertNull(composeRequest("", "hi"))
        assertFalse(canReply("VM-HDFCBK"))
        assertTrue(canReply("+91 98765 43210"))
    }

    @Test
    fun onlyShortEmojiMessagesAreLarge() {
        for (text in listOf("🙌", "👍🏽", "❤️", "👨‍👩‍👧‍👦", "🇮🇳", "🇮🇳🇯🇵", "😂😂😂", " 🎉 "))
            assertTrue(text, emojiOnly(text))
        for (text in listOf("", "Hi 🙌", "1", "😂😂😂😂", "ok", "नमस्ते", "\uFE0F"))
            assertFalse(text, emojiOnly(text))
    }

    @Test
    fun groupLeavesOutThisPhoneOnlyWhenItsNumberIsKnown() {
        val to = listOf("5550001", "5550002")
        val same = { a: String, b: String -> a == b }
        assertEquals(setOf("5550009"), threadMembers("5550009", to.take(1), emptyList(), same))
        assertEquals(setOf("5550009", "5550002"), threadMembers("5550009", to, to.take(1), same))
        assertEquals(setOf("5550009") + to, threadMembers("5550009", to, emptyList(), same))
    }

    @Test
    fun onlyDownloadsStartAgainByThemselves() {
        val failed = MmsJob(1, 0, download = true, running = false)
        assertTrue(failed.retryNow(6 * 60_000, restarted = false))
        assertFalse(failed.retryNow(60_000, restarted = false))
        assertFalse(failed.copy(tries = 6).retryNow(6 * 60_000, restarted = true))
        assertFalse(failed.copy(download = false).retryNow(6 * 60_000, restarted = true))
    }
}
