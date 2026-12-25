package app.chirl.sms

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.provider.Telephony.Sms
import android.telephony.SmsManager
import android.telephony.SmsMessage
import android.telephony.SubscriptionManager
import app.chirl.data.PrivateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

const val SMS_SENT = "app.chirl.SMS_SENT"
const val SMS_DELIVERED = "app.chirl.SMS_DELIVERED"

data class SmsLine(val id: Int, val label: String)

fun smsLines(context: Context): List<SmsLine> {
    if (
        context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
    )
        return emptyList()
    return try {
        context
            .getSystemService(SubscriptionManager::class.java)
            .activeSubscriptionInfoList
            .orEmpty()
            .map { SmsLine(it.subscriptionId, "SIM " + (it.simSlotIndex + 1)) }
    } catch (_: SecurityException) {
        emptyList()
    }
}

fun smsLine(context: Context, chosen: Int?): LineChoice =
    chooseLine(
        smsLines(context).map { it.id },
        SubscriptionManager.getDefaultSmsSubscriptionId(),
        chosen,
    )

fun isSmsApp(context: Context) =
    context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_SMS)

@Suppress("DEPRECATION")
internal fun manager(context: Context, line: Int): SmsManager =
    if (Build.VERSION.SDK_INT >= 31)
        context.getSystemService(SmsManager::class.java).createForSubscriptionId(line)
    else SmsManager.getSmsManagerForSubscriptionId(line)

/** Some carriers do not offer photo messages, and Android then refuses every transfer. */
fun photosAllowed(context: Context, line: Int): Boolean =
    runCatching {
            manager(context, line)
                .carrierConfigValues
                .getBoolean(SmsManager.MMS_CONFIG_MMS_ENABLED, true)
        }
        .getOrDefault(true)

/**
 * Sends through the system provider. The row is saved before the radio is asked to send, so a
 * message is never in flight without being visible. A failed row is only sent again on request.
 */
class SmsGateway(context: Context) {
    private val context = context.applicationContext
    private val resolver = this.context.contentResolver
    private val store = PrivateStore(this.context)

    private fun attempts(): List<SendAttempt> =
        store.read(KEY)?.let { Json.decodeFromString<List<SendAttempt>>(it) }.orEmpty()

    private fun save(list: List<SendAttempt>) = store.write(KEY, Json.encodeToString(list))

    /** Returns false when nothing was saved, so the caller must keep the text. */
    suspend fun send(number: String, body: String, line: Int?): Boolean = post(number, body, line) != null

    /** Waits until Android says whether the text left the phone. Null when it takes too long to know. */
    suspend fun settled(row: Long): Boolean? =
        withContext(Dispatchers.IO) {
            repeat(60) {
                val type =
                    resolver.query(uri(row), arrayOf(Sms.TYPE), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getInt(0) else null }
                when (type) {
                    Sms.MESSAGE_TYPE_SENT -> return@withContext true
                    Sms.MESSAGE_TYPE_FAILED, null -> return@withContext false
                }
                delay(500)
            }
            null
        }

