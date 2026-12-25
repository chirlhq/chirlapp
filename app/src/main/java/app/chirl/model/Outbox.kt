package app.chirl.model

import app.chirl.Interaction
import app.chirl.addressKey
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** What the phone can do with messages. */
internal interface MessageGateway {
    /** Returns false when nothing was saved. */
    suspend fun send(number: String, body: String, photos: List<File>, line: Int): Boolean

    suspend fun retry(event: Interaction, line: Int): Boolean

    /** Throws when it could not start. */
    suspend fun download(event: Interaction)

    suspend fun markRead(events: List<Interaction>)
}

/**
 * Sends and then clears the draft as one job in [scope], which outlives the screen. Closing Connect
 * halfway therefore cannot leave the draft of a sent message behind, to be sent twice.
 */
internal class Outbox(
    private val scope: CoroutineScope,
    private val drafts: Drafts,
    private val gateway: MessageGateway,
    private val key: (String) -> String = ::addressKey,
) {
    private val busy = MutableStateFlow(emptySet<String>())

    /** Addresses with a message that is not stored yet. */
    val sending = busy.asStateFlow()

    /**
     * Null when this conversation is already sending, so nothing was done. [draft] is what stands in
     * the composer, which can differ from [body] by the signature.
     */
    suspend fun send(number: String, body: String, photos: List<File>, line: Int, draft: String = body): Boolean? {
        val address = key(number)
        if (address in busy.value) return null
        busy.update { it + address }
        return scope
            .async {
                try {
                    val saved = gateway.send(number, body, photos, line)
                    if (saved) {
                        drafts.sent(number, draft)
                        withContext(Dispatchers.IO) { photos.forEach { it.delete() } }
                    }
                    saved
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                } finally {
                    busy.update { it - address }
                }
            }
            .await()
    }
}
