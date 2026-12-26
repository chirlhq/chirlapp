package app.chirl.model

import app.chirl.AppState
import app.chirl.Content
import app.chirl.Interaction
import app.chirl.Preferences
import app.chirl.content
import app.chirl.phone.callGroups
import app.chirl.withActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListsTest {
    private val now = System.currentTimeMillis()

    private fun call(i: Int, number: String, label: String = "Outgoing call, 2m 0s", ago: Long = i * 60_000L) =
        Interaction("call-$i", number, label, "", number, now - ago, address = number, missed = label.startsWith("Missed"), via = if (i % 2 == 0) "one" else "two")

    private fun state(vararg calls: Interaction) =
        AppState(prefs = Preferences(suggestions = true), calls = calls.toList().content(), messages = Content.Empty).withActivity()

    @Test
    fun aRowThatNeedsYouIsNotListedTwice() {
        val list = activityList(state(call(1, "1", "Missed call"), call(2, "1", "Missed call"), call(3, "2")), now)
        assertEquals(listOf("call-1"), list.needs.map { it.key })
        assertEquals(listOf("call-3"), list.people.map { it.id })
        assertEquals(1, list.news.count)
    }

    @Test
    fun callsInARowShareALineOnlyOnOneDay() {
        val day = 24 * 3_600_000L
        val groups = callGroups(listOf(call(1, "1", ago = 0), call(2, "1", ago = 1), call(3, "2", ago = 2), call(4, "1", ago = 3 * day), call(5, "1", ago = 4 * day)))
        assertEquals(listOf(2, 1, 1, 1), groups.map { it.size })
    }

    @Test
    fun aFilterChangesOnlyTheChosenList() = runTest {
        val filter = MutableStateFlow("")
        val lists = Lists(backgroundScope, MutableStateFlow(state(call(1, "1"), call(2, "2"), call(3, "3"))), filter, StandardTestDispatcher(testScheduler))
        val all = lists.calls.first { it != null }!!
        assertEquals(3, all.chosen.days.sumOf { it.second.size })
        assertTrue(all.whole)
        filter.value = "one"
        val one = lists.calls.first { it?.chosen?.filter == "one" }!!
        assertEquals(1, one.chosen.days.sumOf { it.second.size })
        assertEquals(3, one.all.days.sumOf { it.second.size })
    }

    @Test
    fun theFirstCallsAreMarkedAsNotTheWhole() {
        val early = state(call(1, "1"))
        assertFalse(callList(AppState(early = early).let { it.copy(calls = early.calls) }, "", now).whole)
    }
}
