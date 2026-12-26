package app.chirl.data

import app.chirl.Note
import app.chirl.Person
import app.chirl.Preferences
import app.chirl.reminders.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val asha = Person("a", "Asha", "11", photo = "face")
    private val note = Note("n", "a", "Tea")
    private val call = Reminder("r", "Call Asha", 10, "a")
    private val text = SavedText("s", "11", "Hello", 5)
    private val empty = Backup(
        made = 1,
        people = emptyList(),
        photos = emptyMap(),
        notes = emptyList(),
        reminders = emptyList(),
        preferences = Preferences(),
        links = emptyMap(),
        scheduled = emptyList(),
    )
    private val full = empty.copy(
        people = listOf(asha),
        photos = mapOf("face" to "YQ=="),
        notes = listOf(note),
        reminders = listOf(call),
        preferences = Preferences(theme = "Dark"),
        links = mapOf("a" to "11"),
        scheduled = listOf(text),
    )
    private val none = Change(0, 0, 0, 0, emptyList())

    private fun restore(mine: Backup, theirs: Backup, resolve: (String) -> String? = { null }) =
        merge(mine, theirs, 10, { a, b -> a == b }, resolve)

    @Test
    fun roundTrip() {
        val json = encode(full)
        assertEquals(full, decode(json))
        assertEquals(full, decode("""{"extra":true,${json.drop(1)}"""))
    }

    private fun refused(b: Backup) {
        assertThrows(IllegalArgumentException::class.java) { decode(encode(b)) }
    }

    @Test
    fun rejectsBadBackups() {
        assertThrows(IllegalArgumentException::class.java) { decode("garbage") }
        refused(full.copy(version = 2))
        refused(full.copy(people = listOf(asha.copy(phone = " "))))
        refused(full.copy(people = listOf(asha.copy(id = ""))))
        refused(full.copy(notes = listOf(note.copy(id = " "))))
        refused(full.copy(reminders = listOf(call.copy(id = ""))))
        refused(full.copy(scheduled = listOf(text.copy(id = ""))))
        refused(full.copy(people = listOf(asha, asha)))
        refused(full.copy(notes = listOf(note, note)))
        refused(full.copy(reminders = listOf(call, call)))
        refused(full.copy(scheduled = listOf(text, text)))
    }

    @Test
    fun countsRowsAcrossLists() {
        val limit = full.copy(notes = List(99_997) { note.copy(id = it.toString()) })
        assertEquals(99_997, decode(encode(limit)).notes.size)
        refused(limit.copy(notes = limit.notes + note))
    }

    @Test
    fun aBackupFromBeforeNotesAboutNobodyStillLoads() {
        val old =
            """{"version":1,"made":1,"people":[{"id":"a","name":"Asha","phone":"11"}],"photos":{},
            "notes":[{"id":"n","personId":"a","text":"Tea","timestamp":7},{"id":"m","personId":"a","text":"Milk"}],
            "reminders":[],"preferences":{},"links":{},"scheduled":[]}"""
        assertEquals(listOf(Note("n", "a", "Tea", 7), Note("m", "a", "Milk")), decode(old).notes)
    }

    @Test
    fun aNoteAboutNobodyStaysAboutNobody() {
        val free = Note("f", "", "Buy stamps on Friday", 5, said = 9)
        assertEquals(free, decode(encode(full.copy(notes = listOf(free)))).notes.single())
        // The other phone knows a contact by another id. That must not touch this note.
        val found = restore(empty.copy(people = listOf(asha.copy(id = "b"))), full.copy(notes = listOf(note, free))) { "b" }
        assertEquals(listOf("b", ""), found.backup.notes.map { it.personId })
        assertEquals(2, found.change.notes)
    }

    @Test
    fun leavesDeviceDataBehind() {
        val device = Person("d", "Dev", "22", lookupUri = "uri", photo = "device")
        val local = full.copy(
            people = listOf(asha, device),
            photos = full.photos + ("device" to "Yg=="),
            preferences = full.preferences.copy(
                lines = mapOf("11" to 2),
                callLine = "ask",
                callLines = mapOf("11" to "sim"),
                saveAccount = "com.google\nasha@gmail.com",
                dismissed = setOf("a"),
                onboarded = true,
            ),
        )
        assertEquals(full, portable(local))
    }

    @Test
    fun addsOnce() {
        val first = restore(empty, full)
        assertEquals(Change(1, 1, 1, 1, emptyList()), first.change)
        assertEquals(full.copy(reminders = listOf(call.copy(notified = true))), first.backup)
        assertEquals(Merged(first.backup, none), restore(first.backup, full))
        assertEquals(Merged(full, none), restore(full, full))
    }

    @Test
    fun keepsLocalRowsAndReportsDifferences() {
        val other = full.copy(
            people = listOf(asha.copy(phone = "33")),
            photos = mapOf("face" to "Yg=="),
            notes = listOf(note.copy(text = "Coffee")),
            reminders = listOf(call.copy(dueAt = 20)),
            scheduled = listOf(text.copy(body = "Bye")),
            links = mapOf("a" to "33"),
        )
        val result = restore(full, other)
        assertEquals(full, result.backup)
        val conflicts = result.change.conflicts
        assertEquals(none.copy(conflicts = conflicts), result.change)
        assertEquals(3, conflicts.size)
        assertTrue(conflicts.any { it.startsWith("Asha") })
        assertTrue(conflicts.any { it.contains("Note about Asha") })
        assertTrue(conflicts.any { it.contains(call.text) })
    }

    @Test
    fun followsSharedNumbersAndOnlyAddsUsedPhotos() {
        val mine = empty.copy(people = listOf(Person("b", "B", "22", otherNumbers = listOf("33"))))
        val other = full.copy(
            people = listOf(asha.copy(otherNumbers = listOf("33")), Person("c", "C", "44")),
        )
        val result = restore(mine, other) { error("Known person") }
        assertEquals(Change(1, 1, 1, 1, emptyList()), result.change)
        assertEquals(listOf("b", "c"), result.backup.people.map { it.id })
        assertEquals("b", result.backup.notes.single().personId)
        assertEquals("b", result.backup.reminders.single().personId)
        assertTrue(result.backup.photos.isEmpty())
        assertEquals(Merged(result.backup, none), restore(result.backup, other))
    }

    @Test
    fun followsMissingDeviceContactsWhenPossible() {
        val other = full.copy(people = emptyList())
        val found = restore(empty, other) { if (it == "11") "local" else null }.backup
        assertEquals("local", found.notes.single().personId)
        assertEquals("local", found.reminders.single().personId)
        val missing = restore(empty, other).backup
        assertEquals("a", missing.notes.single().personId)
        assertEquals("a", missing.reminders.single().personId)
        restore(full.copy(notes = emptyList(), reminders = emptyList()), other) {
            error("Already here")
        }
    }

    @Test
    fun silencesOnlyPendingAlertsThatAreDueAndNeverClearsNotified() {
        val rows = listOf(
            call.copy(id = "past", dueAt = 9),
            call,
            call.copy(id = "future", dueAt = 11),
            call.copy(id = "seen", dueAt = 11, notified = true),
            call.copy(id = "done", completedAt = 9),
            call.copy(id = "old", dueAt = 8, notified = true),
        )
        val result = restore(empty, empty.copy(reminders = rows))
        val flags = result.backup.reminders.map { it.notified }
        assertEquals(listOf(true, true, false, true, false, true), flags)
    }

    @Test
    fun combinesChoicesAndFillsDefaults() {
        val both = setOf("a", "b")
        val local = Preferences(
            theme = "Light",
            favourites = mapOf("a" to false),
            preferred = mapOf("a" to "11"),
            speedDial = mapOf("2" to "11"),
            muted = setOf("a"),
            pinned = setOf("a"),
            shelved = mapOf("a" to 1L),
            trusted = setOf("a"),
            callLine = "ask",
        )
        val other = Preferences(
            theme = "Dark",
            reducedMotion = true,
            suggestions = false,
            filterSpam = true,
            silenceUnknown = true,
            silencePrivate = true,
            favourites = mapOf("a" to true, "b" to true),
            preferred = mapOf("a" to "33", "b" to "22"),
            speedDial = mapOf("2" to "33", "3" to "22"),
            muted = setOf("b"),
            pinned = setOf("b"),
            shelved = mapOf("b" to 1L),
            trusted = setOf("b"),
        )
        val incoming = empty.copy(preferences = other)
        assertEquals(other, restore(empty, incoming).backup.preferences)
        assertEquals(other, restore(incoming, empty).backup.preferences)
        val expected = other.copy(
            theme = "Light",
            favourites = local.favourites + ("b" to true),
            preferred = local.preferred + ("b" to "22"),
            speedDial = local.speedDial + ("3" to "22"),
            muted = both,
            pinned = both,
            shelved = both.associateWith { 1L },
            trusted = both,
            callLine = "ask",
        )
        val result = restore(empty.copy(preferences = local), incoming)
        assertEquals(expected, result.backup.preferences)
    }
}
