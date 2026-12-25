package app.chirl

import org.junit.Assert.*
import org.junit.Test

class OwnersTest {
    private val ours = Person("local:1", "Riya Shah", "9811122233")
    private val phones = Person("7", "riya shah ", "9811122233", lookupUri = "content://contacts/7")
    private val other = Person("8", "Akash Mehta", "9811122233", lookupUri = "content://contacts/8")

    @Test
    fun oneOwnerIsTheOwner() {
        assertNull(soleOwner(emptyList()))
        assertEquals(ours, soleOwner(listOf(ours, ours)))
    }

    @Test
    fun aCopyOnThePhoneKeepsTheName() {
        assertEquals(phones, soleOwner(listOf(ours, phones)))
        assertEquals(phones, soleOwner(listOf(phones, ours)))
    }

    @Test
    fun twoPeopleShareANumberWithoutOwningIt() {
        assertNull(soleOwner(listOf(ours, other)))
        assertNull(soleOwner(listOf(ours, phones, other)))
        assertNull(soleOwner(listOf(ours.copy(name = ""), phones.copy(name = ""))))
    }

    @Test
    fun cardsCarryBirthdaysInOneForm() {
        assertEquals("", cardBirthday(""))
        assertEquals("1990-04-12", cardBirthday("1990-04-12"))
        assertEquals("1990-04-12", cardBirthday("12 April 1990"))
        assertEquals("--04-12", cardBirthday("12 April"))
        assertEquals("someday", cardBirthday("someday"))
    }

    @Test
    fun aGroupChatOpensFromItsLink() {
        assertEquals(Screen(Page.Chat, "+15550100"), linkTarget("/chat/+15550100"))
        assertNull(linkTarget("/chat/"))
        assertNull(linkTarget("/nothing"))
    }
}
