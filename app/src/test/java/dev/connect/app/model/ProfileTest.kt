package dev.connect.app.model

import dev.connect.app.AppState
import dev.connect.app.Content
import dev.connect.app.ContactsRepository
import dev.connect.app.Interaction
import dev.connect.app.Note
import dev.connect.app.NotesRepository
import dev.connect.app.Person
import dev.connect.app.Preferences
import dev.connect.app.SettingsRepository
import dev.connect.app.content
import dev.connect.app.sms.NoSpaceForTrash
import dev.connect.app.sms.TrashEntry
import dev.connect.app.sms.TrashResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTest {
    private val state = MutableStateFlow(AppState())
    private var locked = false
    private val added = mutableListOf<Person>()

    private val profile =
        Profile(
            state,
            object : SettingsRepository {
                override suspend fun preferences() =
                    if (locked) error("locked") else Preferences(onboarded = true)

                override suspend fun update(value: Preferences) = check(!locked)
            },
            object : NotesRepository {
                val notes = mutableListOf<Note>()

                override suspend fun load() = notes.toList().content()

                override suspend fun put(note: Note) { notes += note }

                override suspend fun delete(id: String) { notes.removeAll { it.id == id } }
            },
            object : ContactsRepository {
                override suspend fun known(number: String) = false

            override suspend fun find(number: String) = null

                override suspend fun add(person: Person) { added += person }

                override suspend fun load() = added.toList().content()
            },
            reloadPeople = { state.value = state.value.copy(people = added.toList().content()) },
        ) { a, b -> a == b }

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
        assertTrue(state.value.error != null)
    }

    @Test
    fun aNumberIsSavedOnce() = runTest {
        assertTrue(profile.add(Person("a", "Asha", "1")))
        assertFalse(profile.add(Person("b", "Bela", "1")))
        assertEquals("That number is already saved.", state.value.error)
        assertFalse(state.value.saving)
        assertTrue(profile.add(Person("a", "Asha Rao", "1")))
    }

    @Test
    fun notesShowAfterSaving() = runTest {
        assertTrue(profile.saveNote(Note("n", "a", "Call back"), delete = false))
        assertEquals(1, (state.value.notes as Content.Ready).value.size)
        assertTrue(profile.saveNote(Note("n", "a", ""), delete = true))
        assertEquals(Content.Empty, state.value.notes)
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
        assertEquals(1, state.value.trash?.size)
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
