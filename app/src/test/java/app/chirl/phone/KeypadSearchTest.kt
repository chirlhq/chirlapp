package app.chirl.phone

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.input.TextFieldValue
import app.chirl.Interaction
import app.chirl.Person
import org.junit.Assert.*
import org.junit.Test

class KeypadSearchTest {
    @Test
    fun dialCursorSurvivesFormatting() {
        for (text in listOf("", "*123#", "(202) 555-0137", "+91 98111 22233")) {
            val offsets = DialOffsets(text)
            val count = text.count { it in "0123456789+*#" }
            for (i in 0..count) {
                assertEquals(i, offsets.transformedToOriginal(offsets.originalToTransformed(i)))
            }
            for (i in 0..text.length) {
                assertEquals(text.take(i).count { it in "0123456789+*#" }, offsets.transformedToOriginal(i))
            }
        }
    }

    @Test
    fun twoNumbersNeverBecomeOne() {
        assertEquals("9811122233", copiedNumber("Riya 98111 22233\n98222 44455"))
        val typed = Dialled(mutableStateOf(TextFieldValue()))
        typed.fill("Riya\n98111 22233\n98222 44455")
        assertEquals("9811122233", typed.number)
    }

    private val akash = Person("a", "Akash Mehta", "+91 90000 01230")
    private val riya = Person("r", "Riya Shah", "9811122233")
    private val jose = Person("j", "José", "9822244455")
    private val people = listOf(riya, jose, akash)

    private fun names(typed: String, calls: List<Interaction> = emptyList()) =
        suggestions(typed, people, calls, key = { it.filter(Char::isDigit).takeLast(10) }).map { it.name }

    @Test
    fun spellsNames() {
        assertEquals(listOf(0, 1, 2), matchName("Akash Mehta", "252"))
        assertEquals("surname", listOf(6, 7), matchName("Akash Mehta", "63"))
        assertEquals("initials", listOf(0, 6), matchName("Akash Mehta", "26"))
        assertEquals("start of both", listOf(0, 1, 6, 7), matchName("Akash Mehta", "2563"))
        assertEquals("accent", listOf(0, 1, 2, 3), matchName("José", "5673"))
        assertNull("middle of a word", matchName("Akash Mehta", "527"))
        assertNull(matchName("", "2"))
        assertNull(matchName("Akash", "1"))
    }

    @Test
    fun findsNumbersThroughSpaces() {
        assertEquals(listOf(4, 5, 6, 7, 8, 10), matchDigits("+91 90000 01230", "900000"))
        assertEquals(listOf("Akash Mehta"), names("1230"))
    }

    @Test
    fun nameComesBeforeNumber() {
        // 25 spells "Ak" and nobody has it in a number. 98 starts two numbers.
        assertEquals(listOf("Akash Mehta"), names("25"))
        assertEquals(listOf("José", "Riya Shah"), names("98"))
    }

    @Test
    fun recentPeopleComeFirstAmongEquals() {
        val calls = listOf(Interaction("call-1", "r", "", "", riya.phone, 5, address = "x"))
        assertEquals(listOf("Riya Shah", "José"), names("98", calls))
        assertEquals("nothing typed", listOf("Riya Shah"), names("", calls))
    }

    @Test
    fun includesUnsavedRecentNumbersOnce() {
        val call = Interaction("call-1", "", "", "", "7000012345", 5, address = "7000012345")
        assertEquals(listOf("7000012345"), names("70000", listOf(call, call.copy(id = "call-2"))))
    }

    @Test
    fun knowsANumberTypedWithAnotherPrefix() =
        assertEquals(listOf("Riya Shah"), names("09811122233"))

    @Test
    fun symbolsAreNotNames() = assertEquals(emptyList<String>(), names("*25#"))
}
