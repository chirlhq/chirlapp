package dev.connect.app.model

import dev.connect.app.Person
import org.junit.Assert.assertEquals
import org.junit.Test

class LettersTest {
    private fun filed(vararg names: String) =
        names.map { Person(it, it, "") }.byLetter().map { (title, people) ->
            title to people.map { it.name }
        }

    @Test
    fun lettersComeBeforeNumbers() =
        assertEquals(
            listOf(
                "A" to listOf("Akash", "amma"),
                "B" to listOf("Bela"),
                "Z" to listOf("Zoya"),
                "र" to listOf("रिया"),
                "Numbers" to listOf("", "24x7 Help", "+91 98765 43210"),
            ),
            filed("24x7 Help", "Zoya", "+91 98765 43210", "amma", "रिया", "", "Bela", "Akash"),
        )

    @Test
    fun ignoresCaseAccentsAndSigns() =
        assertEquals(
            listOf("E" to listOf("eden", "Élan", "(Eve)")),
            filed("(Eve)", "Élan", "eden"),
        )
}
