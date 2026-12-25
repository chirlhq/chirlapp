package app.chirl

import app.chirl.chat.signed
import app.chirl.data.Backup
import app.chirl.data.KeptText
import app.chirl.data.decode
import app.chirl.data.encode
import app.chirl.data.merge
import app.chirl.phone.copiedNumber
import app.chirl.phone.remindTimes
import app.chirl.smart.Heard
import app.chirl.smart.Library
import app.chirl.smart.find
import app.chirl.smart.heard
import app.chirl.smart.readQuery
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class RedesignTest {
    // A Friday.
    private val now = Instant.parse("2026-12-25T11:00:00Z").toEpochMilli()

    private fun heard(words: String) = readQuery(words, now, ZoneOffset.UTC).heard(now, ZoneOffset.UTC)

    @Test
    fun aQuestionIsSaidBack() {
        assertEquals(Heard("missed calls", "since Monday"), heard("missed calls this week"))
        assertEquals("today", heard("UPI payments today")?.days)
        assertNull(heard("Priya"))
    }

    @Test
    fun everySuggestedQuestionFindsSomething() {
        val priya = Person("p", "Priya Nair", "4155550123")
        val mum = Person("m", "Mum", "4155550177")
        fun event(id: String, who: Person, words: String, media: List<Media> = emptyList()) =
            Interaction(id, who.id, words, "", number = who.phone, timestamp = now - 1000, incoming = true, media = media)
        val photo = event("mms-1", priya, "Look", listOf(Media(1, "image/jpeg", "photo.jpg")))
        val long = event("call-1", mum, "Incoming call, 24m 0s")
        val note = Note("n", "p", "Birthday 12 March", now)
        val all =
            Library(
                listOf(priya, mum), emptyList(), listOf(note, Note("o", "p", "Vegetarian", now)), emptyList(),
                listOf(photo, event("sms-1", priya, "Hello"), long, event("call-2", mum, "Incoming call, 2m 0s"), event("call-3", priya, "Incoming call, 24m 0s")),
            )
        fun ask(words: String) = find(words, all, now, ZoneOffset.UTC)
        assertEquals(listOf(photo), ask("texts from Priya with photos").events)
        assertEquals(listOf(long), ask("long calls with Mum").events)
        assertEquals(listOf(note), ask("notes about birthdays").notes)
    }

    @Test
    fun aCopiedNumberIsFoundInItsWords() {
        assertEquals("+919876543210", copiedNumber("Ravi, +91 98765 43210"))
        assertEquals("4155550166", copiedNumber("(415) 555-0166"))
        assertEquals("*121#", copiedNumber("Dial *121# for your balance"))
        assertNull(copiedNumber("See you at 8"))
    }

    @Test
    fun aSignatureGoesUnderTheWords() {
        assertEquals("See you\nAyush", signed("See you ", "Ayush"))
        assertEquals("See you", signed("See you", " "))
        assertEquals("", signed("", "Ayush"))
    }

    @Test
    fun theLastReminderTimeIsAlwaysAhead() {
        fun last(hour: Int) = remindTimes(LocalDateTime.of(2026, 12, 25, hour, 30)).last()
        assertEquals("At 18:00" to LocalDateTime.of(2026, 12, 25, 18, 0), last(11))
        assertEquals("Tomorrow" to LocalDateTime.of(2026, 12, 26, 9, 0), last(17))
        assertEquals("Tomorrow", last(23).first)
    }

    @Test
    fun onlyMissingTextsAreAdded() {
        fun backup(vararg texts: KeptText) =
            Backup(1, 0, emptyList(), emptyMap(), emptyList(), emptyList(), Preferences(), emptyMap(), emptyList(), texts.toList())
        val here = KeptText("415", "Hello", 10, sent = false)
        val lost = KeptText("415", "Hello", 20, sent = true)
        val merged = merge(backup(here), decode(encode(backup(here, lost, lost))), 30, { a, b -> a == b }) { null }
        assertEquals(listOf(lost), merged.backup.texts)
        assertEquals(1, merged.change.texts)
    }

    @Test
    fun callNotesKeepTheMomentTheyWereWritten() {
        val all =
            listOf(
                Note("b", "akash", "Coffee", 1_000_000 + 165_000),
                Note("a", "akash", "Metro at 6", 1_000_000 + 72_000),
                Note("old", "akash", "Last week", 999_000),
                Note("other", "mum", "Milk", 1_000_000 + 80_000),
            )
        org.junit.Assert.assertEquals(
            listOf("01:12" to "Metro at 6", "02:45" to "Coffee"),
            app.chirl.phone.notesOf(all, "akash", 1_000_000),
        )
        org.junit.Assert.assertTrue("not connected yet", app.chirl.phone.notesOf(all, "akash", 0).isEmpty())
    }

    @Test
    fun theLineSaysOnlyWhatIsKnown() {
        org.junit.Assert.assertEquals("On Personal, HD", app.chirl.phone.lineWords("Personal", true))
        org.junit.Assert.assertEquals("HD", app.chirl.phone.lineWords(null, true))
        org.junit.Assert.assertNull(app.chirl.phone.lineWords(null, false))
    }

    @Test
    fun thePillAndTheTabUnderItMoveTogether() {
        val total = 300f
        val quiet = 56f
        listOf(0f, .25f, .5f, 1f, 1.8f, 3f).forEach { place ->
            val spans = (0..3).map { tabSpan(place, it, 4, quiet, total) }
            // The tabs always fill the bar with no gap between them.
            org.junit.Assert.assertEquals(total, spans.last().let { it.first + it.second }, .01f)
            spans.zipWithNext { a, b -> org.junit.Assert.assertEquals(a.first + a.second, b.first, .01f) }
        }
        val (left, width) = tabSpan(2f, 2, 4, quiet, total)
        org.junit.Assert.assertEquals("the pill starts where its tab does", 2 * quiet, left, .01f)
        org.junit.Assert.assertEquals(total - 3 * quiet, width, .01f)
    }
}
