package app.chirl.data

import app.chirl.Note
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class NotebookTest {
    private val tea = Note("n", "a", "Tea", 7)
    private val free = Note("f", "", "Buy stamps", 8)
    private val all = listOf(tea, free)

    @Test
    fun notesFromBeforeStillLoad() {
        val old = """[{"id":"n","personId":"a","text":"Tea","timestamp":7},{"id":"o","personId":"b","text":"Milk"}]"""
        assertEquals(listOf(tea, Note("o", "b", "Milk")), readNotes(old))
    }

    @Test
    fun notesOfALaterVersionLoadToo() =
        assertEquals(listOf(tea), readNotes("""[{"id":"n","personId":"a","text":"Tea","timestamp":7,"colour":"red"}]"""))

    @Test
    fun aRoundTripKeepsEverything() = assertEquals(all, readNotes(Json.encodeToString(all)))

    @Test
    fun newWordsKeepThePersonAndTheDate() {
        // The contacts were merged while someone was writing.
        val moved = all.moved("a", "b")
        assertEquals(listOf(Note("n", "b", "Green tea", 7, said = 9), free), moved.written(Note("n", "a", "Green tea", 99, said = 9)))
        assertEquals(all + Note("x", "", "New"), all.written(Note("x", "", "New")))
    }

    @Test
    fun aNoteAboutNobodyIsNeverMovedOrDeletedWithAPerson() {
        assertEquals(all, all.moved("", "b"))
        assertEquals(all, all.moved("a", ""))
        assertEquals(all, all.without(""))
        assertEquals(listOf(free), all.without("a"))
    }
}
