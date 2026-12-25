package app.chirl.model

import app.chirl.Note
import app.chirl.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Notes that are being written. [scope] outlives the screen, so the last letters are always saved. */
internal class NotePad(scope: CoroutineScope, private val store: NotesRepository) {
    private val unsaved = MutableStateFlow<Map<String, Note>>(emptyMap())
    private val problem = MutableStateFlow(false)
    private val edits = Channel<Unit>(Channel.CONFLATED)
    private val writing = Mutex()

    /** Words that are not on disk yet, by the id of their note. */
    val waiting = unsaved.asStateFlow()
    val failed = problem.asStateFlow()

    init {
        scope.launch {
            for (edit in edits) {
                // Letters typed close together share one write of the encrypted file.
                delay(WRITE_AFTER)
                save()
            }
        }
    }

    /** An empty note is not saved: the words from before stay until the person deletes them. */
    fun write(note: Note) {
        if (note.text.isBlank()) return
        unsaved.update { it + (note.id to note) }
        edits.trySend(Unit)
    }

    /** Saves everything that waits. What cannot be saved goes on waiting. */
    suspend fun save(): Boolean =
        writing.withLock {
            for ((id, note) in unsaved.value) {
                try {
                    store.write(note)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    problem.value = true
                    return false
                }
                // A letter typed meanwhile made a newer one, which waits for its own turn.
                unsaved.update { if (it[id] == note) it - id else it }
            }
            problem.value = false
            true
        }

    /** Its waiting words go too, or they would bring the note back. */
    suspend fun delete(id: String) =
        writing.withLock {
            store.delete(id)
            unsaved.update { it - id }
        }

    private companion object {
        const val WRITE_AFTER = 500L
    }
}
