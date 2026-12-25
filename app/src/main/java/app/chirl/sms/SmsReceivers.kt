package app.chirl.sms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import app.chirl.MainActivity
import app.chirl.addressKey
import app.chirl.alertPerson
import app.chirl.deviceRepositories
import app.chirl.faceIcon
import app.chirl.initRegion
import app.chirl.smart.Code
import app.chirl.smart.findCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val CHANNEL = "messages"
private const val NOTIFICATION = 723
private const val REPLY = "app.chirl.SMS_REPLY"
private const val READ = "app.chirl.SMS_READ"
private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** The conversation on screen. It updates in place, so it does not also raise an alert. */
object OpenChat {
    @Volatile var address: String? = null
}

internal fun BroadcastReceiver.background(work: suspend () -> Unit) {
    val result = goAsync()
    scope.launch {
        try {
            work()
        } catch (_: Exception) {
            // Message content must never reach the log.
        } finally {
            result.finish()
        }
    }
}

private fun line(intent: Intent) =
    intent.getIntExtra(
        SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
        intent.getIntExtra("subscription", SubscriptionManager.INVALID_SUBSCRIPTION_ID),
    )

class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Sms.Intents.getMessagesFromIntent(intent)?.toList().orEmpty()
        background {
            val received = SmsGateway(context).receive(parts, line(intent)) ?: return@background
            initRegion(context)
            val code = findCode(received.body)
            try {
                val open = OpenChat.address == addressKey(received.number) && received.saved
                // A muted person can still send a code that is needed now.
                if (!open && (code != null || !muted(context, received)))
                    showMessage(context, received, code)
            } finally {
                if (code != null && received.row != null)
                    CodeCleanup(context).arrived(received.row, received.date, received.number)
            }
            CodeCleanup(context).run()
            OfferCleanup(context).run()
        }
    }
}

/** The name of the conversation, which is not the sender when it is a group. */
private fun conversation(context: Context, message: SmsGateway.Received): String =
    if (!message.group) message.number
    else
        runCatching { recipients(context)[message.thread] }.getOrNull()?.let(::groupId)
            ?: message.number

private fun muted(context: Context, message: SmsGateway.Received) =
    app.chirl.phone.CallSettings.muted(context, addressKey(conversation(context, message)))

/** Saves the notice first, so a failed download can be tried again. */
class MmsPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val pdu = intent.getByteArrayExtra("data") ?: return
        val line = line(intent)
        background { receivePhotoNotice(context, pdu, line) }
    }
}

internal suspend fun receivePhotoNotice(context: Context, pdu: ByteArray, line: Int) {
    initRegion(context)
    val gateway = MmsGateway(context)
    val row = gateway.receiveNotice(pdu, line) ?: return
    if (gateway.roaming(line))
        gateway.waiting(row)?.let { if (!muted(context, it)) showMessage(context, it) }
    else gateway.download(row)
}

class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val data = intent.data
        val code = resultCode
        val gateway = SmsGateway(context)
        when (intent.action) {
            SMS_SENT -> background { gateway.onSent(data ?: return@background, code) }
            SMS_DELIVERED ->
                background {
                    gateway.onDelivered(
                        data ?: return@background,
                        intent.getByteArrayExtra("pdu"),
                        intent.getStringExtra("format"),
                    )
                }
            MMS_SENT ->
                background {
                    MmsGateway(context)
                        .onSent(
                            data ?: return@background,
                            code,
                            intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA),
                        )
                }
            MMS_DOWNLOADED ->
                background {
                    initRegion(context)
                    val received =
                        MmsGateway(context).onDownloaded(data ?: return@background, code)
                            ?: return@background
                    val open = OpenChat.address == addressKey(conversation(context, received))
                    if (!open && !muted(context, received))
                        showMessage(context, received)
                }
            Intent.ACTION_BOOT_COMPLETED ->
                background {
                    gateway.reconcile(restarted = true)
                    MmsGateway(context).reconcile(restarted = true)
                    Trash(context).reconcile()
                    CodeCleanup(context).run()
                }
            CLEAN_CODES -> background { CodeCleanup(context).run() }
        }
    }
}

class SmsActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val number = intent.getStringExtra("number") ?: return
        val thread = intent.getLongExtra("thread", -1)
        val line = intent.getIntExtra("line", -1)
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY)?.toString()
        val gateway = SmsGateway(context)
        background {
            if (intent.action == REPLY) {
                initRegion(context)
                val prefs = app.chirl.phone.CallSettings.of(context)
                // The SIM chosen for this chat comes first, then the one that got the text.
                val choice = smsLine(context, prefs.lines[addressKey(number)] ?: line.takeIf { it >= 0 })
                // Without its line the reply is saved as failed, so the text is not lost.
                val words = app.chirl.chat.signed(text.orEmpty(), prefs.signature)
                if (!gateway.send(number, words, (choice as? LineChoice.Ready)?.id))
                    return@background
            }
            val (photos, texts) = shown(context, thread).partition { it.photo }
            gateway.markRead(texts.map { it.id })
            MmsGateway(context).markRead(photos.map { it.id })
            hideAlert(context, thread)
        }
    }
}

/** Lets the phone app decline a call with a text. */
class RespondService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request =
            intent?.data?.encodedSchemeSpecificPart?.let {
                composeRequest(it, intent.getStringExtra(Intent.EXTRA_TEXT))
            }
        scope.launch {
            try {
                if (request != null) {
                    initRegion(this@RespondService)
                    val chosen = app.chirl.phone.CallSettings.of(this@RespondService).lines[addressKey(request.number)]
                    val line = smsLine(this@RespondService, chosen) as? LineChoice.Ready
                    SmsGateway(this@RespondService).send(request.number, request.body, line?.id)
                }
            } catch (_: Exception) {
                // The call is already declined. The message list shows whether a text was saved.
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }
}

private data class Unread(
    val id: Long,
    val body: String,
    val date: Long,
    val photo: Boolean = false,
)

private fun unread(context: Context, thread: Long): List<Unread> =
    (unreadTexts(context, thread) + unreadPhotos(context, thread)).sortedBy { it.date }

/** A code has its own alert, so the one for messages leaves it out. */
private fun shown(context: Context, thread: Long) =
    unread(context, thread).filter { it.photo || findCode(it.body) == null }

private fun unreadPhotos(context: Context, thread: Long): List<Unread> =
    context.contentResolver
        .query(
            Mms.Inbox.CONTENT_URI,
            arrayOf(Mms._ID, Mms.DATE, Mms.MESSAGE_TYPE),
            "thread_id=? AND read=0 AND m_type IN ($M_NOTICE,$M_RECEIVED)",
            arrayOf(thread.toString()),
            null,
        )
        ?.use {
            buildList {
                while (it.moveToNext()) {
                    val text =
                        if (it.getInt(2) == M_NOTICE) "Photo message. Tap to download."
                        else photoText(context, it.getLong(0))
                    add(Unread(it.getLong(0), text, it.getLong(1) * 1000, photo = true))
                }
            }
        }
        .orEmpty()

private fun photoText(context: Context, row: Long): String =
    context.contentResolver
        .query(
            Uri.parse("content://mms/$row/part"),
            arrayOf(Mms.Part.TEXT),
            "ct='text/plain'",
            null,
            null,
        )
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
        .orEmpty()
        .ifBlank { "Photo" }

private fun unreadTexts(context: Context, thread: Long): List<Unread> =
    context.contentResolver
        .query(
            Sms.Inbox.CONTENT_URI,
            arrayOf(Sms._ID, Sms.BODY, Sms.DATE),
            "thread_id=? AND read=0",
            arrayOf(thread.toString()),
            "date ASC",
        )
        ?.use {
            buildList {
                while (it.moveToNext())
                    add(Unread(it.getLong(0), it.getString(1).orEmpty(), it.getLong(2)))
            }
        }
        .orEmpty()

private fun alerts(context: Context) =
    context.getSystemService(NotificationManager::class.java).also {
        it.createNotificationChannel(
            NotificationChannel(CHANNEL, "Messages", NotificationManager.IMPORTANCE_HIGH)
        )
        // Sales texts wait quietly in the shade: no sound, no pop-up.
        it.createNotificationChannel(
            NotificationChannel(OFFERS, "Offers", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Texts that Chirl sorts into Offers"
            }
        )
    }

private const val OFFERS = "offers"

/** Offers, by the person's own choice of lane first, then by Chirl's rules. */
private fun offer(context: Context, message: SmsGateway.Received, saved: Boolean): Boolean {
    if (message.group) return false
    val chosen = app.chirl.phone.CallSettings.of(context).lanes[addressKey(message.number)]
    val lane = chosen ?: app.chirl.smart.laneOf(message.number, message.body, saved).name
    return lane == app.chirl.smart.Lane.Offers.name
}

