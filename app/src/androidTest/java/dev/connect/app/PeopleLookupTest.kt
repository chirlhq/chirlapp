package dev.connect.app

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Reads the phone's contacts and changes nothing. */
class PeopleLookupTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun directLookupAgreesWithReadingEveryContact() = runBlocking {
        initRegion(context)
        val contacts = deviceRepositories(context).contacts
        val people = (contacts.load() as? Content.Ready)?.value.orEmpty()
        assumeTrue(people.isNotEmpty())
        val numbers = people.flatMap { it.numbers }.distinct().take(300)
        val written = numbers.flatMap { listOf(it, addressKey(it)) }.distinct()
        for (number in written) {
            val expected = people.singleOrNull { p -> p.numbers.any { matchNumber(it, number) } }
            assertEquals(expected?.id, contacts.find(number)?.id)
        }
        assertNull(contacts.find("AXISBK"))
        assertNull(contacts.find("*121#"))
    }
}
