package app.chirl.model

import app.chirl.Draft
import app.chirl.Interaction
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class MemoryDrafts(var saved: List<Draft> = emptyList()) : DraftStore {
    var broken = false

    override fun read() = if (broken) error("locked") else saved

    override fun write(drafts: List<Draft>) {
        saved = drafts
    }
}

private class FakeGateway(val result: suspend () -> Boolean) : MessageGateway {
    var sent = 0

    override suspend fun send(number: String, body: String, photos: List<File>, line: Int) =
        result().also { if (it) sent++ }

    override suspend fun retry(event: Interaction, line: Int) = true

    override suspend fun download(event: Interaction) = Unit

    override suspend fun markRead(events: List<Interaction>) = Unit
}

class OutboxTest {
    private val store = MemoryDrafts(listOf(Draft("1", "hello"), Draft("2", "other")))

    private fun TestScope.drafts() =
        Drafts(backgroundScope, store, StandardTestDispatcher(testScheduler)) { a, b -> a == b }
            .also { runCurrent() }

    @Test
    fun closingTheScreenWhileSendingStillClearsTheDraft() = runTest {
        val answer = CompletableDeferred<Boolean>()
        val gateway = FakeGateway { answer.await() }
        val drafts = drafts()
        val outbox = Outbox(backgroundScope, drafts, gateway) { it }
        val screen = launch { outbox.send("1", "hello", emptyList(), 1) }
        runCurrent()
        assertEquals(setOf("1"), outbox.sending.value)
        screen.cancelAndJoin()
        // A new screen sees that it is still sending, so a second tap does nothing.
        assertNull(outbox.send("1", "hello", emptyList(), 1))
        answer.complete(true)
        outbox.sending.first { it.isEmpty() }
        assertEquals(1, gateway.sent)
        assertEquals(listOf(Draft("2", "other")), store.saved)
        assertEquals("", drafts.text("1"))
    }

    @Test
    fun sentPhotosAreRemovedAndFailedOnesStay() = runTest {
        for (works in listOf(true, false)) {
            val photo = File.createTempFile("photo", null)
            val outbox = Outbox(backgroundScope, drafts(), FakeGateway { works }) { it }
            assertEquals(works, outbox.send("1", "hello", listOf(photo), 1))
            assertEquals(!works, photo.exists())
            photo.delete()
        }
    }

    @Test
    fun aFailureKeepsTheDraftAndAllowsAnotherTry() = runTest {
        val outbox = Outbox(backgroundScope, drafts(), FakeGateway { error("no radio") }) { it }
        assertEquals(false, outbox.send("1", "hello", emptyList(), 1))
        assertEquals(2, store.saved.size)
        assertEquals(false, outbox.send("1", "hello", emptyList(), 1))
    }

    @Test
    fun textTypedAfterSendingIsKept() = runTest {
        val drafts = drafts()
        drafts.edit("1", "hello again")
        drafts.sent("1", "hello")
        // Letters typed close together share one write.
        advanceTimeBy(300)
        runCurrent()
        assertEquals("hello again", drafts.text("1"))
        assertEquals(Draft("1", "hello again"), store.saved.first())
    }

    @Test
    fun unreadableDraftsAreNeverReplaced() = runTest {
        store.broken = true
        val drafts = drafts()
        assertTrue(drafts.failed.value)
        drafts.edit("1", "new")
        drafts.suggest("3", "new")
        drafts.sent("1", "hello")
        runCurrent()
        assertNull(drafts.all.value)
        assertEquals(2, store.saved.size)
    }

    @Test
    fun aSuggestionNeverReplacesText() = runTest {
        val drafts = drafts()
        drafts.suggest("1", "from another app")
        drafts.suggest("3", "from another app")
        runCurrent()
        assertEquals("hello", drafts.text("1"))
        assertEquals("from another app", drafts.text("3"))
        assertFalse(drafts.failed.value)
    }
}
