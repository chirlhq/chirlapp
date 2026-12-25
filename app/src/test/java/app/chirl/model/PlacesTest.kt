package app.chirl.model

import androidx.lifecycle.SavedStateHandle
import app.chirl.Page
import app.chirl.Screen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlacesTest {
    @Test
    fun aRebuiltScreenFindsTheLaneFilterAndScroll() {
        val saved = SavedStateHandle()
        Places(saved).apply {
            lane("Offers")
            callFilter("missed")
            unread(true)
            scroll("inbox.Offers", 12, 40)
        }
        // Android hands the same values to the next model after closing Chirl.
        val again = Places(SavedStateHandle(saved.keys().associateWith { saved.get<Any>(it) }))
        assertEquals("Offers", again.lane.value)
        assertEquals("missed", again.callFilter.value)
        assertEquals(true, again.unread.value)
        assertArrayEquals(intArrayOf(12, 40), again.scroll("inbox.Offers"))
        assertNull(again.scroll("inbox.Money"))
    }

    @Test
    fun aLinkKeepsEveryPartUntilOpened() = runTest {
        val places = Places(SavedStateHandle())
        places.open(Screen(Page.Calls, item = "missed"))
        assertEquals(Screen(Page.Calls, item = "missed"), places.link().first())
        places.open(Screen(Page.Chat, "+15550100"))
        assertEquals(Screen(Page.Chat, "+15550100"), places.link().first())
        places.opened()
        assertNull(places.link().first())
    }
}
