package app.chirl.model

import app.chirl.AppState
import app.chirl.Content
import app.chirl.ContactsRepository
import app.chirl.Interaction
import app.chirl.Note
import app.chirl.NotesRepository
import app.chirl.Person
import app.chirl.Preferences
import app.chirl.SettingsRepository
import app.chirl.content
import app.chirl.sms.NoSpaceForTrash
import app.chirl.sms.TrashEntry
import app.chirl.sms.TrashResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTest {
    private val state = MutableStateFlow(AppState())
    private var locked = false
    private var failed: String? = null
    private var failExternalAdd = false
    private var savedPrefs = Preferences(onboarded = true)
    private val added = mutableListOf<Person>()

    private val profile =
        Profile(
            state,
            object : SettingsRepository {
                override suspend fun preferences() =
                    if (locked) error("locked") else savedPrefs

                override suspend fun update(value: Preferences) {
                    check(!locked)
                    savedPrefs = value
                }
            },
            object : NotesRepository {
                val notes = mutableListOf<Note>()

                override suspend fun load() = notes.toList().content()

                override suspend fun put(note: Note) { notes += note }

                override suspend fun write(note: Note) = put(note)

                override suspend fun move(from: String, to: String) {
                    notes.replaceAll { if (it.personId == from) it.copy(personId = to) else it }
                }

                override suspend fun deleteOf(person: String) {
                    notes.removeAll { it.personId == person }
                }

                override suspend fun delete(id: String) { notes.removeAll { it.id == id } }
            },
            object : ContactsRepository {
                override suspend fun known(number: String) = false

                override suspend fun find(number: String) = null

                override suspend fun add(
                    person: Person,
                    photo: ByteArray?,
                    target: ContactTarget,
                ): Person {
                    if (target !is ContactTarget.Chirl) {
                        check(!failExternalAdd) { "write denied" }
                        val created = person.copy(id = "device-${person.id}", lookupUri = "content://lookup/${person.id}")
                        added += created
                        return created
                    }
                    added.removeAll { it.id == person.id }
                    added += person
                    return person
                }

                override suspend fun addAll(
                    people: List<Person>,
                    photos: Map<String, ByteArray>,
                    target: ContactTarget,
                ): List<Person> = people.map { add(it, photos[it.photo], target) }

                override suspend fun delete(person: Person) { added.removeAll { it.id == person.id } }

                override suspend fun replace(whole: Person, gone: Person) {
                    added.removeAll { it.id == whole.id || it.id == gone.id }
                    added += whole
                }

                override suspend fun load() = added.toList().content()
            },
            reloadPeople = { state.value = state.value.copy(people = added.toList().content()) },
            same = { a, b -> a == b },
            fail = { failed = it },
        )

    @Test
    fun lockedSettingsCanBeOpenedLater() = runTest {
        locked = true
        assertFalse(profile.open())
        assertTrue(state.value.error != null)
        locked = false
        assertTrue(profile.open())
        assertNull(state.value.error)
    }

    @Test
    fun aChoiceThatWasNotSavedIsNotShown() = runTest {
        profile.open()
        locked = true
        profile.change { it.copy(theme = "Dark") }
        assertEquals("System", state.value.prefs?.theme)
        // Told as a notice, since a settings switch has no form to show it in.
        assertTrue(failed != null)
    }

    @Test
    fun aNumberIsSavedOnce() = runTest {
        assertNotNull(profile.add(Person("a", "Asha", "1")))
        assertNull(profile.add(Person("b", "Bela", "1")))
        assertEquals("Asha already has this number.", state.value.error)
        assertFalse(state.value.saving)
        assertNotNull(profile.add(Person("a", "Asha Rao", "1")))
    }

    @Test
    fun savingToSyncedAccountReturnsDevicePerson() = runTest {
        val google = ContactTarget.Synced("asha@gmail.com", "com.google", "Google")
        val saved = profile.add(Person("local", "Asha", "1"), target = google)
        assertEquals("device-local", saved?.id)
        assertEquals("content://lookup/local", saved?.lookupUri)
    }

    @Test
    fun movingLocalContactMigratesNotesRemindersAndPreferencesWithoutDuplicate() = runTest {
        profile.open()
        val local = Person("a", "Asha", "1")
        profile.add(local)
        profile.saveNote(Note("n", "a", "Call back"), delete = false)
        profile.change { it.copy(favourites = mapOf("a" to true), preferred = mapOf("a" to "1")) }
        val moves = mutableListOf<Pair<String, String>>()
        val google = ContactTarget.Synced("asha@gmail.com", "com.google", "Google")
        val moved = profile.moveToTarget(local, null, google) { from, to -> moves += from to to }
        assertEquals("device-a", moved?.id)
        assertEquals(listOf("device-a"), added.map { it.id })
        assertEquals("device-a", (state.value.notes as Content.Ready).value.single().personId)
        assertEquals(listOf("a" to "device-a"), moves)
        assertEquals(mapOf("device-a" to true), state.value.prefs?.favourites)
        assertEquals(mapOf("device-a" to "1"), state.value.prefs?.preferred)
    }

    @Test
    fun aFailedMoveLosesNothing() = runTest {
        profile.open()
        val local = Person("a", "Asha", "1")
        profile.add(local)
        profile.saveNote(Note("n", "a", "Call back"), delete = false)
        failExternalAdd = true
        val moved = profile.moveToTarget(local, null, ContactTarget.Device) { _, _ -> }
        assertNull(moved)
        assertEquals(listOf("a"), added.map { it.id })
        assertEquals("a", (state.value.notes as Content.Ready).value.single().personId)
    }

    @Test
    fun notesShowAfterSaving() = runTest {
        assertTrue(profile.saveNote(Note("n", "a", "Call back"), delete = false))
        assertEquals(1, (state.value.notes as Content.Ready).value.size)
        assertTrue(profile.saveNote(Note("n", "a", ""), delete = true))
        assertEquals(Content.Empty, state.value.notes)
    }

    @Test
    fun deletingAPersonAlsoDeletesTheirPrivateNotes() = runTest {
        profile.open()
        profile.add(Person("a", "Asha", "1"))
        profile.add(Person("b", "Bela", "2"))
        profile.saveNote(Note("n", "a", "One"), delete = false)
        profile.saveNote(Note("m", "b", "Two"), delete = false)
        assertTrue(profile.remove(Person("a", "Asha", "1")))
        assertEquals(listOf("m"), (state.value.notes as Content.Ready).value.map { it.id })
        assertEquals(listOf("b"), added.map { it.id })
    }

    @Test
    fun mergingKeepsNotesNumbersAndReminders() = runTest {
        profile.open()
        val keep = Person("a", "Asha", "1")
        val gone = Person("b", "Asha Rao", "2")
        profile.add(keep)
        profile.add(gone)
        profile.saveNote(Note("n", "b", "One"), delete = false)
        val moves = mutableListOf<Pair<String, String>>()
        assertTrue(profile.merge(keep, gone, { a, b -> moves += a to b }) { error("not a device contact") })
        assertEquals(listOf("2"), added.single().otherNumbers)
        assertEquals("a", (state.value.notes as Content.Ready).value.single().personId)
        assertEquals(listOf("b" to "a"), moves)
    }

    @Test
    fun aFailedMergeLosesNothing() = runTest {
        profile.open()
        val local = Person("b", "Asha", "2")
        profile.add(local)
        profile.saveNote(Note("n", "b", "One"), delete = false)
        val device = Person("a", "Asha", "1", lookupUri = "x")
        assertFalse(profile.merge(device, local, { _, _ -> }) { error("read-only") })
        assertEquals("b", added.single().id)
        assertEquals("b", (state.value.notes as Content.Ready).value.single().personId)
    }

    private val events = List(3) { Interaction("sms-$it", "", "Hi", "") }

    private fun TestScope.bin(changed: () -> Unit = {}, move: () -> TrashResult) =
        TrashBin(
            backgroundScope,
            state,
            object : TrashStore {
                override suspend fun load() = listOf(TrashEntry("t", "1", count = 1, preview = "", deletedAt = 0))

                override suspend fun move(
                    events: List<Interaction>,
                    progress: (Int, Int) -> Unit,
                ) = move()

                override suspend fun restore(ids: Collection<String>) = ids.size - 1

                override suspend fun deleteForever(ids: Collection<String>) = error("no")
            },
            moved = {},
            messagesChanged = changed,
        )

    @Test
    fun trashSaysWhatHappened() = runTest {
        var changes = 0
        val bin = bin({ changes++ }) { TrashResult(listOf("t"), 2, 1) }
        assertEquals("Moved 2 to Trash. 1 still here." to listOf("t"), bin.move(events))
        assertEquals(1, (state.value.trash as app.chirl.Content.Ready).value.size)
        assertEquals(1, changes)
        assertEquals("Restored", bin.restore(listOf("t")))
        assertEquals("1 couldn’t be restored and stay in Trash.", bin.restore(listOf("t", "u")))
        assertEquals("Couldn’t delete. Try again.", bin.deleteForever(listOf("t")))
        assertNull(bin.move(emptyList()))
    }

    @Test
    fun aFullPhoneEndsTheMoveCleanly() = runTest {
        val result = bin { throw NoSpaceForTrash() }.move(events)
        assertEquals("Not enough space for Trash. Nothing was deleted.", result?.first)
        assertNull(state.value.moving)
    }
}
