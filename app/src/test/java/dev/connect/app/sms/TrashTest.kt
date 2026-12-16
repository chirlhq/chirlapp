package dev.connect.app.sms

import org.junit.Assert.*
import org.junit.Test

class TrashTest {
    private val day = 24 * 3_600_000L
    private val entry = TrashEntry("a", "1", count = 1, preview = "Hi", deletedAt = 0)

    @Test
    fun keepsThirtyDays() {
        assertFalse(entry.expired(30 * day - 1))
        assertTrue(entry.expired(30 * day))
        assertEquals(30, entry.daysLeft(0))
        assertEquals(1, entry.daysLeft(30 * day - 1))
        assertFalse("clock moved back", entry.expired(-day))
    }

    @Test
    fun aReusedRowNumberIsNotTheSameMessage() {
        val old = TrashedMessage(false, 5, mapOf("date" to "1", "address" to "1", "body" to "Hi"))
        assertEquals(old.key, old.copy(id = 9).key)
        assertNotEquals(old.key, old.copy(values = old.values + ("date" to "2")).key)
    }

    @Test
    fun lateReportsForADeletedTextMatchNothing() {
        val gone = SendAttempt(1, 3, parts = 0, startedAt = 0)
        assertEquals(gone, gone.sentPart(0, ok = false))
        assertEquals(gone, gone.deliveredPart(0))
        assertFalse(gone.lost(Long.MAX_VALUE, restarted = true))
    }
}
