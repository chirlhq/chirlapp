package dev.connect.app.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Loads parts again after they change. Changes close together share one load, and a load that has
 * started always finishes, so a steady stream of changes cannot keep the screen out of date.
 */
internal class Reloader<T>(
    scope: CoroutineScope,
    private val wait: Long,
    private val load: suspend (Set<T>) -> Unit,
) {
    private data class Asked<T>(val parts: Set<T> = emptySet(), val soon: Boolean = false)

    private val asked = MutableStateFlow(Asked<T>())
    private val lock = Mutex()

    init {
        scope.launch {
            while (true) {
                if (!asked.first { it.parts.isNotEmpty() }.soon) delay(wait)
                lock.withLock {
                    // Taken inside the lock, so changes during another load are included.
                    val parts = asked.getAndUpdate { Asked() }.parts
                    if (parts.isNotEmpty()) load(parts)
                }
            }
        }
    }

    /** Something changed. [soon] skips the wait for more changes. */
    fun changed(parts: Set<T>, soon: Boolean = false) {
        asked.update { Asked(it.parts + parts, it.soon || soon) }
    }

    /** Loads now, and returns when the result is on screen. */
    suspend fun now(parts: Set<T>) = lock.withLock { load(parts) }
}
