package app.chirl.model

import app.chirl.Person
import app.chirl.Preferences
import app.chirl.numbers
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

    private fun plan(vararg people: Person) = mergePlan(people.toList(), String::equals)

    private fun MergePlan.gone() = lost.map { (who, parts) -> who.id to parts }

    @Test
    fun aMergeSaysWhatIsLost() {
        val keep = person("a", "Priya Nair", "1").copy(photo = "own:1", email = "p@x.in")
        val gone = person("b", "Priya N", "1").copy(photo = "own:2", email = "P@x.in ", company = "Acme")
        val plan = plan(keep, gone)
        assertEquals("a", plan.keep.id)
        // The company fills an empty place and the email is the same one.
        assertEquals(listOf("b" to listOf("photo")), plan.gone())
        assertTrue(plan(keep, person("c", "Priya", "1")).lost.isEmpty())
    }

    @Test
    fun theSecondOfThreeCanTakeThePlaceFirst() {
        val keep = person("a", "Riya Shah", "1")
        val first = person("b", "Riya", "1").copy(company = "Acme")
        val second = person("c", "Riya S", "1").copy(company = "Bolt")
        assertEquals(listOf("c" to listOf("company")), plan(keep, first, second).gone())
    }

    @Test
    fun aContactOfThePhoneIsKeptAndTakesOnlyNumbers() {
        val chirl = person("a", "Riya", "1", "2").copy(birthday = "12 March")
        val phone = person("b", "Riya Shah", "1").copy(lookupUri = "content://b")
        val plan = plan(chirl, phone)
        assertEquals("b", plan.keep.id)
        assertEquals(listOf("a" to listOf("birthday")), plan.gone())
        assertEquals(false, plan.byAndroid)
        val two = plan(phone, phone.copy(id = "c", photo = "content://photo"))
        assertTrue(two.byAndroid)
        assertTrue(two.lost.isEmpty())
    }

    @Test
    fun mergesOddPeople() {
        // No name, no usable number, and the same number twice.
        val nobody = Person("a", "", "")
        val twice = person("b", "1", "1", "1")
        assertTrue(plan(nobody, twice).lost.isEmpty())
        assertEquals(listOf("1"), joined(nobody.copy(phone = "1"), twice, String::equals).numbers)
        val many = person("c", "Home", *Array(40) { "$it" })
        assertEquals(40, joined(twice, many, String::equals).numbers.size)
    }

    @Test
    fun saysWhyTwoLookAlike() {
        fun why(vararg group: Person) = alike(group.toList()) { it }
        assertEquals("same number", why(person("a", "Kabir", "1"), person("b", "Kabir Shah", "2", "1")))
        assertEquals("same name", why(person("a", "Kabir Shah", "1"), person("b", "kabir  shah", "2")))
        assertEquals(null, why(person("a", "Riya Shah", "1"), person("b", "Riya", "1", "2"), person("c", "Home", "2")))
        assertEquals(null, why(Person("a", "Kabir", ""), Person("b", "Mum", "")))
    }
}
