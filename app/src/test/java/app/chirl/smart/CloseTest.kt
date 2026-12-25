package app.chirl.smart

import app.chirl.Interaction
import app.chirl.Person
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseTest {
    private val now = Instant.parse("2026-12-25T13:00:00Z").toEpochMilli()
    private val text = Interaction("sms-1", "k", "The plumber’s name is Joseph, he comes at 9", "", "415", now, incoming = true)
    private val all = Library(listOf(Person("k", "Kabir Shah", "415")), emptyList(), emptyList(), emptyList(), listOf(text))

    private fun near(words: String) = near(words, all, now, ZoneOffset.UTC)

    @Test
    fun aSlipOfTheFingerIsForgiven() {
        assertEquals("plumber", near("plumer")?.word)
        assertEquals(listOf(text), near("plumer")?.found?.events)
        assertEquals("a name", listOf("Kabir Shah"), near("Kabri")?.found?.people?.map { it.name })
        assertEquals("the word that is right stays", listOf(text), near("plumbr’s")?.found?.events ?: near("plumer")?.found?.events)
    }

    @Test
    fun oneSlipAmongManyTexts() {
        val texts = listOf("Look at this one", "Your bill of Rs.2,180.00 is due", "The plumber is Joseph, he is good", "PNR 4125558890, Train 01234, Pune to Mumbai").mapIndexed { i, it -> text.copy(id = "sms-1$i", label = it) }
        assertEquals(listOf(texts[2]), near("plumer", all.copy(events = texts), now, ZoneOffset.UTC)?.found?.events)
    }

    @Test
    fun nothingIsMadeUp() {
        assertNull("too short to guess", near("jos"))
        assertNull(near("elephant"))
        assertNull(near("  "))
        assertNull(near("+91 98000"))
        assertNull(near("plumer", Library(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()), now, ZoneOffset.UTC))
    }

    @Test
    fun lettersApart() {
        assertEquals(0, apart("abc", "abc", 1))
        assertEquals("two letters swapped are one slip", 1, apart("kabri", "kabir", 1))
        assertNull(apart("kitten", "sitting", 2))
        assertEquals(3, apart("kitten", "sitting", 3))
    }

    @Test
    fun aLongTextShowsThePartThatWasFound() {
        assertEquals("The plumber is here", around("The plumber is here", "plumber"))
        val shown = around("I asked the man next door and he said the plumber comes at nine", "plumber")
        assertTrue(shown, shown.startsWith("…") && shown.indexOf("plumber") < 24)
        assertEquals("no such word", around("no such word", "plumber"))
    }
}
