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
    fun aPictureCloseToTheShapeOfTheViewFillsIt() {
        val (x, y) = place(300 to 400, 480 to 640)
        assertEquals(1f, x, .001f)
        assertEquals(1f, y, .001f)
    }

    @Test
    fun aPictureThatWouldLoseMuchStaysWhole() {
        // An upright 3:4 picture on a tall phone, which used to be zoomed until it filled the screen.
        val put = place(1200 to 2800, 240 to 320)
        assertEquals(1f, put.x, .001f)
        assertEquals(1600f, put.height, .5f)
        assertEquals(1600f / 2800, put.y, .001f)
    }

    @Test
    fun ourPictureTurnsWithTheDisplayAndKeepsItsShape() {
        val put = place(400 to 300, 240 to 320, turn = 1)
        assertEquals(-90f, put.degrees, 0f)
        // Before turning it is 300 wide and 400 high, which lies exactly in the view afterwards.
        assertEquals(300f, put.x * 400, .5f)
        assertEquals(400f, put.y * 300, .5f)
        assertEquals(300f, put.height, .5f)
    }

    @Test
    fun thePreviewIsSharpAndHasTheShapeThatIsSent() {
        val sizes = listOf(352 to 288, 640 to 480, 960 to 720, 1280 to 720, 1280 to 960, 4000 to 3000)
        assertEquals(960 to 720, previewSize(sizes, 320 to 240))
        assertEquals(1280 to 720, previewSize(sizes, 360 to 640))
        assertEquals(320 to 240, previewSize(emptyList(), 240 to 320))
    }

    @Test
    fun theVideoCardFitsItsSpace() {
        assertEquals(300f to 400f, frame(300f, 900f, 3 to 4))
        assertEquals(300f to 400f, frame(900f, 400f, 3 to 4))
        assertEquals(400f to 300f, frame(400f, 900f, 4 to 3))
    }

    @Test
    fun aDraggedPictureGoesToTheNearestCorner() {
        assertEquals(0, corner(10f, 10f, 300f, 400f))
        assertEquals(1, corner(290f, 10f, 300f, 400f))
        assertEquals(2, corner(10f, 390f, 300f, 400f))
        assertEquals(3, corner(290f, 390f, 300f, 400f))
    }
}
