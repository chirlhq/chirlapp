package app.chirl.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class MutedHashTest {
    @Test
    fun theSameChatAlwaysGivesTheSameHash() {
        assertEquals(mutedHash("+15550100"), mutedHash("+15550100"))
        assertNotEquals(mutedHash("+15550100"), mutedHash("+15550101"))
    }

    @Test
    fun theCopyNamesNoNumber() {
        assertFalse("5550100" in mutedHash("+15550100"))
        assertEquals(64, mutedHash("+15550100").length)
    }
}
