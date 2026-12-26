package app.chirl.model

import app.chirl.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardsTest {
    private fun person(id: String, vararg numbers: String) = Person(id, id, numbers.first(), otherNumbers = numbers.drop(1))

    private val digits = { it: String -> it.filter(Char::isDigit) }

    @Test
    fun sortsNewFromSaved() {
        val file = listOf(person("asha", "1"), person("mum", "9", "77"), person("asha again", "2", "1"), person("leela", "3", "4"))
        val result = incoming(file, listOf(person("Mum", "7-7")), digits)
        assertEquals(listOf("asha", "leela"), result.fresh.map { it.id })
        assertEquals(listOf("mum" to "Same number", "asha again" to "Twice in this file"), result.known.map { it.first.id to it.second })
    }

    @Test
    fun aNumberWithoutAKeyMatchesNobody() {
        // Two people whose numbers cannot be read must not count as one.
        val result = incoming(listOf(person("a", "x"), person("b", "y")), listOf(person("c", "z")), digits)
        assertEquals(2, result.fresh.size)
        assertTrue(incoming(emptyList(), emptyList(), digits).fresh.isEmpty())
    }

    @Test
    fun oneCardKeepsEachNumberOnce() {
        assertEquals(listOf("98 000", "77"), cardNumbers(listOf(" 98 000", "98-000", "", "none", "77"), digits))
        assertTrue(cardNumbers(listOf("", " "), digits).isEmpty())
        assertEquals(40, cardNumbers(List(80) { "${it % 40}" }, digits).size)
    }
}
