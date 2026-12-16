package dev.connect.app.recording

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import dev.connect.app.Content
import dev.connect.app.Feed
import dev.connect.app.Interaction
import dev.connect.app.data.PrivateStore
import dev.connect.app.matchNumber
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Recording(
    val id: String,
    val number: String,
    val at: Long,
    /** Milliseconds. Zero while recording, or after a crash until the length is read again. */
    val length: Long,
    val key: String,
    val added: Boolean = false,
    /** Loudness of equal parts, 0 to 100. Empty until read from the audio. */
    val peaks: List<Int> = emptyList(),
    /** What was said, written down on this device. Goes away with the recording. */
    val text: List<String>? = null,
)

private val TALKED = Regex(""" / (\d+)m (\d+)s$""")

/**
 * The call this was recorded in. Call history has no link, so the number and time decide. Chirl only
 * records during a call, so that is the latest one before it. A file from another app has to fit the
 * call, and may be saved a while after it.
 */
fun Recording.call(
    events: List<Interaction>,
    same: (String, String) -> Boolean = ::matchNumber,
): Interaction? =
    events
        .filter { it.id.startsWith("call-") && it.timestamp <= at + 5_000 && same(it.number, number) }
        .maxByOrNull { it.timestamp }
        ?.takeIf {
            val talked =
                TALKED.find(it.label)?.destructured?.let { (m, s) ->
                    m.toLong() * 60_000 + s.toLong() * 1_000
                } ?: 0
            at - it.timestamp < if (added) talked + 600_000 else 4 * 3_600_000L
        }

class Recordings(context: Context) : Feed<Recording> {
    private val app = context.applicationContext
    private val store = PrivateStore(app)
    private val folder = File(app.noBackupFilesDir, "recordings")
    private val lock = Mutex()
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()
    /** The one being written now. */
    @Volatile var live: String? = null

    private fun file(id: String) = File(folder, "$id.enc")

    private fun read(): List<Recording> =
        store.read(KEY)?.let { JSON.decodeFromString<List<Recording>>(it) }.orEmpty()

    private suspend fun modify(edit: (List<Recording>) -> List<Recording>) =
        withContext(Dispatchers.IO) {
            lock.withLock { store.write(KEY, JSON.encodeToString(edit(read()))) }
            changes.update { it + 1 }
        }

    override suspend fun load(): Content<List<Recording>> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val list = read()
                // A crash while recording leaves the audio without its length.
                val whole =
                    list.mapNotNull {
                        if (it.length > 0 || it.id == live) it
                        else {
                            val length = runCatching { length(it) }.getOrDefault(0)
                            if (length > 0) it.copy(length = length)
                            else {
                                file(it.id).delete()
                                null
                            }
                        }
                    }
                if (whole != list) store.write(KEY, JSON.encodeToString(whole))
                if (live == null) {
                    val known = whole.map { file(it.id).name }.toSet()
                    folder.listFiles()?.filter { it.name !in known }?.forEach { it.delete() }
                }
                whole.filter { it.length > 0 }.sortedByDescending { it.at }.let {
                    if (it.isEmpty()) Content.Empty else Content.Ready(it)
                }
            }
        }

    fun exists(recording: Recording) = file(recording.id).length() > 0

    internal fun open(recording: Recording): SealedReader {
        if (!exists(recording)) throw IOException("missing")
        return SealedReader(file(recording.id), Base64.decode(recording.key, Base64.NO_WRAP))
    }

    private fun length(recording: Recording): Long =
        open(recording).use { source ->
            MediaMetadataRetriever().use {
                it.setDataSource(source)
                if (it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes")
                    throw IOException("no audio")
                it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0
            }
        }

    private fun blank(number: String, at: Long, added: Boolean = false) =
        Recording(
            UUID.randomUUID().toString(),
            number,
            at,
            0,
            Base64.encodeToString(ByteArray(32).also(SecureRandom()::nextBytes), Base64.NO_WRAP),
            added,
        )

    private fun writer(recording: Recording): SealedWriter {
        folder.mkdirs()
        return SealedWriter(file(recording.id), Base64.decode(recording.key, Base64.NO_WRAP))
    }

    /** Saves the key first, so what was recorded before a crash can still be played. */
    internal suspend fun begin(number: String): Pair<Recording, SealedWriter> {
        val recording = blank(number, System.currentTimeMillis())
        live = recording.id
        modify { it + recording }
        return recording to withContext(Dispatchers.IO) { writer(recording) }
    }

    suspend fun change(id: String, edit: (Recording) -> Recording) =
        modify { list -> list.map { if (it.id == id) edit(it) else it } }

    suspend fun delete(id: String) {
        modify { list -> list.filter { it.id != id } }
        withContext(Dispatchers.IO) { file(id).delete() }
    }

    /** Copies an audio file from another app. The original stays where it is. */
    suspend fun add(source: Uri, number: String): Recording =
        withContext(Dispatchers.IO) {
            val changed =
                runCatching {
                        app.contentResolver
                            .query(
                                source,
                                arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                                null,
                                null,
                                null,
                            )
                            ?.use { if (it.moveToFirst()) it.getLong(0) else 0 }
                    }
                    .getOrNull()
                    ?.takeIf { it > 0 } ?: System.currentTimeMillis()
            val blank = blank(number, changed, added = true)
            lock.withLock {
                try {
                    writer(blank).use { out ->
                        app.contentResolver.openInputStream(source)!!.use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val size = input.read(buffer)
                                if (size < 0) break
                                if (folder.usableSpace < SPARE) throw IOException("no room")
                                out.write(buffer, 0, size)
                            }
                        }
                    }
                    val length = length(blank)
                    if (length <= 0) throw IOException("no audio")
                    // A recorder saves its file at the end of the call.
                    val ready = blank.copy(length = length, at = changed - length)
                    store.write(KEY, JSON.encodeToString(read() + ready))
                    ready
                } catch (e: Exception) {
                    file(blank.id).delete()
                    throw e
                }
            }
                .also { changes.update { it + 1 } }
        }

    fun roomToRecord(): Boolean {
        folder.mkdirs()
        return folder.usableSpace > SPARE
    }

    private companion object {
        const val KEY = "recordings.v1"
        const val SPARE = 50L * 1024 * 1024
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
