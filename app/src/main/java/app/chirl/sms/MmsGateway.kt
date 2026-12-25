package app.chirl.sms

import android.app.Activity
import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.provider.Telephony.Mms
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import app.chirl.data.PrivateStore
import app.chirl.matchNumber
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val MMS_SENT = "app.chirl.MMS_SENT"
const val MMS_DOWNLOADED = "app.chirl.MMS_DOWNLOADED"

// Message types and download states in the system provider.
internal const val M_SEND = 128
internal const val M_NOTICE = 130
internal const val M_RECEIVED = 132
internal const val DOWNLOADING = 129
internal const val DOWNLOAD_FAILED = 130
internal const val DOWNLOAD_REFUSED = 135
private const val ADDRESS_FROM = 137
private const val ADDRESS_TO = 151
private const val UTF8 = 106
internal const val HIDDEN_SENDER = "Unknown sender"

/** One transfer. [attempt] is its start time, so a late callback never matches a newer one. */
@Serializable
data class MmsJob(
    val row: Long,
    val attempt: Long,
    val download: Boolean,
    val tries: Int = 1,
    val running: Boolean = true,
) {
    fun lost(now: Long, restarted: Boolean, booted: Long = Long.MAX_VALUE) =
        running && ((restarted && attempt < booted) || now - attempt > 15 * 60_000)

    /** Downloading again is harmless, so it happens without a tap, but not forever. */
    fun retryNow(now: Long, restarted: Boolean) =
        download && !running && tries < 6 && (restarted || now - attempt > 5 * 60_000)
}

/** Everyone in the conversation except this phone. [mine] may be empty, as many SIMs hide it. */
fun threadMembers(
    from: String,
    to: List<String>,
    mine: List<String>,
    same: (String, String) -> Boolean = ::matchNumber,
): Set<String> {
    if (to.size < 2) return setOf(from)
    return setOf(from) + to.filter { number -> mine.none { same(it, number) } }
}

/** Photo messages. The system's MMS service does the network work. [mmsc] is set only by tests. */
class MmsGateway(context: Context, private val mmsc: String? = null) {
    private val context = context.applicationContext
    private val resolver = this.context.contentResolver
    private val store = PrivateStore(this.context)

    private fun jobs(): List<MmsJob> =
        store.read(KEY)?.let { Json.decodeFromString<List<MmsJob>>(it) }.orEmpty()

    private fun save(list: List<MmsJob>) = store.write(KEY, Json.encodeToString(list))

    private fun uri(row: Long) = ContentUris.withAppendedId(Mms.CONTENT_URI, row)

    private fun set(row: Long, vararg values: Pair<String, Int>) =
        resolver.update(
            uri(row),
            ContentValues().apply { values.forEach { put(it.first, it.second) } },
            null,
            null,
        )

    private data class Row(
        val type: Int,
        val location: String,
        val transaction: String,
        val line: Int,
        val expires: Long,
        val thread: Long,
    )

    private fun row(id: Long): Row? =
        resolver
            .query(
                uri(id),
                arrayOf(
                    Mms.MESSAGE_TYPE,
                    Mms.CONTENT_LOCATION,
                    Mms.TRANSACTION_ID,
                    Mms.SUBSCRIPTION_ID,
                    Mms.EXPIRY,
                    Mms.THREAD_ID,
                ),
                null,
                null,
                null,
            )
            ?.use {
                if (!it.moveToFirst()) null
                else
                    Row(
                        it.getInt(0),
                        it.getString(1).orEmpty(),
                        it.getString(2).orEmpty(),
                        it.getInt(3),
                        it.getLong(4),
                        it.getLong(5),
                    )
            }

    private fun address(row: Long, number: String, type: Int) {
        resolver.insert(
            Uri.withAppendedPath(uri(row), "addr"),
            ContentValues().apply {
                put(Mms.Addr.ADDRESS, number)
                put(Mms.Addr.CHARSET, UTF8)
                put(Mms.Addr.TYPE, type)
            },
        ) ?: error("Address not saved")
    }

