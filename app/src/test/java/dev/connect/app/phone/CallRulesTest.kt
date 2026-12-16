package dev.connect.app.phone

import dev.connect.app.Interaction
import dev.connect.app.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallRulesTest {
    private val two = listOf("a", "b")

    @Test
    fun oneSimNeverAsks() {
        assertEquals(LineUse.Auto, chooseLine(ASK, "", listOf("a")))
        assertEquals(LineUse.Auto, chooseLine("", "", listOf("a")))
    }

    @Test
    fun thePersonsChoiceComesFirst() {
        assertEquals(LineUse.Line("b"), chooseLine("a", "b", two))
        assertEquals(LineUse.Line("a"), chooseLine("a", "", two))
        assertEquals(LineUse.Ask, chooseLine("a", ASK, two))
    }

    @Test
    fun aRemovedSimIsNeverReplacedSilently() {
        assertEquals(LineUse.Missing, chooseLine("gone", "", two))
        assertEquals(LineUse.Missing, chooseLine("gone", "", listOf("a")))
    }

    @Test
    fun withoutAnySimTheCallExplainsItself() =
        assertEquals(LineUse.Auto, chooseLine("gone", "", emptyList()))

    private val all = Preferences(filterSpam = true, silenceUnknown = true, silencePrivate = true)

    @Test
    fun savedPeopleAlwaysRing() = assertNull(screen("123", saved = true, forged = true, prefs = all))

    @Test
    fun everythingRingsUntilItIsTurnedOn() {
        assertNull(screen("", false, false, Preferences()))
        assertNull(screen("123", false, true, Preferences()))
    }

    @Test
    fun eachChoiceSilencesOnlyItsOwnCallers() {
        assertEquals(Silenced.Private, screen("", false, false, Preferences(silencePrivate = true)))
        assertNull(screen("123", false, false, Preferences(silencePrivate = true)))
        assertEquals(Silenced.Forged, screen("123", false, true, Preferences(filterSpam = true)))
        assertNull(screen("123", false, false, Preferences(filterSpam = true)))
        assertEquals(Silenced.Unknown, screen("123", false, false, Preferences(silenceUnknown = true)))
        assertNull(screen("", false, false, Preferences(silenceUnknown = true)))
    }

    private val now = 100L * 86_400_000

    private fun call(number: String, days: Int, label: String = "Missed call", person: String = "") =
        Interaction(
            "call-$number-$days",
            person,
            label,
            "",
            number,
            now - days * 86_400_000L,
            missed = label == "Missed call",
            address = number,
        )

    @Test
    fun onlyRepeatedUnansweredStrangersAreSuspects() {
        val calls =
            List(3) { call("1", it) } +
                List(2) { call("2", it) } +
                List(3) { call("3", it, person = "p") } +
                List(3) { call("4", it) } + call("4", 60, "Incoming call") +
                List(3) { call("5", it) } +
                List(3) { call("6", 20 + it) } +
                List(4) { call("7", it) }
        assertEquals(listOf("1" to 3), suspects(calls, now, setOf("5"), setOf("7")))
    }

    @Test
    fun alertsAreGroupedByCallerWithTheNewestFirst() {
        val groups =
            missedAlerts(
                listOf(MissedCall(1, "1", 10), MissedCall(2, "", 30), MissedCall(3, "1", 40)),
            ) { it }
        assertEquals(listOf("1", ""), groups.keys.toList())
        assertEquals(listOf(3L, 1L), groups.getValue("1").map { it.row })
    }

    @Test
    fun thePictureCoversTheViewWithoutStretching() {
        val (x, y) = cover(100 to 200, 200 to 100)
        assertEquals(4f, x, .001f)
        assertEquals(1f, y, .001f)
        val (a, b) = cover(200 to 100, 100 to 200)
        assertEquals(1f, a, .001f)
        assertTrue(b > 1f)
    }
}
