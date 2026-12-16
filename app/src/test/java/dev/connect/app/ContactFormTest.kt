package dev.connect.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ContactFormTest {
    @Test
    fun validatesMobileInput() {
        assertTrue(validMobile("+91 98765 43210"))
        listOf("", "1", "abcd1234567", "+1+23456789", "1234567890123456").forEach {
            assertFalse(validMobile(it))
        }
    }

    @Test
    fun avatarInitialsFollowName() {
        assertEquals("MS", initials("  mira    sen "))
        assertEquals("A", initials("a"))
    }

    @Test
    fun knownLinksAreAllowlisted() {
        assertEquals(Screen(Page.AddContact), linkTarget("/contacts/new"))
        assertNull(linkTarget("/contacts/new/secret"))
        assertNull(linkTarget("/call/123"))
    }

    @Test
    fun accessRequiresBothEligibilityAndConsent() {
        assertEquals(Grant.NeedsHandler, roleState(true, false, true))
        assertEquals(Grant.Unavailable, roleState(false, true, false))
        assertEquals(Grant.Ask, roleState(true, true, false))
        assertEquals(Grant.Ready, roleState(true, true, true))
    }

    @Test
    fun feedHandlesEmptyPopulatedAndFailure() = runBlocking {
        assertEquals(Content.Empty, emptyList<Person>().content())
        assertTrue(PreviewData.state().people is Content.Ready)
        assertEquals(Content.Retry, safeLoad(Feed<Person> { error("offline") }))
    }
}
