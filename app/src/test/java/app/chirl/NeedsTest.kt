package app.chirl

import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import app.chirl.sms.Hold
import app.chirl.sms.Planned
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeedsTest {
    private val zone = ZoneId.systemDefault()
    private val today = java.time.LocalDate.of(2026, 12, 25)

    private fun at(days: Long, hour: Int, minute: Int = 0) = today.plusDays(days).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private val now = at(0, 13)
    private val akash = Interaction("call-1", "akash", "Missed call", "", "+15550100", at(0, 12, 32), missed = true, unread = true, address = "+15550100")
    private val stranger = Interaction("call-2", "", "Missed call", "", "+15550199", at(0, 11, 32), missed = true, address = "+15550199")
    private val asked = Interaction("sms-1", "akash", "Call me later", "", "+15550100", at(0, 7, 46), incoming = true, address = "+15550100")
    private val due = Reminder("due", "Send the address", at(0, 9))
    private val soon = Reminder("soon", "Return the sketches", at(1, 9))
    private val far = Reminder("far", "Pay the plumber", at(5, 9))

    private fun state(events: List<Interaction> = emptyList(), reminders: List<Reminder> = emptyList(), prefs: Preferences = Preferences()) =
        AppState(prefs = prefs, events = events, reminders = Content.Ready(reminders))

    @Test
    fun callsComeFirstThenWhatIsDueThenWhatIsNext() {
        val all = needs(state(listOf(akash, stranger), listOf(far, soon, due)), now)
        assertEquals(listOf(Nudge.CallBack(akash), Nudge.CallBack(stranger), Nudge.Remind(due, true), Nudge.Remind(soon, false)), all)
        assertEquals("every row is its own", all.size, all.map { it.key }.toSet().size)
    }

    @Test
    fun puttingACallOffTakesItAway() {
        val later = laterReminder(akash, "Akash", LocalDateTime.of(2026, 12, 25, 18, 0))
        assertEquals("Call Akash back", later.text)
        assertEquals(ReminderKind.Call, later.kind)
        assertEquals(akash.id, later.sourceId)
        assertEquals("", later.number)
        assertEquals("+15550199", laterReminder(stranger, "+15550199", LocalDateTime.of(2026, 12, 25, 18, 0)).number)
        assertEquals(listOf(Nudge.CallBack(stranger)), needs(state(listOf(akash, stranger), listOf(later)), now))
        assertEquals("it is back when it is due", Nudge.Remind(later, true), needs(state(listOf(akash), listOf(later)), at(0, 19)).single())
    }

    @Test
    fun theirWordsBelongToTheCall() {
        assertEquals(", after “Call me later”", afterWords(akash, listOf(akash, asked)))
        assertEquals("", afterWords(stranger, listOf(akash, stranger, asked)))
    }

    @Test
    fun aNewTextHasItsOwnBadge() {
        val chat = { text: Interaction -> state(listOf(text)).copy(conversations = listOf(app.chirl.sms.Conversation(text.address, listOf(text)))) }
        assertEquals(listOf(Nudge.Reply(asked)), needs(chat(asked), now))
        assertEquals(emptyList<Nudge>(), needs(chat(asked.copy(unread = true)), now))
    }

    @Test
    fun aReplyWaitsBehindTheCallsAndNeverRepeatsACaller() {
        val mum = Interaction("sms-2", "mum", "Reached safely", "", "+15550177", at(0, 9), incoming = true, address = "+15550177")
        fun chats(vararg texts: Interaction) =
            state(listOf(akash)).copy(conversations = texts.map { app.chirl.sms.Conversation(it.address, listOf(it)) })
        assertEquals(listOf(Nudge.CallBack(akash), Nudge.Reply(mum)), needs(chats(asked, mum), now))
        assertEquals(listOf(Nudge.CallBack(akash)), needs(chats(asked), now))
        val later = laterReminder(akash, "Akash", LocalDateTime.of(2026, 12, 25, 18, 0))
        assertEquals("a call that was put off", emptyList<Nudge>(), needs(chats(asked).copy(reminders = Content.Ready(listOf(later))), now))
    }

    @Test
    fun aCallThatWasKeptQuietAsksForNothing() {
        fun quiet(number: String, time: Long) = app.chirl.phone.SilencedCall(number, time, app.chirl.phone.Silenced.Unknown)
        val key = { number: String -> number.filterNot(Char::isWhitespace) }
        // Android writes the call a moment before or after Chirl does.
        val one = listOf(quiet("+1 555 0199", stranger.timestamp + 2_000))
        assertEquals(listOf(akash, asked), app.chirl.phone.heard(listOf(akash, stranger, asked), one, key))
        // The same number rang aloud a little later, once it was saved.
        val again = stranger.copy(id = "call-4", timestamp = stranger.timestamp + 40_000)
        assertEquals("one record is one call", listOf(again), app.chirl.phone.heard(listOf(again, stranger), one, key))
        assertEquals("an hour later is another call", listOf(stranger), app.chirl.phone.heard(listOf(stranger), listOf(quiet("+15550199", stranger.timestamp + 3_600_000)), key))
        val talked = stranger.copy(missed = false, label = "Incoming call, 2 min")
        assertEquals("answered in spite of it", listOf(talked), app.chirl.phone.heard(listOf(talked), one, key))
        val hidden = stranger.copy(id = "call-5", number = "", address = "")
        assertEquals(emptyList<Interaction>(), app.chirl.phone.heard(listOf(hidden), listOf(quiet("", hidden.timestamp)), key))
    }

    @Test
    fun needsAndNewsLeaveOutWhatWasKeptQuiet() {
        // An address with letters stays as it is, so this needs nothing from Android.
        val hushed = stranger.copy(number = "Caller", address = "Caller")
        val state = state(listOf(akash, hushed)).copy(silenced = listOf(app.chirl.phone.SilencedCall("Caller", hushed.timestamp + 1_000, app.chirl.phone.Silenced.Unknown)))
        assertEquals(listOf(Nudge.CallBack(akash)), needs(state, now))
        assertEquals(listOf(listOf(akash)), news(state, now, today).missed)
    }

    private val held = Planned("p", "+15550122", "On my way", at(0, 8), 1, hold = Hold.Late)

    @Test
    fun whatIsNewIsCountedOnce() {
        val old = akash.copy(id = "call-9", timestamp = at(-9, 9))
        val twice = akash.copy(id = "call-3", timestamp = at(0, 12, 30))
        val news = news(state(listOf(akash, twice, stranger, old), listOf(due, soon)).copy(planned = Content.Ready(listOf(held))), now, today)
        assertEquals(listOf(listOf(akash, twice), listOf(stranger)), news.missed)
        assertEquals(4, news.count)
        assertEquals("4 things since this morning", news.words(now, zone))
        assertTrue(news.since(at(0, 12)))
        assertFalse("looked at after the last one", news.since(now))
    }

    @Test
    fun nothingNewSaysNothing() {
        val none = news(state(listOf(akash), prefs = Preferences(dismissed = setOf(akash.id))), now, today)
        assertEquals(0, none.count)
        assertNull(none.words(now, zone))
        assertFalse(none.since(0))
    }

    @Test
    fun offersAreNeverNews() {
        val offer = Interaction("sms-5", "", "40% off", "", "JX-FRESHO-P", at(0, 12), incoming = true, unread = true, address = "JX-FRESHO-P")
        assertEquals(0, news(state(listOf(offer)).copy(lanes = mapOf(offer.address to app.chirl.smart.Lane.Offers)), now, today).count)
        assertEquals(1, news(state(listOf(offer)), now, today).count)
    }

    @Test
    fun aHeldTextSaysWhy() {
        assertEquals("A text to Dev wasn’t sent" to "Your phone was off or busy at that time.", heldWords(Hold.Late, "Dev"))
        assertEquals("A text to Dev may have been sent", heldWords(Hold.Unsure, "Dev").first)
    }

    @Test
    fun oldSettingsStillOpen() {
        val read = kotlinx.serialization.json.Json.decodeFromString<Preferences>("""{"onboarded":true,"pip":false}""")
        assertEquals(0, read.newsSeen)
        assertEquals(0, read.newsCleared)
    }
}
