package app.chirl.model

import app.chirl.Draft
import app.chirl.matchNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface DraftStore {
    fun read(): List<Draft>

    fun write(drafts: List<Draft>)
}

/** Unsent texts. [scope] outlives the screen, so the last letters typed are always saved. */
internal class Drafts(
    private val scope: CoroutineScope,
    private val store: DraftStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val same: (String, String) -> Boolean = ::matchNumber,
) {
    private val drafts = MutableStateFlow<List<Draft>?>(null)
    private val problem = MutableStateFlow(false)
    private val edits = Channel<Unit>(Channel.CONFLATED)
    private val writing = Mutex()

    /** Null until loaded, or when they cannot be read. */
    val all = drafts.asStateFlow()
    val failed = problem.asStateFlow()

    init {
        scope.launch {
            try {
                drafts.value = withContext(io) { store.read() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problem.value = true
                // Writing now would replace drafts that may still be readable later.
                return@launch
            }
            for (edit in edits) {
                // Letters typed close together share one write of the encrypted file.
                delay(WRITE_AFTER)
                save()
            }
        }
    }

    private suspend fun save() {
        // The newest list is read inside the lock, so an older one never replaces it.
        val saved =
            writing.withLock {
                try {
                    withContext(io) { store.write(drafts.value.orEmpty()) }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            }
        problem.value = !saved
    }

    fun text(number: String) =
        drafts.value?.find { same(it.number, number) }?.body.orEmpty()

    fun edit(number: String, body: String) {
        if (drafts.value == null) return
        drafts.update { old ->
            val rest = old.orEmpty().filterNot { it.number == number || same(it.number, number) }
            if (body.isEmpty()) rest else listOf(Draft(number, body)) + rest
        }
        edits.trySend(Unit)
    }

    /** Fills an empty composer from another app. It never replaces text or sends anything. */
    fun suggest(number: String, body: String) {
        if (body.isBlank()) return
        scope.launch {
            combine(all, failed) { list, failed -> list != null || failed }.first { it }
            if (text(number).isEmpty()) edit(number, body)
        }
    }

    private companion object {
        const val WRITE_AFTER = 250L
    }

    /** Removes a draft once its message is stored. Returns when that is on disk. */
    suspend fun sent(number: String, body: String) {
        if (drafts.value == null || text(number) != body) return
        drafts.update { old -> old?.filterNot { same(it.number, number) } }
        save()
    }
}
