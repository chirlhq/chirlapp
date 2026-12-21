package app.chirl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaveGuardTest {
    private val link = Screen(Page.Chat, "+15550100")

    @Test
    fun withoutEditsALinkOpensAtOnce() {
        assertFalse(LeaveGuard().ask(link))
    }

    @Test
    fun editsAskFirstAndDiscardOpensTheLink() {
        val guard = LeaveGuard()
        var asked = 0
        val screen = Any()
        guard.hold(screen) { asked++ }
        assertTrue(guard.ask(link))
        assertEquals(1, asked)
        // Still editing: nothing opens yet.
        assertNull(guard.take())
        // Discard closes the screen, which lets go.
        guard.release(screen)
        assertEquals(link, guard.take())
        assertNull(guard.take())
    }

    @Test
    fun keepEditingDropsTheLink() {
        val guard = LeaveGuard()
        val screen = Any()
        guard.hold(screen) {}
        guard.ask(link)
        guard.stay()
        guard.release(screen)
        assertNull(guard.take())
    }
}
