package app.chirl

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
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

    /** As the app does it: whoever watches [LeaveGuard.ready] hears about Discard. */
    @Test
    fun watchersHearWhenTheScreenLetsGo() = runBlocking {
        val guard = LeaveGuard()
        val screen = Any()
        val opened = CompletableDeferred<Screen?>()
        guard.hold(screen) {}
        assertTrue(guard.ask(link))
        val watch = launch { snapshotFlow { guard.ready }.collect { if (it != null) opened.complete(guard.take()) } }
        yield()
        assertFalse(opened.isCompleted)
        guard.release(screen)
        Snapshot.sendApplyNotifications()
        assertEquals(link, withTimeout(2_000) { opened.await() })
        assertNull(guard.ready)
        watch.cancel()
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