    private fun part(row: Long, index: Int, part: MmsPart) {
        val text = part.type == "text/plain" || part.type == "application/smil"
        val saved =
            resolver.insert(
                Uri.withAppendedPath(uri(row), "part"),
                ContentValues().apply {
                    put(Mms.Part.SEQ, if (part.type == "application/smil") -1 else index)
                    put(Mms.Part.CONTENT_TYPE, part.type)
                    put(Mms.Part.NAME, part.name)
                    put(Mms.Part.CONTENT_LOCATION, part.name ?: "part$index")
                    if (text) {
                        put(Mms.Part.CHARSET, UTF8)
                        put(Mms.Part.TEXT, part.text)
                    }
                },
            ) ?: error("Part not saved")
        if (!text) resolver.openOutputStream(saved)!!.use { it.write(part.data) }
    }

    private fun create(box: Uri, values: ContentValues, fill: (Long) -> Unit): Long {
        val row = ContentUris.parseId(resolver.insert(box, values) ?: error("Not saved"))
        try {
            fill(row)
        } catch (e: Exception) {
            resolver.delete(uri(row), null, null)
            throw e
        }
        return row
    }

    private fun callback(action: String, job: MmsJob): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SmsStatusReceiver::class.java)
                .setAction(action)
                .setData(Uri.parse("mms-job://${job.row}/${job.attempt}")),
            // Android adds the carrier's answer to this intent.
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) or
                PendingIntent.FLAG_ONE_SHOT,
        )

    private fun start(row: Long, download: Boolean): MmsJob {
        val all = jobs()
        val old = all.find { it.row == row }
        val attempt = maxOf(System.currentTimeMillis(), (old?.attempt ?: 0) + 1)
        val job = MmsJob(row, attempt, download, (old?.tries ?: 0) + 1)
        save(all.filterNot { it.row == row } + job)
        return job
    }

    private fun file(job: MmsJob) =
        File(mmsFolder(context), "${if (job.download) "in" else "out"}-${job.row}-${job.attempt}")

    private suspend fun finish(data: Uri): MmsJob? =
        lock.withLock {
            val row = data.host?.toLongOrNull()
            val attempt = data.lastPathSegment?.toLongOrNull()
            val all = jobs()
            val job =
                all.find { it.row == row && it.attempt == attempt && it.running }
                    ?: return@withLock null
            val rest = all - job
            save(if (job.download) rest + job.copy(running = false) else rest)
            job
        }

    private fun forget(row: Long) = save(jobs().filterNot { it.row == row })

    suspend fun forget(rows: Collection<Long>) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val all = jobs()
                if (all.any { it.row in rows }) save(all.filterNot { it.row in rows })
            }
        }

    // Sending

    /** Returns false when nothing was saved, so the caller must keep the photos and text. */
    suspend fun send(number: String, body: String, photos: List<File>, line: Int?): Boolean =
        withContext(Dispatchers.IO) {
            val members = groupMembers(number)
            val to = members ?: listOf(number)
            if (
                (photos.isEmpty() && members == null) || !to.all(::canReply) || !isSmsApp(context)
            )
                return@withContext false
            val config = line?.let { manager(context, it).carrierConfigValues }
            val limit =
                config?.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 0)?.takeIf { it > 0 }
                    ?: (300 * 1024)
            // Many carriers list a very old pixel limit. The size in bytes is the one they enforce.
            val edge =
                maxOf(
                    1600,
                    config?.getInt(SmsManager.MMS_CONFIG_MAX_IMAGE_WIDTH, 0) ?: 0,
                    config?.getInt(SmsManager.MMS_CONFIG_MAX_IMAGE_HEIGHT, 0) ?: 0,
                )
            val text = body.toByteArray()
            val (cards, pictures) = photos.partition { it.extension == "vcf" }
            val cardParts = cards.map { MmsPart("text/x-vcard", "contact.vcf", it.readBytes()) }
            val room = limit - text.size - cardParts.sumOf { it.data.size } - 4096
            val budget = room * 95 / 100 / maxOf(1, pictures.size)
            require(room > 0 && (pictures.isEmpty() || budget > 8 * 1024)) { "No room for photos" }
            val parts = pictures.map { fitPhoto(it, budget, edge) } + cardParts
            lock.withLock {
                val row =
                    create(
                        Mms.Outbox.CONTENT_URI,
                        ContentValues().apply {
                            put(Mms.MESSAGE_TYPE, M_SEND)
                            put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_OUTBOX)
                            put(Mms.MMS_VERSION, 0x12)
                            put(Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
                            put(Mms.MESSAGE_CLASS, "personal")
                            put(Mms.DATE, System.currentTimeMillis() / 1000)
                            put(Mms.READ, 1)
                            put(Mms.SEEN, 1)
                            put(
                                Mms.THREAD_ID,
                                Telephony.Threads.getOrCreateThreadId(context, to.toSet()),
                            )
                            if (line != null) put(Mms.SUBSCRIPTION_ID, line)
                        },
                    ) { row ->
                        to.forEach { address(row, it, ADDRESS_TO) }
                        parts.forEachIndexed { index, it -> part(row, index, it) }
                        if (body.isNotBlank())
                            part(row, parts.size, MmsPart("text/plain", "text.txt", text))
                    }
                transmit(row, line)
            }
            true
        }

    /** Sends a failed row again. A second request finds no failed row and does nothing. */
    suspend fun retry(row: Long, line: Int): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val claimed =
                    resolver.update(
                        Mms.CONTENT_URI,
                        ContentValues().apply {
                            put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_OUTBOX)
                            put(Mms.RESPONSE_STATUS, 0)
                            put(Mms.DATE, System.currentTimeMillis() / 1000)
                            put(Mms.SUBSCRIPTION_ID, line)
                        },
                        "_id=? AND msg_box=? AND m_type=?",
                        arrayOf("$row", "${Mms.MESSAGE_BOX_FAILED}", "$M_SEND"),
                    )
                if (claimed != 1) return@withLock false
                transmit(row, line)
                true
            }
        }

    private suspend fun transmit(row: Long, line: Int?) {
        var file: File? = null
        try {
            requireNotNull(line) { "No line" }
            val to =
                resolver
                    .query(
                        Uri.withAppendedPath(uri(row), "addr"),
                        arrayOf(Mms.Addr.ADDRESS),
                        "type=$ADDRESS_TO",
                        null,
                        null,
                    )!!
                    .use {
                        require(it.count > 0)
                        buildList { while (it.moveToNext()) add(it.getString(0)) }
                    }
            val parts =
                resolver
                    .query(
                        Uri.withAppendedPath(uri(row), "part"),
                        arrayOf(Mms.Part._ID, Mms.Part.CONTENT_TYPE, Mms.Part.TEXT),
                        "ct<>'application/smil'",
                        null,
                        "seq,_id",
                    )!!
                    .use {
                        buildList {
                            while (it.moveToNext()) {
                                val type = it.getString(1)
                                val data =
                                    if (type == "text/plain")
                                        it.getString(2).orEmpty().toByteArray()
                                    else
                                        resolver.openInputStream(partUri(it.getLong(0)))!!.use {
                                            input ->
                                            input.readBytes()
                                        }
                                add(MmsPart(type, null, data))
                            }
                        }
                    }
            val job = start(row, download = false)
            file = file(job)
            file.writeBytes(
                composeMms("connect-$row-${job.attempt}", to, job.attempt / 1000, parts)
            )
            manager(context, line)
                .sendMultimediaMessage(
                    context,
                    shareable(context, file),
                    mmsc,
                    null,
                    callback(MMS_SENT, job),
                )
        } catch (_: Exception) {
            file?.delete()
            forget(row)
            fail(row, SmsManager.MMS_ERROR_UNSPECIFIED)
        }
    }

    private suspend fun fail(row: Long, code: Int) {
        val changed = set(row, Mms.MESSAGE_BOX to Mms.MESSAGE_BOX_FAILED, Mms.RESPONSE_STATUS to code)
        val thread = row(row)?.thread
        if (changed == 0 || thread == null) return
        val to = runCatching { recipients(context)[thread] }.getOrNull().orEmpty()
        val chat = to.singleOrNull() ?: if (to.isEmpty()) return else groupId(to)
        showUnsent(context, thread, chat, unsure = code == UNCONFIRMED)
    }

    suspend fun onSent(data: Uri, result: Int, answer: ByteArray?) =
        withContext(Dispatchers.IO) {
            val job = finish(data) ?: return@withContext
            file(job).delete()
            val response =
                answer?.let { runCatching { parseMms(it) }.getOrNull() } as? MmsPdu.SendResult
            when {
                result == Activity.RESULT_OK && response?.status == MMS_OK ->
                    resolver.update(
                        uri(job.row),
                        ContentValues().apply {
                            put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_SENT)
                            put(Mms.RESPONSE_STATUS, MMS_OK)
                            put(Mms.MESSAGE_ID, response.messageId)
                        },
                        null,
                        null,
                    )
                // The carrier may have accepted it before the connection broke.
                (result == Activity.RESULT_OK && response == null) ||
                    result == SmsManager.MMS_ERROR_IO_ERROR -> fail(job.row, UNCONFIRMED)
                else -> fail(job.row, response?.status ?: result)
            }
        }

    // Receiving

    /** Saves the carrier's notice once. Returns its row, or null for a repeat or another type. */
    suspend fun receiveNotice(pdu: ByteArray, line: Int): Long? =
        withContext(Dispatchers.IO) {
            if (!isSmsApp(context)) return@withContext null
            val notice = parseMms(pdu) as? MmsPdu.Notice ?: return@withContext null
            lock.withLock {
                val append =
                    line >= 0 &&
                        manager(context, line)
                            .carrierConfigValues
                            ?.getBoolean(SmsManager.MMS_CONFIG_APPEND_TRANSACTION_ID) == true
                val location = notice.location + if (append) notice.transaction else ""
                val known =
                    resolver
                        .query(
                            Mms.CONTENT_URI,
                            arrayOf(Mms._ID),
                            "ct_l=? AND tr_id=?",
                            arrayOf(location, notice.transaction),
                            null,
                        )
                        ?.use { it.count > 0 } == true
                if (known) return@withLock null
                val now = System.currentTimeMillis() / 1000
                val from = notice.from ?: HIDDEN_SENDER
                create(
                    Mms.Inbox.CONTENT_URI,
                    ContentValues().apply {
                        put(Mms.MESSAGE_TYPE, M_NOTICE)
                        put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_INBOX)
                        put(Mms.MMS_VERSION, 0x12)
                        put(Mms.CONTENT_LOCATION, location)
                        put(Mms.TRANSACTION_ID, notice.transaction)
                        put(Mms.MESSAGE_SIZE, notice.size)
                        put(Mms.DATE, now)
                        put(Mms.READ, 0)
                        put(Mms.SEEN, 0)
                        notice.expiry?.let {
                            put(Mms.EXPIRY, if (notice.absolute) it else now + it)
                        }
                        subject(notice.subject)
                        put(
                            Mms.THREAD_ID,
                            Telephony.Threads.getOrCreateThreadId(context, from),
                        )
                        if (line >= 0) put(Mms.SUBSCRIPTION_ID, line)
                    },
                ) {
                    address(it, from, ADDRESS_FROM)
                }
            }
        }

    // The provider keeps the subject as raw bytes in a Latin-1 string.
    private fun ContentValues.subject(value: String?) {
        if (value.isNullOrBlank()) return
        put(Mms.SUBJECT, String(value.toByteArray(), Charsets.ISO_8859_1))
        put(Mms.SUBJECT_CHARSET, UTF8)
    }

    /** Downloading while roaming can be expensive, so it then waits for a tap. */
    fun roaming(line: Int) =
        context
            .getSystemService(TelephonyManager::class.java)
            .createForSubscriptionId(line)
            .isNetworkRoaming

    /** Returns false when the message is already downloading or no longer waiting. */
    suspend fun download(row: Long): Boolean =
        withContext(Dispatchers.IO) { lock.withLock { downloadLocked(row) } }

    private fun downloadLocked(row: Long): Boolean {
        val claimed =
            resolver.update(
                Mms.CONTENT_URI,
                ContentValues().apply { put(Mms.STATUS, DOWNLOADING) },
                "_id=? AND m_type=$M_NOTICE AND (st IS NULL OR st<>$DOWNLOADING)",
                arrayOf("$row"),
            )
        if (claimed != 1) return false
        val job = start(row, download = true)
        try {
            val notice = requireNotNull(row(row))
            // Only the SIM that got the notice can fetch the message.
            manager(context, notice.line)
                .downloadMultimediaMessage(
                    context,
                    notice.location,
                    shareable(context, file(job)),
                    null,
                    callback(MMS_DOWNLOADED, job),
                )
        } catch (_: Exception) {
            save(jobs().map { if (it == job) it.copy(running = false) else it })
            set(row, Mms.STATUS to DOWNLOAD_FAILED)
        }
        return true
    }

    /** The alert to show, or null when the callback was a repeat. */
    suspend fun onDownloaded(data: Uri, result: Int): SmsGateway.Received? =
        withContext(Dispatchers.IO) {
            val job = finish(data) ?: return@withContext null
            val file = file(job)
            try {
                val notice = row(job.row) ?: return@withContext null
                val message =
                    if (result != Activity.RESULT_OK) null
                    else runCatching { parseMms(file.readBytes()) }.getOrNull() as? MmsPdu.Message
                val status = message?.status ?: MMS_OK
                if (message == null || status != MMS_OK) {
                    set(
                        job.row,
                        // From 0xE0 the carrier will never deliver this message.
                        Mms.STATUS to if (status >= 0xE0) DOWNLOAD_REFUSED else DOWNLOAD_FAILED,
                    )
                    // Later automatic tries stay quiet.
                    return@withContext if (job.tries > 1) null
                    else received(notice, sender(job.row), "Photo message. Tap to download.")
                }
                val saved = lock.withLock {
                    try {
                        keep(job.row, notice, message).also { forget(job.row) }
                    } catch (_: Exception) {
                        // Often full storage. The carrier still has it, because Connect has not
                        // confirmed it.
                        set(job.row, Mms.STATUS to DOWNLOAD_FAILED)
                        null
                    }
                }
                if (saved == null)
                    return@withContext received(
                        notice,
                        sender(job.row),
                        "Couldn’t save a photo message.",
                    )
                confirm(notice)
                // A group's message is kept elsewhere than its notice, whose alert would stay behind.
                if (saved.thread != notice.thread) hideMessages(context, notice.thread)
                saved
            } finally {
                file.delete()
            }
        }

    /** The alert for a message that Connect will not download by itself. */
    suspend fun waiting(row: Long): SmsGateway.Received? =
        withContext(Dispatchers.IO) {
            row(row)?.let { received(it, sender(row), "Photo message. Tap to download.") }
        }

    private fun received(notice: Row, from: String, text: String) =
        SmsGateway.Received(notice.thread, from, text, notice.line, saved = true)

    private fun sender(row: Long): String =
        resolver
            .query(
                Uri.withAppendedPath(uri(row), "addr"),
                arrayOf(Mms.Addr.ADDRESS),
                "type=$ADDRESS_FROM",
                null,
                null,
            )
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: HIDDEN_SENDER

    private fun keep(old: Long, notice: Row, message: MmsPdu.Message): SmsGateway.Received {
        // Remove a copy left by an interrupted save.
        resolver.delete(
            Mms.CONTENT_URI,
            "m_type=$M_RECEIVED AND ct_l=? AND tr_id=?",
            arrayOf(notice.location, notice.transaction),
        )
        val from = message.from ?: sender(old)
        val members = threadMembers(from, message.to, ownNumbers(notice.line))
        val thread = Telephony.Threads.getOrCreateThreadId(context, members)
        create(
            Mms.Inbox.CONTENT_URI,
            ContentValues().apply {
                put(Mms.MESSAGE_TYPE, M_RECEIVED)
                put(Mms.MESSAGE_BOX, Mms.MESSAGE_BOX_INBOX)
                put(Mms.MMS_VERSION, 0x12)
                put(Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related")
                put(Mms.CONTENT_LOCATION, notice.location)
                put(Mms.TRANSACTION_ID, notice.transaction)
                put(Mms.MESSAGE_ID, message.messageId)
                put(Mms.DATE, System.currentTimeMillis() / 1000)
                message.date?.let { put(Mms.DATE_SENT, it) }
                put(Mms.READ, 0)
                put(Mms.SEEN, 0)
                put(Mms.THREAD_ID, thread)
                subject(message.subject)
                put(Mms.SUBSCRIPTION_ID, notice.line)
            },
        ) { row ->
            address(row, from, ADDRESS_FROM)
            message.to.forEach { address(row, it, ADDRESS_TO) }
            message.parts.forEachIndexed { index, it -> part(row, index, it) }
        }
        resolver.delete(uri(old), null, null)
        val text =
            message.parts.filter { it.type == "text/plain" }.joinToString("\n") { it.text }
        return SmsGateway.Received(
            thread,
            from,
            text.ifBlank { "Photo" },
            notice.line,
            saved = true,
            group = members.size > 1,
        )
    }

    @Suppress("DEPRECATION", "MissingPermission", "HardwareIds")
    private fun ownNumbers(line: Int): List<String> =
        // The default SMS app may read this. Many SIMs leave it empty.
        listOfNotNull(
            runCatching {
                    context
                        .getSystemService(TelephonyManager::class.java)
                        .createForSubscriptionId(line)
                        .line1Number
                }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
        )

    /** Without this the carrier keeps announcing the message. The photo is already saved. */
    private fun confirm(notice: Row) {
        runCatching {
            val file = File(mmsFolder(context), "ack-" + System.nanoTime())
            file.writeBytes(composeReceived(notice.transaction))
            val sms = manager(context, notice.line)
            val toMessage =
                sms.carrierConfigValues?.getBoolean(
                    SmsManager.MMS_CONFIG_NOTIFY_WAP_MMSC_ENABLED
                ) == true
            sms.sendMultimediaMessage(
                context,
                shareable(context, file),
                if (toMessage) notice.location else mmsc,
                null,
                null,
            )
        }
    }

    /** Settles transfers that can no longer report back. Only downloads start again by itself. */
    suspend fun reconcile(restarted: Boolean) =
        withContext(Dispatchers.IO) {
            if (!isSmsApp(context)) return@withContext
            lock.withLock {
                clearOldFiles(context)
                val now = System.currentTimeMillis()
                val lost = jobs().filter { it.lost(now, restarted, bootedAt()) }
                lost.filterNot { it.download }.forEach { fail(it.row, UNCONFIRMED) }
                if (lost.isNotEmpty())
                    save(
                        jobs().mapNotNull {
                            if (it !in lost) it
                            else if (it.download) it.copy(running = false) else null
                        }
                    )
                val active = jobs().filter { it.running }.map { it.row }
                resolver.update(
                    Mms.CONTENT_URI,
                    ContentValues().apply { put(Mms.STATUS, DOWNLOAD_FAILED) },
                    "m_type=$M_NOTICE AND st=$DOWNLOADING AND " +
                        "_id NOT IN (${active.joinToString(",")})",
                    null,
                )
                jobs().filter { it.retryNow(now, restarted) }.forEach { job ->
                    val notice = row(job.row)
                    if (notice == null || notice.type != M_NOTICE) forget(job.row)
                    else if (
                        (notice.expires == 0L || notice.expires > now / 1000) &&
                            !roaming(notice.line)
                    )
                        downloadLocked(job.row)
                }
            }
        }

    suspend fun markRead(rows: List<Long>) =
        withContext(Dispatchers.IO) {
            if (!isSmsApp(context)) return@withContext
            rows.chunked(400).forEach { ids ->
                resolver.update(
                    Mms.CONTENT_URI,
                    ContentValues().apply {
                        put(Mms.READ, 1)
                        put(Mms.SEEN, 1)
                    },
                    "read=0 AND _id IN (${ids.joinToString(",")})",
                    null,
                )
            }
        }

    private companion object {
        const val KEY = "mms-jobs.v1"
        val lock = Mutex()
    }
}
