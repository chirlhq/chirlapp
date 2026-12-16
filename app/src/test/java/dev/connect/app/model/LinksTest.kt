package dev.connect.app.model

import dev.connect.app.Person
import dev.connect.app.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    private fun person(id: String, name: String, vararg numbers: String) =
        Person(id, name, numbers.first(), otherNumbers = numbers.drop(1))

    @Test
    fun followsAMergedContact() {
        val links = mapOf("old" to "lookup/a", "gone" to "lookup/b", "here" to "lookup/c")
        val result =
            moved(links, setOf("old", "gone", "here", "never"), setOf("here", "new")) {
                if (it == "lookup/a") "new" else null
            }
        assertEquals(mapOf("old" to "new"), result)
    }

    @Test
    fun neverFollowsToSomeoneWhoIsNotListed() {
        assertTrue(moved(mapOf("old" to "x"), setOf("old"), setOf("a")) { "b" }.isEmpty())
    }

    @Test
    fun choicesMoveButKeepTheNewPersonsOwn() {
        val prefs =
            Preferences(
                favourites = mapOf("a" to true, "b" to false),
                preferred = mapOf("a" to "1", "c" to "3"),
            )
        val result = prefs.moved("a", "b")
        assertEquals(mapOf("b" to false), result.favourites)
        assertEquals(mapOf("b" to "1", "c" to "3"), result.preferred)
    }

    @Test
    fun joiningKeepsEveryNumberOnce() {
        val keep = person("a", "Riya Shah", "1", "2").copy(email = "r@x.in")
        val gone = person("b", "Riya", "2", "3").copy(email = "other@x.in", company = "Acme")
        val result = joined(keep, gone, String::equals)
        assertEquals("a", result.id)
        assertEquals("1", result.phone)
        assertEquals(listOf("2", "3"), result.otherNumbers)
        assertEquals("r@x.in", result.email)
        assertEquals("Acme", result.company)
    }

    @Test
    fun findsDuplicatesByNumberOrFullName() {
        val people =
            listOf(
                person("a", "Riya Shah", "1"),
                person("b", "Riya", "1", "2"),
                person("c", "Home", "2"),
                person("d", "Akash  Mehta", "5"),
                person("e", "akash mehta", "6"),
                person("f", "Mum", "7"),
                person("g", "Mum", "8"),
            )
        val groups = duplicates(people) { it }.map { g -> g.map { it.id } }
        // A single word such as "Mum" is too common to be a match on its own.
        assertEquals(listOf(listOf("a", "b", "c"), listOf("d", "e")), groups)
    }
}
