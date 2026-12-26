package app.chirl.smart

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    private val today = LocalDate.of(2026, 12, 24)

    @Test
    fun aSettingIsFoundByWhatIsInsideIt() {
        assertTrue(fits("dark", "Look and feel", "Chirl green", "colour theme dark light"))
        assertTrue(fits("look fe", "Look and feel"))
        assertTrue(fits("FEEL look", "Look and feel"))
        assertTrue(fits(" ", "Look and feel"))
    }

    @Test
    fun everyWordHasToFitFromItsStart() {
        assertFalse(fits("dark sim", "Look and feel", "dark light"))
        assertFalse(fits("eel", "Look and feel"))
    }

    @Test
    fun remindersSayWhatIsNear() {
        val tomorrow = today.plusDays(1)
        assertEquals("1 due now, 2 tomorrow", remindersAhead(listOf(tomorrow, tomorrow, today.plusDays(9)), 1, today))
        assertEquals("2 due now, 1 later today", remindersAhead(listOf(today, tomorrow), 2, today))
        assertEquals("Next one in 9 days", remindersAhead(listOf(today.plusDays(9), today.plusDays(12)), 0, today))
        assertEquals("Nothing to remember", remindersAhead(emptyList(), 0, today))
    }
}
