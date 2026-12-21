package app.chirl.model

import app.chirl.AppState
import app.chirl.Content
import app.chirl.Interaction
import app.chirl.sms.NoSpaceForTrash
import app.chirl.sms.TrashEntry
import app.chirl.sms.TrashResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal interface TrashStore {
    suspend fun load(): List<TrashEntry>

    suspend fun move(
        events: List<Interaction>,
        progress: (Int, Int) -> Unit = { _, _ -> },
    ): TrashResult

    /** Returns how many stayed in Trash. */
    suspend fun restore(ids: Collection<String>): Int

    suspend fun deleteForever(ids: Collection<String>)
}

/** Deleting and restoring, with the words to show. [moved] runs after messages leave the inbox. */
internal class TrashBin(
    scope: CoroutineScope,
    private val state: MutableStateFlow<AppState>,
    private val store: TrashStore,
    private val moved: (List<Interaction>) -> Unit,
    private val messagesChanged: () -> Unit,
) {
    /** Separate from messages, because reading Trash waits for a long move to finish. */
    private val reloader = Reloader<Unit>(scope, wait = 60) { load() }

    fun changed() = reloader.changed(setOf(Unit))

    /** A second delete or restore waits for the first one instead of being dropped. */
    private val turns = Mutex()

    private suspend fun load() {
        val entries =
            try {
                Content.Ready(store.load())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Content.Retry
            }
        state.update { it.copy(trash = entries) }
    }

    /** Returns the text to show, and the entries that Undo can restore. Null when there is nothing to move. */
    suspend fun move(events: List<Interaction>): Pair<String, List<String>>? = turns.withLock {
        if (events.isEmpty()) return null
        state.update { it.copy(moving = 0 to events.size * 2) }
        var undo = emptyList<String>()
        val text =
            try {
                val result =
                    store.move(events) { step, total ->
                        state.update { it.copy(moving = step to total) }
                    }
                if (result.moved > 0) undo = result.entries
                moved(events)
                when {
                    result.moved == 0 && result.waiting > 0 ->
                        "Still sending or downloading. Try again in a moment."
                    result.moved == 0 -> "Already deleted"
                    result.waiting > 0 ->
                        "Moved ${result.moved} to Trash. ${result.waiting} still here."
                    result.moved == 1 -> "Moved to Trash"
                    else -> "Moved ${result.moved} to Trash"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: NoSpaceForTrash) {
                "Not enough space for Trash. Nothing was deleted."
            } catch (_: Exception) {
                "Couldn’t finish. Check your messages and Trash."
            } finally {
                state.update { it.copy(moving = null) }
            }
        settle()
        text to undo
    }

    /** Returns the text to show. */
    suspend fun restore(ids: List<String>): String = turns.withLock {
        state.update { it.copy(restoring = true) }
        val text =
            try {
                val left = store.restore(ids)
                if (left == 0) "Restored" else "$left couldn’t be restored and stay in Trash."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Couldn’t restore. Chirl must be your SMS app."
            } finally {
                state.update { it.copy(restoring = false) }
            }
        settle()
        text
    }

    suspend fun deleteForever(ids: List<String>): String {
        val text =
            try {
                store.deleteForever(ids)
                "Deleted"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Couldn’t delete. Try again."
            }
        reloader.now(setOf(Unit))
        return text
    }

    private suspend fun settle() {
        messagesChanged()
        reloader.now(setOf(Unit))
    }
}