private fun builder(context: Context, channel: String = CHANNEL) =
    Notification.Builder(context, channel)
        .setSmallIcon(app.chirl.R.drawable.ic_stat_message)
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setAutoCancel(true)

fun hideMessages(context: Context, thread: Long) {
    hideAlert(context, thread)
    hideCode(context, thread)
}

internal fun hideUnsent(context: Context, thread: Long) =
    context.getSystemService(NotificationManager::class.java).cancel("unsent-$thread", NOTIFICATION)

/** Opens one chat, also one with several people. */
private fun chatIntent(context: Context, chat: String): PendingIntent =
    PendingIntent.getActivity(
        context,
        0,
        Intent(
                Intent.ACTION_VIEW,
                Uri.Builder().scheme("chirl").authority("open").appendPath("chat").appendPath(chat).build(),
            )
            .setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

/**
 * Says that a text did not go out. A scheduled one, or a reply from an alert, has no screen that
 * could show it. [unsure] when Android never said what happened. The words stay out of the alert.
 */
internal suspend fun showUnsent(context: Context, thread: Long, chat: String, unsure: Boolean) {
    initRegion(context)
    if (OpenChat.address == addressKey(chat)) return
    val manager = alerts(context)
    if (!manager.areNotificationsEnabled()) return
    val name =
        if (groupMembers(chat) != null) "your group"
        else
            try {
                deviceRepositories(context).contacts.find(chat)?.name
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: chat
    fun note() = builder(context).setCategory(Notification.CATEGORY_ERROR)
    manager.notify(
        "unsent-$thread",
        NOTIFICATION,
        note()
            .setContentTitle(if (unsure) "Your text to $name may not have gone" else "Your text to $name didn’t go")
            .setContentText(if (unsure) "Open the chat to check it." else "Open the chat to send it again.")
            .setContentIntent(chatIntent(context, chat))
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(note().setContentTitle("A text needs you").build())
            .build(),
    )
}

private fun hideAlert(context: Context, thread: Long) =
    context.getSystemService(NotificationManager::class.java).cancel("sms-$thread", NOTIFICATION)

private suspend fun showMessage(
    context: Context,
    message: SmsGateway.Received,
    code: Code? = null,
) {
    val manager = alerts(context)
    if (!manager.areNotificationsEnabled()) return
    val person =
        try {
            deviceRepositories(context).contacts.find(message.number)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // An alert with only the number is better than none.
            null
        }
    val name = person?.name ?: message.number
    if (code != null) {
        showCode(context, message, code, name)
        return
    }
    val quiet = offer(context, message, saved = name != message.number)
    val sender = alertPerson(context, name, person)
    val style =
        Notification.MessagingStyle(android.app.Person.Builder().setName("You").build())
    val waiting = shown(context, message.thread).takeLast(8)
    waiting.forEach { style.addMessage(it.body, it.date, sender) }
    if (!message.saved) style.addMessage(message.body, System.currentTimeMillis(), sender)
    // The chat, not the sender: one person can write to you alone and in a group.
    val target = Uri.fromParts("sms-thread", "${message.thread}/${message.number}", null)
    val extras =
        Bundle().apply {
            putString("number", message.number)
            putLong("thread", message.thread)
            putInt("line", message.line)
        }
    fun broadcast(action: String, flags: Int) =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, SmsActionReceiver::class.java)
                .setAction(action)
                .setData(target)
                .putExtras(extras),
            flags or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val open = chatIntent(context, conversation(context, message))
    val note =
        builder(context, if (quiet) OFFERS else CHANNEL)
            .setStyle(style)
            .setLargeIcon(faceIcon(context, person))
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(builder(context).setContentTitle("New message").build())
    if (!message.group && canReply(message.number)) {
        // Android writes the typed reply into this intent.
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        note.addAction(
            Notification.Action.Builder(null, "Reply", broadcast(REPLY, mutable))
                .addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Message").build())
                .build()
        )
    }
    note.addAction(
        Notification.Action.Builder(null, "Mark read", broadcast(READ, PendingIntent.FLAG_IMMUTABLE)).build()
    )
    manager.notify("sms-" + message.thread, NOTIFICATION, note.build())
}
