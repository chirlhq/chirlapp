package app.chirl.model

import android.content.Context
import app.chirl.Draft
import app.chirl.data.PrivateStore
import app.chirl.sms.DeviceMessages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** Shared parts that live as long as the process, so closing a screen does not stop them. */
internal class AppGraph private constructor(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val messages: MessageGateway = DeviceMessages(context)
    val drafts = Drafts(scope, PrivateDrafts(PrivateStore(context)))
    val notes = NotePad(scope, app.chirl.deviceRepositories(context).notes)
    val copied = CopiedCodes(scope, PrivateCopied(PrivateStore(context)))
    val recordings = app.chirl.recording.Recordings(context)
    val outbox = Outbox(scope, drafts, messages)

    /** Finishes even when the screen that asked for it closes. */
    fun background(work: suspend () -> Unit) {
        scope.launch { runCatching { work() } }
    }

    companion object {
        @Volatile private var graph: AppGraph? = null

        fun of(context: Context): AppGraph =
            graph
                ?: synchronized(this) {
                    graph ?: AppGraph(context.applicationContext).also { graph = it }
                }
    }
}

private class PrivateDrafts(private val store: PrivateStore) : DraftStore {
    override fun read() =
        store.read(KEY)?.let { Json.decodeFromString<List<Draft>>(it) }.orEmpty()

    override fun write(drafts: List<Draft>) =
        if (drafts.isEmpty()) store.remove(KEY) else store.write(KEY, Json.encodeToString(drafts))

    private companion object {
        const val KEY = "drafts.v1"
    }
}

private class PrivateCopied(private val store: PrivateStore) : CopiedStore {
    override fun read() = store.read(KEY)?.let { Json.decodeFromString<Map<String, Long>>(it) }.orEmpty()

    override fun write(copied: Map<String, Long>) = store.write(KEY, Json.encodeToString(copied))

    private companion object {
        const val KEY = "codes.copied.v1"
    }
}
