package dev.connect.app.sms

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import dev.connect.app.Interaction
import dev.connect.app.data.PrivateStore
import dev.connect.app.model.TrashStore
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val TRASH_DAYS = 30
private const val DAY = 24 * 3_600_000L

@Serializable
enum class TrashState {
    /** The copy is not complete. The originals are untouched. */
    Writing,
    /** The copy is complete and checked. The originals are being removed. */
    Moving,
    Kept,
    /** Some messages may already be back. */
    Restoring,
}

/** The messages of one conversation that were deleted together. */
@Serializable
data class TrashEntry(
    val id: String,
    val number: String,
    val members: List<String> = emptyList(),
    val count: Int,
    val preview: String,
    val deletedAt: Long,
    val files: Int = 0,
    val state: TrashState = TrashState.Writing,
) {
    fun expired(now: Long) = now - deletedAt >= TRASH_DAYS * DAY

    fun daysLeft(now: Long) =
        ((deletedAt + TRASH_DAYS * DAY - now + DAY - 1) / DAY).toInt().coerceIn(0, TRASH_DAYS)
}

@Serializable
data class TrashedPart(val values: Map<String, String>, val file: Int? = null)

@Serializable
data class TrashedMessage(
    val photo: Boolean,
    val id: Long,
    val values: Map<String, String>,
    val recipients: List<String> = emptyList(),
    val addresses: List<Map<String, String>> = emptyList(),
    val parts: List<TrashedPart> = emptyList(),
) {
    /**
     * Identifies the message itself. Android can give a deleted message's row number to a new one.
     */
    val key
        get() =
            (if (photo) listOf("date", "m_type", "tr_id", "m_id")
                else listOf("date", "address", "type", "body"))
                .joinToString("\u0000") { values[it].orEmpty() }
}

/** [waiting] messages were still being sent or downloaded, so they stay. */
data class TrashResult(val entries: List<String>, val moved: Int, val waiting: Int)

class NoSpaceForTrash : Exception()

/**
 * Deleted messages, encrypted, for 30 days. The copy is written and read back before an original is
 * removed, so an interruption leaves each message in the inbox, in Trash or briefly in both. Tests
 * use [reached] to stop at a step.
 */
class Trash(context: Context, private val reached: (String) -> Unit = {}) : TrashStore {
    private val context = context.applicationContext
    private val resolver = this.context.contentResolver
    private val store = PrivateStore(this.context)

    private fun index(): List<TrashEntry> =
        store.read(INDEX)?.let { json.decodeFromString<List<TrashEntry>>(it) }.orEmpty()

    private fun save(list: List<TrashEntry>) = store.write(INDEX, json.encodeToString(list))

    private fun replace(entries: List<TrashEntry>) {
        val byId = entries.associateBy { it.id }
        save(index().map { byId[it.id] ?: it })
    }

    private fun body(entry: TrashEntry): List<TrashedMessage> =
        json.decodeFromString(requireNotNull(store.read("trash-${entry.id}")))

    private fun fileKey(entry: String, file: Int) = "trash-$entry-$file"

    private fun remove(entries: List<TrashEntry>) {
        if (entries.isEmpty()) return
        // The list goes last, so an interruption can be finished later.
        entries.forEach { entry ->
            repeat(entry.files) { store.remove(fileKey(entry.id, it)) }
            store.remove("trash-${entry.id}")
        }
        val gone = entries.map { it.id }.toSet()
        save(index().filterNot { it.id in gone })
    }

