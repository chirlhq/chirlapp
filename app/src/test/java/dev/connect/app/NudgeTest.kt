package dev.connect.app

import dev.connect.app.reminders.Reminder
import dev.connect.app.reminders.ReminderKind
import dev.connect.app.sms.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NudgeTest {
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L
    private val missed = call("m", "Missed call", now - hour, missed = true)

    private fun call(id: String, label: String, at: Long, missed: Boolean = false) =
        Interaction("call-$id", "riya", label, "", "+15550100", at, missed = missed)

    private fun text(id: String, at: Long, incoming: Boolean = true, person: String = "akash") =
        Interaction("sms-$id", person, "Hi", "", "+15550111", at, incoming, address = "+15550111")

    private fun state(vararg events: Interaction, prefs: Preferences = Preferences()) =
        AppState(
            prefs = prefs,
            events = events.sortedByDescending { it.timestamp },
            conversations =
                events.filter { it.id.startsWith("sms-") }.groupBy { it.address }
                    .map { (key, list) -> Conversation(key, list.sortedByDescending { it.timestamp }) },
        )

    @Test
    fun aMissedCallComesBeforeAnUnansweredText() =
        assertEquals(Nudge.CallBack(missed), nudge(state(text("t", now - 5), missed), now))

    @Test
    fun onlyARealConversationEndsIt() {
        val tried = call("o", "Outgoing call", now - 10)
        assertEquals(Nudge.CallBack(missed), nudge(state(missed, tried), now))
        val talked = tried.copy(label = "Outgoing call / 2m 4s")
        assertNull(nudge(state(missed, talked), now))
    }

    @Test
    fun aReminderOrDismissalEndsIt() {
        val dismissed = Preferences(dismissed = setOf(missed.id))
        assertNull(nudge(state(missed, prefs = dismissed), now))
        val reminder =
            Reminder("r", "Call back", now + hour, kind = ReminderKind.Call, sourceId = missed.id)
        assertNull(nudge(state(missed).copy(reminders = Content.Ready(listOf(reminder))), now))
    }

    @Test
    fun offersAReplyOnlyToAKnownPersonWhoWroteLast() {
        val asked = text("a", now - hour)
        assertEquals(Nudge.Reply(asked), nudge(state(asked), now))
        assertNull(nudge(state(asked, text("b", now, incoming = false)), now))
        assertNull(nudge(state(text("c", now - hour, person = "")), now))
        assertNull(nudge(state(text("d", now - 49 * hour)), now))
    }
}
