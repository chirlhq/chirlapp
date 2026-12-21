package app.chirl.model

import app.chirl.Access
import app.chirl.AppState
import app.chirl.Content
import app.chirl.Feed
import app.chirl.Grant
import app.chirl.Interaction
import app.chirl.RowFeed
import app.chirl.content
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryRowsTest {
    private val state = MutableStateFlow(AppState(grants = Access.entries.associateWith { Grant.Ready }))
    private val reads = java.util.Collections.synchronizedList(mutableListOf<String>())
    private fun sms(id: Long, time: Long) = Interaction("sms-$id", "", "Hi", "", "2", time, address = "2")

    /** The phone's table, which a test changes behind the app's back. */
    private var table = listOf(sms(1, 10))

    private fun TestScope.history() =
        History(
            backgroundScope,
            state,
            Feed { emptyList<app.chirl.Person>().content() },
            Feed { emptyList<Interaction>().content() },
            object : RowFeed<Interaction> {
                override suspend fun load(): Content<List<Interaction>> {
                    reads += "all"
                    return table.sortedByDescending { it.timestamp }.content()
                }

                override suspend fun rows(ids: Set<Long>): List<Interaction> {
                    reads += "rows $ids"
                    return table.filter { it.id.removePrefix("sms-").toLong() in ids }
                }

                override suspend fun count() = table.size
            },
        ) { events, _ -> events }

    private fun shown() = (state.value.messages as Content.Ready).value.map { it.id }

    /** Waits for the next load to reach the screen. */
    private suspend fun History.after(vararg changes: Change) {
        val was = state.value
        changes.forEach(::changed)
        state.first { it !== was }
    }

    @Test
    fun aNewTextIsReadAlone() = runTest {
        val history = history()
        history.reload(*Part.entries.toTypedArray())
        reads.clear()
        table = table + sms(2, 20)
        // Android reports the text, and the shared address as well.
        history.after(Change.Row(2), Change.Hint)
        assertEquals(listOf("rows [2]"), reads)
        assertEquals(listOf("sms-2", "sms-1"), shown())
    }

    @Test
    fun anUnreportedChangeReadsEverything() = runTest {
        val history = history()
        history.reload(*Part.entries.toTypedArray())
        reads.clear()
        // Text 2 arrives, and text 1 goes with no word of it, so the counts disagree.
        table = listOf(sms(2, 20))
        history.after(Change.Row(2))
        assertEquals(listOf("rows [2]", "all"), reads)
        assertEquals(listOf("sms-2"), shown())
    }

    @Test
    fun aHintAloneReadsEverything() = runTest {
        val history = history()
        history.reload(*Part.entries.toTypedArray())
        reads.clear()
        // A chat was deleted, say: nothing names a text.
        table = emptyList()
        history.after(Change.Hint)
        assertEquals(listOf("all"), reads)
    }
}
