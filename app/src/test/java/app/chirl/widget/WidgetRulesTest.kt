package app.chirl.widget

import app.chirl.Person
import app.chirl.reminders.Reminder
import org.junit.Assert.*
import org.junit.Test

class WidgetRulesTest {
    private val sam = Person("a", "Sam", "123", otherNumbers = listOf("45 6"))
    private val lee = Person("b", "Lee", "123")

    private fun allowed(number: String, vararg people: Person) =
        canCall(people.toList(), sam.id, number) { a, b ->
            a.filter(Char::isDigit) == b.filter(Char::isDigit)
        }

    @Test
    fun acceptsEitherNumberWithDifferentFormatting() {
        assertTrue(allowed("123", sam))
        assertTrue(allowed("456", sam))
    }

    @Test
    fun refusesMissingChangedOrAmbiguousOwners() {
        val changed = sam.copy(phone = "789")
        assertFalse(allowed("123"))
        assertFalse(allowed("123", changed))
        assertFalse(allowed("123", lee))
        assertFalse(allowed("123", changed, lee))
        assertFalse(allowed("123", sam, lee))
        assertFalse(allowed("", sam.copy(phone = "")))
    }

    @Test
    fun aLowWidgetKeepsTheFaceAndDropsTheName() {
        assertTrue(namesFit(112, 1f))
        assertFalse("one low row", namesFit(80, 1f))
        assertFalse("large text would leave no face", namesFit(100, 2f))
        assertTrue(faceFits(320))
        assertFalse(faceFits(180))
    }

    @Test
    fun aReminderShowsOnlyWholeLines() {
        assertEquals("what and when", 2, wholeLines(88, 1f))
        assertEquals("what and when on one low row", 2, wholeLines(72, 1f))
        assertEquals("a long one may take two lines", 3, wholeLines(110, 1f))
        assertEquals("large text keeps what it is about", 1, wholeLines(88, 2f))
        assertEquals("never nothing", 1, wholeLines(40, 2f))
    }

    @Test
    fun earliestPendingIncludesOverdueItems() {
        val done = Reminder("1", "Done", 1, completedAt = 2)
        val early = Reminder("2", "Early", 3, notified = true)
        val later = Reminder("3", "Later", 4)
        assertEquals(early, nextReminder(listOf(later, done, early)))
        assertNull(nextReminder(listOf(done)))
        assertNull(nextReminder(emptyList()))
    }
}
