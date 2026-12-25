package app.chirl.phone

import app.chirl.smart.Arrived
import app.chirl.smart.Written
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class StrangerTest {
    private val clock = Clock(at("2026-12-24T15:00"), ZoneOffset.UTC)

    private fun at(time: String) = java.time.Instant.parse(time + ":00Z").toEpochMilli()

    private fun missed(time: String) = Moment.Talk("Missed call", End.Missed, at(time))

    private fun tried(time: String) = Moment.Talk("You called, no answer", End.Tried, at(time))

    private fun talked(time: String) = Moment.Talk("You talked for 15 minutes", End.Other, at(time))

    private fun text(body: String, time: String = "2026-12-24T07:46", mine: Boolean = false) = Moment.Text(body, mine, at(time))

    private fun card(
        story: Story? = Story(known = true),
        ask: Ask? = null,
        hidden: Boolean = false,
        faked: Boolean = false,
        unlocked: Boolean = true,
    ) = say(hidden, faked, unlocked, "India, mobile", story, ask, clock)

    private fun of(vararg events: Moment) = card(story(events.toList(), null))

    private val driver =
        Written(Arrived("JM-SHOPIX-S", null, "Ravi will bring your desk lamp", at("2026-12-24T09:12")), true, "Ravi will bring your desk lamp")

    @Test
    fun aNewNumberCanBeAsked() {
        val new = card()
        assertEquals("India, mobile. Never called or texted you.", new.about)
        assertEquals("Who’s this?", new.words)
        assertTrue(new.ask)
    }

    @Test
    fun newIsSaidOnlyWhenTheHistoryWasRead() {
        assertEquals("India, mobile.", card(Story()).about)
        assertEquals("India, mobile.", card(null).about)
    }

    @Test
    fun aCallAfterAMissedOneIsAnotherTry() {
        assertEquals("India, mobile. Trying again, missed at 12:32.", of(missed("2026-12-24T12:32")).about)
        assertEquals("India, mobile. Trying again, missed yesterday, 21:10.", of(missed("2026-12-23T21:10")).about)
        assertEquals(
            "India, mobile. Trying again, missed 3 times.",
            of(missed("2026-12-24T14:00"), text("Hi"), missed("2026-12-24T12:00"), missed("2026-12-24T11:00"), talked("2026-12-24T10:00")).about,
        )
    }

    @Test
    fun aCallAfterYoursIsACallBack() {
        val back = of(missed("2026-12-24T09:00"), tried("2026-12-24T11:05"))
        assertEquals("Calling you back", back.words)
        assertEquals("India, mobile. You called them at 11:05.", back.about)
        assertFalse(back.ask)
    }

    @Test
    fun oldCallsAreOnlyHistory() {
        assertEquals("India, mobile. Missed call, Monday, 12:32.", of(missed("2026-12-21T12:32")).about)
        assertEquals("India, mobile. You talked for 15 minutes, 1 Dec 2026.", of(talked("2026-12-01T10:57")).about)
    }

    @Test
    fun theirLastTextShowsButNeverACode() {
        assertEquals("Texted at 07:46: “Call me later”", of(text("Call me later")).under)
        assertEquals("You texted at 07:46: “Hello”", of(text("Hello", mine = true)).under)
        assertEquals("Texted at 07:46, a code.", of(text(HIDDEN)).under)
    }

    @Test
    fun aTextWithTheNumberIsOnlyAGuess() {
        val found = card(Story(known = true, found = driver))
        assertEquals("May be your Shopix driver", found.words)
        assertEquals("India, mobile. First time they call.", found.about)
        assertEquals("This number is in their text from 09:12 today, “Ravi will bring your desk lamp”.", found.under)
        assertEquals(Scene.Parcel, found.scene)
        assertFalse(found.ask)
    }

    @Test
    fun aGuessGivesWayToWhatIsKnown() {
        assertEquals("Who’s this?", card(Story(talked("2026-12-20T10:00"), known = true, found = driver)).words)
        assertEquals("Who’s this?", card(Story(known = true, found = driver, scam = at("2026-12-24T08:00"))).words)
        assertEquals(Scene.Warn, card(Story(known = true, found = driver), faked = true).scene)
    }

    @Test
    fun aFakeNumberIsWarnedAboutAndNeverAsked() {
        val fake = card(Story(known = true, scam = at("2026-12-24T08:00")), Ask(Sent.Yes, 0, "It is me"), faked = true)
        assertEquals("Careful, it may be a fake", fake.words)
        assertEquals("It sent you a text today that looks like a scam.", fake.under)
        assertFalse(fake.ask)
        assertNull(card(faked = true).under)
    }

    @Test
    fun theirAnswerComesFirst() {
        val back = card(Story(known = true, found = driver), Ask(Sent.Yes, 0, "Ravi, with your lamp"))
        assertEquals("“Ravi, with your lamp”", back.words)
        assertEquals("You asked who it is. They just wrote back:", back.about)
        assertEquals(Scene.Lit, back.scene)
    }

    @Test
    fun askingAgainNeedsAFailure() {
        assertFalse(card(ask = Ask(Sent.Going, 0)).ask)
        assertFalse(card(ask = Ask(Sent.Yes, 0)).ask)
        assertFalse(card(ask = Ask(Sent.Unsure, 0)).ask)
        assertTrue(card(ask = Ask(Sent.Failed, 0)).ask)
    }

    @Test
    fun aLockedPhoneShowsNothingPrivate() {
        val full = Story(missed("2026-12-24T12:32"), 1, text("Call me later"), known = true, found = driver, scam = at("2026-12-24T08:00"))
        val answered = Ask(Sent.Yes, 0, "Ravi, with your lamp")
        for (faked in listOf(false, true)) for (ask in listOf(null, answered)) {
            val all = card(full, ask, faked = faked, unlocked = false).toString()
            for (secret in listOf("Ravi", "lamp", "later", "12:32", "Shopix", "scam", "missed")) assertFalse(secret + " in " + all, secret in all)
        }
        assertTrue(card(full, answered, unlocked = false).locked)
        assertEquals("They wrote back", card(full, answered, unlocked = false).words)
    }

    @Test
    fun aHiddenNumberCannotBeAsked() {
        val none = card(hidden = true)
        assertFalse(none.ask)
        assertEquals("They hide their number.", none.under)
    }

    @Test
    fun missedCallsReadAsASentence() {
        assertEquals("Missed call from Mum", missedTitle("Mum", 1))
        assertEquals("Akash Mehta called twice", missedTitle("Akash Mehta", 2))
        assertEquals("Akash Mehta called 4 times", missedTitle("Akash Mehta", 4))
        assertEquals("1 unknown number", hushedTitle(1))
        assertEquals("2 unknown numbers", hushedTitle(2))
    }
}
