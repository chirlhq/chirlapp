package app.chirl

import app.chirl.chat.star
import app.chirl.chat.starred
import app.chirl.data.combine
import app.chirl.smart.Lane
import app.chirl.sms.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StarredTest {
    private fun text(id: String, address: String, at: Long) =
        Interaction(id, "", "Hello", "", address, at, incoming = true, address = address)

    @Test
    fun aStarStaysWhenAndroidGivesTheTextANewRow() {
        val prefs = Preferences().star(listOf(text("sms-1", "11", 5)), true)
        assertTrue(prefs.starred(text("sms-90", "11", 5)))
        assertFalse(prefs.starred(text("sms-1", "11", 6)))
        assertFalse(prefs.starred(text("sms-1", "12", 5)))
    }

    @Test
    fun removingAStarLeavesTheOthers() {
        val a = text("sms-1", "11", 5)
        val b = text("sms-2", "11", 6)
        val prefs = Preferences().star(listOf(a, b), true).star(listOf(a), false)
        assertFalse(prefs.starred(a))
        assertTrue(prefs.starred(b))
    }

    @Test
    fun aBackupAddsItsStars() {
        val mine = Preferences(stars = setOf("11|5"))
        assertEquals(setOf("11|5", "12|6"), mine.combine(Preferences(stars = setOf("12|6"))).stars)
    }

    @Test
    fun countsTextsNotConversationsAndFollowsTheChosenLane() {
        val state =
            AppState(
                prefs = Preferences(lanes = mapOf("12" to "Money")),
                conversations =
                    listOf(
                        Conversation("11", listOf(text("sms-1", "11", 5), text("sms-2", "11", 4))),
                        Conversation("12", listOf(text("sms-3", "12", 3))),
                    ),
                lanes = mapOf("11" to Lane.Updates, "12" to Lane.Offers),
            )
        assertEquals(
            mapOf(Lane.Personal to 0, Lane.Money to 1, Lane.Updates to 2, Lane.Offers to 0),
            laneCounts(state),
        )
    }
}
