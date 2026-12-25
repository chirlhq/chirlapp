package app.chirl.model

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal interface CopiedStore {
    /** When a text's code was copied, by [app.chirl.chat.starKey]. The code itself is never here. */
    fun read(): Map<String, Long>

    fun write(copied: Map<String, Long>)
}

/**
 * Remembers which codes were copied, from the app or from an alert. Only a real copy counts:
 * Chirl never works out from anything else that a code was used.
 */
internal class CopiedCodes(
    private val scope: CoroutineScope,
    private val store: CopiedStore,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val copied = MutableStateFlow<Map<String, Long>>(emptyMap())
    val all = copied.asStateFlow()
    private val lock = Mutex()
    private var loaded = false

    init {
        scope.launch { lock.withLock { load() } }
    }

    /** What was copied while this was loading is newer, so it wins. */
    private suspend fun load() {
        if (loaded) return
        attempt {
            val old = store.read()
            copied.update { old + it }
            loaded = true
        }
    }

    /** The job ends when the mark is on disk, or could not be put there. */
    fun mark(key: String, at: Long): Job {
        copied.update { all -> (all + (key to at)).entries.sortedByDescending { it.value }.take(MOST).associate { it.toPair() } }
        return scope.launch {
            lock.withLock {
                load()
                // Writing without having read would lose the older ones.
                if (loaded) attempt { store.write(copied.value) }
            }
        }
    }

    /** A code is still copied when its mark cannot be saved, so a failure stays quiet. */
    private suspend fun attempt(work: () -> Unit) {
        try {
            withContext(io) { work() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}
    }

    private companion object {
        const val MOST = 300
    }
}
