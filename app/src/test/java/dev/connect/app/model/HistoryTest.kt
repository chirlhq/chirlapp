package dev.connect.app.model

import dev.connect.app.Access
import dev.connect.app.AppState
import dev.connect.app.Content
import dev.connect.app.Feed
import dev.connect.app.Grant
import dev.connect.app.Interaction
import dev.connect.app.Person
import dev.connect.app.content
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private val ready = Access.entries.associateWith { Grant.Ready }
    private val state = MutableStateFlow(AppState(grants = ready))
    private val reads = java.util.Collections.synchronizedList(mutableListOf<String>())
    private var people = listOf(Person("p", "Asha", "1"))
    private var calls: suspend () -> List<Interaction> = {
        listOf(Interaction("call-1", "", "Missed call", "", "1", 5, address = "1"))
    }

    private fun TestScope.history() =
        History(
            backgroundScope,
            state,
            Feed { reads += "people"; people.content() },
            Feed { reads += "calls"; calls().content() },
            Feed {
                reads += "messages"
                listOf(Interaction("sms-1", "", "Hi", "", "2", 9, address = "2")).content()
            },
        ) { events, people ->
            if (events !is Content.Ready) events
            else
                events.value
                    .map { e -> e.copy(personId = people.find { it.phone == e.number }?.id.orEmpty()) }
                    .content()
        }

    private fun shownCalls() = (state.value.calls as Content.Ready).value

    @Test
    fun aNewCallReadsOnlyCalls() = runTest {
        val history = history()
        history.reload(*Part.entries.toTypedArray())
        assertEquals(listOf("sms-1", "call-1"), state.value.events.map { it.id })
        reads.clear()
        calls = { listOf(Interaction("call-2", "", "Missed call", "", "1", 20, address = "1")) }
        history.changed(Part.Calls)
        state.first { it.events.first().id == "call-2" }
        assertEquals(listOf("calls"), reads)
        assertEquals("p", shownCalls().single().personId)
    }

    @Test
    fun aNewContactNamesOldCallsWithoutReadingThemAgain() = runTest {
        people = emptyList()
        val history = history()
        history.reload(*Part.entries.toTypedArray())
        assertEquals("", shownCalls().single().personId)
        reads.clear()
        people = listOf(Person("new", "Ravi", "1"))
        history.reload(Part.People)
        assertEquals("new", shownCalls().single().personId)
        assertEquals(listOf("people"), reads)
    }

    @Test
    fun accessTakenAwayDuringALoadStaysHidden() = runTest {
        val history = history()
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val old = calls
        calls = { started.complete(Unit); gate.await(); old() }
        val load = launch { history.reload(*Part.entries.toTypedArray()) }
        started.await()
        state.update { it.copy(grants = ready + (Access.Phone to Grant.Ask)) }
        gate.complete(Unit)
        load.join()
        assertEquals(Content.Denied(Access.Phone), state.value.calls)
        assertEquals(listOf("sms-1"), state.value.events.map { it.id })
    }

    @Test
    fun endlessChangesCannotStopALoad() = runTest {
        var started = 0
        var finished = 0
        val reloader =
            Reloader<Int>(backgroundScope, wait = 60) { started++; delay(200); finished++ }
        repeat(100) {
            reloader.changed(setOf(1))
            advanceTimeBy(20)
        }
        // 100 changes in two seconds become about one load for each 260 ms.
        assertTrue("$finished", finished in 6..8)
        advanceTimeBy(1000)
        runCurrent()
        assertEquals(started, finished)
    }

    @Test
    fun aChangeDuringALoadIsLoadedAfterwards() = runTest {
        val loads = mutableListOf<Set<Int>>()
        val reloader = Reloader<Int>(backgroundScope, wait = 0) { loads += it; delay(100) }
        reloader.changed(setOf(1))
        advanceTimeBy(50)
        reloader.changed(setOf(2))
        reloader.changed(setOf(3))
        advanceTimeBy(500)
        assertEquals(listOf(setOf(1), setOf(2, 3)), loads)
    }
}
