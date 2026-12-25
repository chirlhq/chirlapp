package app.chirl.model

import app.chirl.Note
import app.chirl.NotesRepository
import app.chirl.content
import app.chirl.data.written
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class NotePadTest {
    private class Memory : NotesRepository {
        var notes = emptyList<Note>()
        var writes = 0
        var broken = false

        override suspend fun load() = notes.content()

        override suspend fun put(note: Note) = write(note)

        override suspend fun write(note: Note) {
            if (broken) error("locked")
            writes++
            notes = notes.written(note)
        }

        override suspend fun move(from: String, to: String) = Unit

        override suspend fun deleteOf(person: String) = Unit

        override suspend fun delete(id: String) {
            if (broken) error("locked")
            notes = notes.filterNot { it.id == id }
        }
    }

    private val store = Memory()

    private fun note(text: String) = Note("n", "a", text, 1)

    private fun TestScope.pad() = NotePad(backgroundScope, store).also { runCurrent() }

    @Test
    fun lettersTypedTogetherAreSavedOnce() = runTest {
        val pad = pad()
        listOf("T", "Te", "Tea").forEach { pad.write(note(it)) }
        assertTrue(pad.waiting.value.isNotEmpty())
        advanceTimeBy(600)
        assertEquals(listOf(note("Tea")), store.notes)
        assertEquals(1, store.writes)
        assertTrue(pad.waiting.value.isEmpty())
    }

    @Test
    fun leavingSavesAtOnce() = runTest {
        val pad = pad()
        pad.write(note("Tea"))
        assertTrue(pad.save())
        assertEquals("Tea", store.notes.single().text)
    }

    @Test
    fun wordsThatCouldNotBeSavedGoOnWaiting() = runTest {
        val pad = pad()
        store.broken = true
        pad.write(note("Tea"))
        advanceTimeBy(600)
        assertTrue(pad.failed.value)
        assertEquals("Tea", pad.waiting.value["n"]?.text)
        store.broken = false
        assertTrue(pad.save())
        assertFalse(pad.failed.value)
        assertEquals("Tea", store.notes.single().text)
    }

    @Test
    fun anEmptiedNoteKeepsItsWordsUntilItIsDeleted() = runTest {
        store.notes = listOf(note("Tea"))
        val pad = pad()
        pad.write(note(" "))
        advanceTimeBy(600)
        assertEquals("Tea", store.notes.single().text)
    }

    @Test
    fun aDeletedNoteDoesNotComeBack() = runTest {
        store.notes = listOf(note("Tea"))
        val pad = pad()
        pad.write(note("Green tea"))
        pad.delete("n")
        advanceTimeBy(600)
        assertEquals(emptyList<Note>(), store.notes)
    }
}