    override suspend fun load(): List<TrashEntry> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                index().filter { it.state == TrashState.Kept }.sortedByDescending { it.deletedAt }
            }
        }

    // Reading the originals

    private fun uri(photo: Boolean) = if (photo) Mms.CONTENT_URI else Sms.CONTENT_URI

    private fun rows(uri: Uri, columns: Array<String>, where: String?): List<Map<String, String>> =
        resolver.query(uri, columns, where, null, null)?.use {
            buildList {
                while (it.moveToNext())
                    add(
                        buildMap {
                            columns.forEachIndexed { i, name ->
                                it.getString(i)?.let { value -> put(name, value) }
                            }
                        }
                    )
            }
        } ?: error("Messages unavailable")

    private fun read(photo: Boolean, ids: List<Long>): List<TrashedMessage> =
        ids.chunked(CHUNK).flatMap { some ->
            rows(
                    uri(photo),
                    arrayOf("_id") + if (photo) PHOTO_COLUMNS else TEXT_COLUMNS,
                    "_id IN (${some.joinToString(",")})",
                )
                .map { TrashedMessage(photo, it.getValue("_id").toLong(), it - "_id") }
        }

    private fun details(message: TrashedMessage, members: Map<Long, List<String>>): TrashedMessage {
        if (!message.photo) return message
        val uri = ContentUris.withAppendedId(Mms.CONTENT_URI, message.id)
        val addresses =
            rows(Uri.withAppendedPath(uri, "addr"), arrayOf("address", "charset", "type"), null)
        return message.copy(
            recipients =
                members[message.values["thread_id"]?.toLongOrNull()].orEmpty().ifEmpty {
                    addresses.mapNotNull { it["address"] }.distinct()
                },
            addresses = addresses,
        )
    }

    private fun busy(message: TrashedMessage): Boolean {
        fun value(name: String) = message.values[name]?.toIntOrNull()
        return if (message.photo)
            value("msg_box") == Mms.MESSAGE_BOX_OUTBOX ||
                (value("m_type") == M_NOTICE && value("st") == DOWNLOADING)
        else value("type") in listOf(Sms.MESSAGE_TYPE_OUTBOX, Sms.MESSAGE_TYPE_QUEUED)
    }

    /** Copies the photos of one message into encrypted files, and checks each one. */
    private fun copyParts(message: TrashedMessage, entry: String, next: () -> Int): TrashedMessage {
        if (!message.photo) return message
        val parts =
            rows(
                    Uri.withAppendedPath(uri(true), "${message.id}/part"),
                    arrayOf("_id", "_data") + PART_COLUMNS,
                    null,
                )
                .map { row ->
                    val values = row - "_id" - "_data"
                    if (row["_data"] == null) return@map TrashedPart(values)
                    val bytes =
                        try {
                            resolver.openInputStream(partUri(row.getValue("_id").toLong()))!!.use {
                                it.readBytes()
                            }
                        } catch (_: java.io.FileNotFoundException) {
                            // The picture was already missing, so there is nothing to keep.
                            return@map TrashedPart(values)
                        }
                    val file = next()
                    val key = fileKey(entry, file)
                    store.writeBytes(key, bytes)
                    check(bytes.contentEquals(store.readBytes(key)))
                    TrashedPart(values, file)
                }
        return message.copy(parts = parts)
    }

    // Moving

    /** Moves exactly [events]. Throws, with nothing deleted, when the copy cannot be completed. */
    override suspend fun move(
        events: List<Interaction>,
        progress: (Int, Int) -> Unit,
    ): TrashResult =
        withContext(Dispatchers.IO) {
            check(isSmsApp(context)) { "Not the SMS app" }
            lock.withLock {
                val found =
                    events
                        .groupBy { it.id.startsWith("mms-") }
                        .flatMap { (photo, list) ->
                            val shown =
                                list.associate { it.id.substringAfter('-').toLong() to it }
                            read(photo, shown.keys.toList()).mapNotNull { message ->
                                val event = shown.getValue(message.id)
                                val scale = if (photo) 1000L else 1L
                                val date = message.values["date"]?.toLongOrNull()?.times(scale)
                                // Another date means another message now has this row number.
                                if (date == event.timestamp) event to message else null
                            }
                        }
                val (waiting, ready) = found.partition { busy(it.second) }
                if (ready.isEmpty()) return@withLock TrashResult(emptyList(), 0, waiting.size)
                val photos = ready.filter { it.second.photo }.map { it.second.id }
                val size =
                    photos.chunked(CHUNK).sumOf { ids ->
                        rows(
                                Uri.parse("content://mms/part"),
                                arrayOf("_id", "mid", "_data"),
                                "mid IN (${ids.joinToString(",")}) AND _data IS NOT NULL",
                            )
                            .sumOf { part ->
                                runCatching {
                                        resolver
                                            .openAssetFileDescriptor(
                                                partUri(part.getValue("_id").toLong()),
                                                "r",
                                            )
                                            ?.use { it.length }
                                    }
                                    .getOrNull() ?: 0L
                            }
                    }
                if (context.noBackupFilesDir.usableSpace < size * 2 + SPARE_SPACE)
                    throw NoSpaceForTrash()
                val members = if (photos.isEmpty()) emptyMap() else recipients(context)
                val now = System.currentTimeMillis()
                val groups = ready.groupBy { it.first.address }.values.toList()
                var entries =
                    groups.map { group ->
                        val latest = group.maxBy { it.first.timestamp }.first
                        TrashEntry(
                            UUID.randomUUID().toString(),
                            latest.number,
                            latest.members,
                            group.size,
                            latest.label.take(120),
                            now,
                            // Known before any file exists, so a half-made copy can be cleaned up.
                            files = group.count { it.second.photo } * MAX_PARTS,
                        )
                    }
                save(index() + entries)
                reached("writing")
                try {
                    var copied = 0
                    entries =
                        entries.zip(groups).map { (entry, group) ->
                            var files = 0
                            val messages =
                                group.map { (_, message) ->
                                    copyParts(details(message, members), entry.id) {
                                            check(files < entry.files) { "Too many files" }
                                            files++
                                        }
                                        .also {
                                            copied++
                                            if (copied % 50 == 0) progress(copied, ready.size * 2)
                                        }
                                }
                            val text = json.encodeToString(messages)
                            store.write("trash-${entry.id}", text)
                            check(store.read("trash-${entry.id}") == text)
                            entry.copy(files = files, state = TrashState.Moving)
                        }
                } catch (e: Throwable) {
                    remove(entries)
                    throw e
                }
                replace(entries)
                reached("moving")
                var done = ready.size
                val moved =
                    entries.sumOf { entry ->
                        finish(entry) {
                            done += it
                            progress(done, ready.size * 2)
                        }
                    }
                TrashResult(
                    entries.map { it.id },
                    moved,
                    waiting.size + ready.size - moved,
                )
            }
        }

    /** Removes the originals of a checked copy. Also finishes a move that was interrupted. */
    private suspend fun finish(entry: TrashEntry, progress: (Int) -> Unit = {}): Int {
        val messages = body(entry)
        val left = HashSet<TrashedMessage>()
        messages
            .groupBy { it.photo }
            .forEach { (photo, all) ->
                all.chunked(CHUNK).forEach { some ->
                    fun present(): List<TrashedMessage> {
                        val now = read(photo, some.map { it.id }).associate { it.id to it.key }
                        return some.filter { now[it.id] == it.key }
                    }
                    val ids = present().map { it.id }
                    if (ids.isNotEmpty()) {
                        if (photo) ids.forEach(::forgetSender)
                        resolver.delete(
                            uri(photo),
                            "_id IN (${ids.joinToString(",")}) AND " +
                                // A retry may have started since the copy was made.
                                if (photo)
                                    "msg_box<>${Mms.MESSAGE_BOX_OUTBOX} AND " +
                                        "NOT (m_type=$M_NOTICE AND IFNULL(st,0)=$DOWNLOADING)"
                                else
                                    "type NOT IN (${Sms.MESSAGE_TYPE_OUTBOX}," +
                                        "${Sms.MESSAGE_TYPE_QUEUED})",
                            null,
                        )
                        left += present()
                        reached("deleted")
                    }
                    progress(some.size)
                }
            }
        val kept = messages.filterNot { it in left }
        // Late results for these must not reach a new message that gets the same row number.
        SmsGateway(context).forget(kept.filterNot { it.photo }.map { it.id })
        MmsGateway(context).forget(kept.filter { it.photo }.map { it.id })
        if (kept.isEmpty()) {
            remove(listOf(entry))
            return 0
        }
        if (left.isNotEmpty()) store.write("trash-${entry.id}", json.encodeToString(kept))
        replace(listOf(entry.copy(count = kept.size, state = TrashState.Kept)))
        return kept.size
    }

    // Restoring

    /** Returns how many messages could not be put back. They stay in Trash. */
    override suspend fun restore(ids: Collection<String>): Int =
        withContext(Dispatchers.IO) {
            check(isSmsApp(context)) { "Not the SMS app" }
            lock.withLock {
                val entries = index().filter { it.id in ids && it.state == TrashState.Kept }
                replace(entries.map { it.copy(state = TrashState.Restoring) })
                reached("restoring")
                entries.sumOf { putBack(it, resumed = false) }
            }
        }

    private fun putBack(entry: TrashEntry, resumed: Boolean): Int {
        val all =
            try {
                body(entry)
            } catch (_: Exception) {
                // Unreadable. Keep it visible instead of hiding the loss.
                replace(listOf(entry.copy(state = TrashState.Kept)))
                return entry.count
            }
        // Only an interrupted restore can have put some of these back already.
        val before = if (resumed) present(all) else emptySet()
        val threads = HashMap<Set<String>, Long>()
        fun thread(people: Set<String>) =
            threads.getOrPut(people) { Telephony.Threads.getOrCreateThreadId(context, people) }
        all.filterNot { it.key in before }
            .partition { it.photo }
            .let { (photos, texts) ->
                texts.chunked(CHUNK).forEach { some ->
                    val rows =
                        some.map { message ->
                            values(message.values - "thread_id").apply {
                                message.values["address"]?.takeIf(String::isNotBlank)?.let {
                                    put(Sms.THREAD_ID, thread(setOf(it)))
                                }
                            }
                        }
                    runCatching { resolver.bulkInsert(Sms.CONTENT_URI, rows.toTypedArray()) }
                }
                photos.forEach { message ->
                    runCatching {
                        putBackPhoto(entry, message, thread(message.recipients.toSet()))
                    }
                }
            }
        reached("inserted")
        val back = present(all)
        val missing = all.filterNot { it.key in back }
        if (missing.isEmpty()) remove(listOf(entry))
        else {
            store.write("trash-${entry.id}", json.encodeToString(missing))
            replace(listOf(entry.copy(count = missing.size, state = TrashState.Kept)))
        }
        return missing.size
    }

    private fun putBackPhoto(entry: TrashEntry, message: TrashedMessage, thread: Long) {
        // Read every file first, so a damaged one does not leave half a message behind.
        val files = message.parts.map { part ->
            part.file?.let { requireNotNull(store.readBytes(fileKey(entry.id, it))) }
        }
        val uri =
            requireNotNull(
                resolver.insert(
                    Mms.CONTENT_URI,
                    values(message.values - "thread_id").apply { put(Mms.THREAD_ID, thread) },
                )
            )
        val row = ContentUris.parseId(uri)
        val target = ContentUris.withAppendedId(Mms.CONTENT_URI, row)
        try {
            message.addresses.forEach {
                requireNotNull(resolver.insert(Uri.withAppendedPath(target, "addr"), values(it)))
            }
            message.parts.zip(files).forEach { (part, bytes) ->
                val saved =
                    requireNotNull(
                        resolver.insert(
                            Uri.withAppendedPath(target, "part"),
                            values(part.values),
                        )
                    )
                if (bytes != null) resolver.openOutputStream(saved)!!.use { it.write(bytes) }
            }
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            throw e
        }
    }

    private fun values(map: Map<String, String>) =
        ContentValues().apply { map.forEach { (name, value) -> put(name, value) } }

    private fun present(messages: List<TrashedMessage>): Set<String> =
        messages
            .groupBy { it.photo }
            .flatMap { (photo, all) ->
                all.mapNotNull { it.values["date"]?.toLongOrNull() }
                    .distinct()
                    .chunked(CHUNK)
                    .flatMap { dates ->
                        rows(
                                uri(photo),
                                if (photo) arrayOf("date", "m_type", "tr_id", "m_id")
                                else arrayOf("date", "address", "type", "body"),
                                "date IN (${dates.joinToString(",")})",
                            )
                            .map { TrashedMessage(photo, 0, it).key }
                    }
            }
            .toSet()

    override suspend fun deleteForever(ids: Collection<String>) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                remove(index().filter { it.id in ids && it.state == TrashState.Kept })
            }
        }

    /** Finishes interrupted work and removes entries after 30 days. Safe to repeat. */
    suspend fun reconcile() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val now = System.currentTimeMillis()
                val all = index()
                remove(
                    all.filter {
                        it.state == TrashState.Writing ||
                            (it.state == TrashState.Kept && it.expired(now))
                    }
                )
                if (!isSmsApp(context)) return@withLock
                for (entry in all) {
                    try {
                        if (entry.state == TrashState.Moving) finish(entry)
                        if (entry.state == TrashState.Restoring) putBack(entry, resumed = true)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // One bad entry must not block the others. It is tried again next time.
                    }
                }
            }
        }

    internal companion object {
        const val INDEX = "trash.v1"
        const val CHUNK = 400
        const val MAX_PARTS = 40
        const val SPARE_SPACE = 20L * 1024 * 1024
        val json = Json { ignoreUnknownKeys = true }
        val lock = Mutex()
        val TEXT_COLUMNS =
            arrayOf(
                "thread_id",
                "address",
                "body",
                "date",
                "date_sent",
                "type",
                "read",
                "seen",
                "status",
                "error_code",
                "sub_id",
                "service_center",
                "protocol",
                "reply_path_present",
                "subject",
            )
        val PHOTO_COLUMNS =
            arrayOf(
                "thread_id",
                "date",
                "date_sent",
                "msg_box",
                "read",
                "seen",
                "m_id",
                "sub",
                "sub_cs",
                "ct_t",
                "ct_l",
                "exp",
                "m_cls",
                "m_type",
                "v",
                "m_size",
                "pri",
                "rr",
                "d_rpt",
                "resp_st",
                "st",
                "tr_id",
                "retr_st",
                "text_only",
                "sub_id",
            )
        val PART_COLUMNS = arrayOf("seq", "ct", "name", "chset", "cd", "fn", "cid", "cl", "text")
    }
}
