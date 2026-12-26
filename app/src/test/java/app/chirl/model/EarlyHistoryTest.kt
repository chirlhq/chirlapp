package app.chirl.model

import app.chirl.Access
import app.chirl.AppState
import app.chirl.Content
import app.chirl.Feed
import app.chirl.Grant
import app.chirl.Interaction
import app.chirl.NewestFeed
import app.chirl.Person
import app.chirl.content
import app.chirl.glance
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** The first screens do not wait for a long history. */
class EarlyHistoryTest {
    private val state = MutableStateFlow(AppState(grants = Access.entries.associateWith { Grant.Ready }))
    private val open = CompletableDeferred<Unit>()

    private fun call(i: Int) = Interaction("call-$i", "", "Missed call", "", "1", 1000L - i, address = "1", missed = true)

    private fun text(i: Int) = Interaction("sms-$i", "", "Hi $i", "", "2", 2000L - i, address = "2")

    /** Gives its newest at once, and the rest when [open] says so. */
    private fun slow(all: List<Interaction>) =
        object : NewestFeed<Interaction> {
            override suspend fun load(): Content<List<Interaction>> {
                open.await()
                return all.content()
            }

            override suspend fun newest(count: Int) = all.take(count).content()
        }

    private fun TestScope.history(calls: Feed<Interaction>, messages: Feed<Interaction>) =
        History(backgroundScope, state, Feed { listOf(Person("p", "Asha", "1")).content() }, calls, messages) { events, people ->
            if (events !is Content.Ready) events
            else events.value.map { e -> e.copy(personId = people.find { it.phone == e.number }?.id.orEmpty()) }.content()
        }

    @Test
    fun theNewestShowBeforeTheWholeIsRead() = runTest {
        val history = history(slow(List(1000, ::call)), slow(List(900, ::text)))
        val whole = launch { history.reload(*Part.entries.toTypedArray()) }
        val early = state.first { it.early != null }
        // Everything that needs the whole history still waits.
        assertEquals(Content.Loading, early.calls)
        assertEquals(emptyList<Interaction>(), early.events)
        val shown = early.glance()
        assertEquals(200, (shown.calls as Content.Ready).value.size)
        assertEquals(400, shown.events.size)
        assertEquals("p", shown.events.first { it.id == "call-0" }.personId)
        open.complete(Unit)
        whole.join()
        assertNull(state.value.early)
        assertEquals(1900, state.value.glance().events.size)
    }

    @Test
    fun oneThatFailsAtFirstKeepsLoading() = runTest {
        val broken =
            object : NewestFeed<Interaction> {
                override suspend fun load(): Content<List<Interaction>> {
                    open.await()
                    return listOf(call(0)).content()
                }

                override suspend fun newest(count: Int): Content<List<Interaction>> = throw java.io.IOException()
            }
        val history = history(broken, slow(List(3, ::text)))
        val whole = launch { history.reload(*Part.entries.toTypedArray()) }
        assertEquals(Content.Loading, state.first { it.early != null }.glance().calls)
        open.complete(Unit)
        whole.join()
        assertEquals(1, (state.value.calls as Content.Ready).value.size)
    }

    @Test
    fun aNewCallLeavesTheTextsAsTheyWere() = runTest {
        open.complete(Unit)
        var calls = listOf(call(1))
        val history = history(Feed { calls.content() }, slow(List(3, ::text)))
        history.reload(*Part.entries.toTypedArray())
        val before = state.value
        calls = listOf(call(0), call(1))
        history.reload(Part.Calls)
        assertSame(before.messages, state.value.messages)
        assertSame(before.conversations, state.value.conversations)
        assertEquals(5, state.value.events.size)
    }
}