    /** Hands a text to Android and gives its row, or null when it could not even try. */
    suspend fun post(number: String, body: String, line: Int?): Long? =
        withContext(Dispatchers.IO) {
            if (body.isBlank() || !canReply(number) || !isSmsApp(context)) return@withContext null
            lock.withLock {
                val values =
                    ContentValues().apply {
                        put(Sms.ADDRESS, number)
                        put(Sms.BODY, body)
                        put(Sms.DATE, System.currentTimeMillis())
                        put(Sms.READ, 1)
                        put(Sms.SEEN, 1)
                        put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX)
                        put(Sms.STATUS, Sms.STATUS_NONE)
                        put(
                            Sms.THREAD_ID,
                            Telephony.Threads.getOrCreateThreadId(context, number),
                        )
                        if (line != null) put(Sms.SUBSCRIPTION_ID, line)
                    }
                val row =
                    resolver.insert(Sms.CONTENT_URI, values)?.let(ContentUris::parseId)
                        ?: return@withLock null
                transmit(row, number, body, line)
                row
            }
        }

    /** Sends a failed row again. A second request finds no failed row and does nothing. */
    suspend fun retry(row: Long, line: Int): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val message =
                    resolver
                        .query(uri(row), arrayOf(Sms.ADDRESS, Sms.BODY), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) to it.getString(1) else null }
                        ?: return@withLock false
                val claimed =
                    resolver.update(
                        Sms.CONTENT_URI,
                        ContentValues().apply {
                            put(Sms.TYPE, Sms.MESSAGE_TYPE_OUTBOX)
                            put(Sms.STATUS, Sms.STATUS_NONE)
                            put(Sms.ERROR_CODE, 0)
                            put(Sms.DATE, System.currentTimeMillis())
                            put(Sms.SUBSCRIPTION_ID, line)
                        },
                        // A text the network could not deliver was sent, so it can go again too.
                        "_id=? AND (type=? OR (type=? AND status=?))",
                        arrayOf(
                            "$row",
                            "${Sms.MESSAGE_TYPE_FAILED}",
                            "${Sms.MESSAGE_TYPE_SENT}",
                            "${Sms.STATUS_FAILED}",
                        ),
                    )
                if (claimed != 1) return@withLock false
                transmit(row, message.first, message.second, line)
                true
            }
        }

    private suspend fun transmit(row: Long, number: String, body: String, line: Int?) {
        try {
            requireNotNull(line) { "No line" }
            val sms = manager(context, line)
            val parts = sms.divideMessage(body)
            val previous = attempts()
            val attempt = (previous.find { it.row == row }?.attempt ?: 0) + 1
            val now = System.currentTimeMillis()
            save(
                previous.filterNot { it.row == row || now - it.startedAt > KEEP } +
                    SendAttempt(row, attempt, parts.size, now)
            )
            val sent = ArrayList<PendingIntent>()
            val delivered = ArrayList<PendingIntent>()
            parts.indices.forEach { part ->
                sent += callback(SMS_SENT, row, attempt, part)
                delivered += callback(SMS_DELIVERED, row, attempt, part)
            }
            sms.sendMultipartTextMessage(number, null, parts, sent, delivered)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            fail(row, SmsManager.RESULT_ERROR_GENERIC_FAILURE)
        }
    }

    private fun callback(action: String, row: Long, attempt: Int, part: Int): PendingIntent {
        // Android adds the status report to the delivery intent, so that one must be mutable.
        val mutability =
            if (action == SMS_DELIVERED && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE
            else if (action == SMS_DELIVERED) 0
            else PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SmsStatusReceiver::class.java)
                .setAction(action)
                .setData(Uri.parse("sms-part://$row/$attempt/$part")),
            mutability or PendingIntent.FLAG_ONE_SHOT,
        )
    }

    private fun uri(row: Long) = ContentUris.withAppendedId(Sms.CONTENT_URI, row)

    private suspend fun fail(row: Long, code: Int) {
        val changed =
            resolver.update(
                uri(row),
                ContentValues().apply {
                    put(Sms.TYPE, Sms.MESSAGE_TYPE_FAILED)
                    put(Sms.ERROR_CODE, code)
                },
                null,
                null,
            )
        if (changed == 0) return
        val (number, thread) =
            resolver.query(uri(row), arrayOf(Sms.ADDRESS, Sms.THREAD_ID), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0).orEmpty() to it.getLong(1) else null } ?: return
        showUnsent(context, thread, number, unsure = code == UNCONFIRMED)
    }

    private suspend fun track(data: Uri, change: (SendAttempt, Int) -> SendAttempt) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val row = data.host?.toLongOrNull() ?: return@withLock null
                val (attempt, part) =
                    data.pathSegments.mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }
                        ?: return@withLock null
                val all = attempts()
                val before =
                    all.find { it.row == row && it.attempt == attempt } ?: return@withLock null
                val after = change(before, part)
                if (after == before) return@withLock null
                save(all.map { if (it === before) after else it })
                before to after
            }
        }

    suspend fun onSent(data: Uri, result: Int) {
        val (before, after) =
            track(data) { it, part -> it.sentPart(part, result == Activity.RESULT_OK) } ?: return
        if (after.failed && !after.unheard && (!before.failed || before.unheard)) fail(after.row, result)
        else if (after.allSent && !before.allSent) {
            hideUnsent(context, after.row)
            resolver.update(
                uri(after.row),
                ContentValues().apply {
                    put(Sms.TYPE, Sms.MESSAGE_TYPE_SENT)
                    put(Sms.ERROR_CODE, 0)
                    put(
                        Sms.STATUS,
                        if (after.allDelivered) Sms.STATUS_COMPLETE else Sms.STATUS_PENDING,
                    )
                },
                null,
                null,
            )
        }
    }

    private fun hideUnsent(context: Context, row: Long) {
        resolver.query(uri(row), arrayOf(Sms.THREAD_ID), null, null, null)
            ?.use { if (it.moveToFirst()) hideUnsent(context, thread = it.getLong(0)) }
    }

    suspend fun onDelivered(data: Uri, pdu: ByteArray?, format: String?) {
        // Without a status report there is no proof of delivery, so claim nothing.
        val status = pdu?.let { SmsMessage.createFromPdu(it, format) }?.status ?: return
        when (deliveryStatus(status)) {
            Delivery.Pending -> return
            Delivery.Failed ->
                // Goes through the attempt list, so a report for a deleted text is ignored.
                track(data) { it, part ->
                        if (part < it.parts) it.copy(undelivered = true) else it
                    }
                    ?.let { (_, after) -> setStatus(after.row, Sms.STATUS_FAILED) }
            Delivery.Delivered -> {
                val (_, after) = track(data) { it, part -> it.deliveredPart(part) } ?: return
                if (after.allDelivered) setStatus(after.row, Sms.STATUS_COMPLETE)
            }
        }
    }

    private fun setStatus(row: Long, status: Int) {
        resolver.update(uri(row), ContentValues().apply { put(Sms.STATUS, status) }, null, null)
    }

    /**
     * Android can give a deleted text's row to a new one. The attempt number is kept, so late
     * reports for the old text match nothing.
     */
    suspend fun forget(rows: Collection<Long>) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val all = attempts()
                if (all.any { it.row in rows })
                    save(all.map { if (it.row in rows) it.copy(parts = 0, sent = emptySet()) else it })
            }
        }

    /** Marks sends whose result can no longer arrive. It never sends anything again. */
    suspend fun reconcile(restarted: Boolean) =
        withContext(Dispatchers.IO) {
            if (!isSmsApp(context)) return@withContext
            lock.withLock {
                val now = System.currentTimeMillis()
                val all = attempts()
                val lost = all.filter { it.lost(now, restarted, bootedAt()) }
                if (lost.isEmpty()) return@withLock
                lost.forEach { fail(it.row, UNCONFIRMED) }
                save(all.map { if (it in lost) it.copy(failed = true, unheard = true) else it })
            }
        }

    suspend fun markRead(rows: List<Long>) =
        withContext(Dispatchers.IO) {
            if (!isSmsApp(context)) return@withContext
            rows.chunked(400).forEach { ids ->
                resolver.update(
                    Sms.CONTENT_URI,
                    ContentValues().apply {
                        put(Sms.READ, 1)
                        put(Sms.SEEN, 1)
                    },
                    "read=0 AND _id IN (${ids.joinToString(",")})",
                    null,
                )
            }
        }

    /** Saves a received text once, even if the network delivers it again. Returns its thread. */
    suspend fun receive(messages: List<SmsMessage>, line: Int): Received? =
        withContext(Dispatchers.IO) {
            val first = messages.firstOrNull() ?: return@withContext null
            val number = first.displayOriginatingAddress ?: return@withContext null
            val body = messages.joinToString("") { it.displayMessageBody.orEmpty() }
            val sentAt = first.timestampMillis
            // A text that cannot be saved must still be seen, so the alert carries its words.
            val unsaved = Received(-1, number, body, line, saved = false, sentAt = sentAt)
            try {
            lock.withLock {
                val thread = Telephony.Threads.getOrCreateThreadId(context, number)
                val repeated =
                    resolver
                        .query(
                            Sms.Inbox.CONTENT_URI,
                            arrayOf(Sms._ID),
                            "thread_id=? AND date_sent=? AND body=?",
                            arrayOf(thread.toString(), sentAt.toString(), body),
                            null,
                        )
                        ?.use { it.count > 0 } == true
                if (repeated) return@withLock null
                val now = System.currentTimeMillis()
                val saved =
                    resolver.insert(
                        Sms.Inbox.CONTENT_URI,
                        ContentValues().apply {
                            put(Sms.ADDRESS, number)
                            put(Sms.BODY, body)
                            put(Sms.DATE, now)
                            put(Sms.DATE_SENT, sentAt)
                            put(Sms.READ, 0)
                            put(Sms.SEEN, 0)
                            put(Sms.THREAD_ID, thread)
                            put(Sms.SERVICE_CENTER, first.serviceCenterAddress)
                            put(Sms.PROTOCOL, first.protocolIdentifier)
                            put(Sms.REPLY_PATH_PRESENT, if (first.isReplyPathPresent) 1 else 0)
                            if (line >= 0) put(Sms.SUBSCRIPTION_ID, line)
                        },
                    )
                Received(
                    thread,
                    number,
                    body,
                    line,
                    saved != null,
                    row = saved?.lastPathSegment?.toLongOrNull(),
                    date = now,
                    sentAt = sentAt,
                )
            }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                unsaved
            }
        }

    data class Received(
        val thread: Long,
        val number: String,
        val body: String,
        val line: Int,
        val saved: Boolean,
        /** Set for a saved text. */
        val row: Long? = null,
        val date: Long = System.currentTimeMillis(),
        val sentAt: Long = date,
        val group: Boolean = false,
    )

    private companion object {
        const val KEY = "sms-attempts.v1"
        const val KEEP = 7 * 24 * 3_600_000L
        val lock = Mutex()
    }
}
