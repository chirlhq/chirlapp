package dev.connect.app.sms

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
import android.provider.Telephony.Sms
import android.telephony.SubscriptionManager
import dev.connect.app.MainActivity
import dev.connect.app.addressKey
import dev.connect.app.data.PrivateStore
import dev.connect.app.deviceRepositories
import dev.connect.app.Content
import dev.connect.app.initRegion
import dev.connect.app.matchNumber
import dev.connect.app.numbers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

private const val CHANNEL = "messages"
private const val NOTIFICATION = 723
private const val REPLY = "dev.connect.app.SMS_REPLY"
private const val READ = "dev.connect.app.SMS_READ"
private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** The conversation on screen. It updates in place, so it does not also raise an alert. */
object OpenChat {
    @Volatile var address: String? = null
}

private fun BroadcastReceiver.background(work: suspend () -> Unit) {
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
            if (OpenChat.address != addressKey(received.number) || !received.saved)
                showMessage(context, received)
        }
    }
}

/** Keeps the notice of a photo message until Connect can download it. */
class MmsPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val pdu = intent.getByteArrayExtra("data") ?: return
        background {
            PrivateStore(context)
                .write(
                    "mms-notice-" + System.currentTimeMillis(),
                    java.util.Base64.getEncoder().encodeToString(pdu),
                )
            alerts(context)
                .notify(
                    NOTIFICATION + 1,
                    builder(context)
                        .setContentTitle("Photo message waiting")
                        .setContentText("Connect can’t download photo messages yet.")
                        .build(),
                )
        }
    }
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
            Intent.ACTION_BOOT_COMPLETED -> background { gateway.reconcile(restarted = true) }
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
                val choice = smsLine(context, line.takeIf { it >= 0 })
                // Without its line the reply is saved as failed, so the text is not lost.
                if (!gateway.send(number, text.orEmpty(), (choice as? LineChoice.Ready)?.id))
                    return@background
            }
            gateway.markRead(unread(context, thread).map { it.id })
            hideMessages(context, thread)
        }
    }
}

/** Lets the phone app decline a call with a text. */
class RespondService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request =
            intent?.data?.schemeSpecificPart?.let {
                composeRequest(it, intent.getStringExtra(Intent.EXTRA_TEXT))
            }
        scope.launch {
            try {
                if (request != null) {
                    val line = smsLine(this@RespondService, null) as? LineChoice.Ready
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

private data class Unread(val id: Long, val body: String, val date: Long)

private fun unread(context: Context, thread: Long): List<Unread> =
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
    }

private fun builder(context: Context) =
    Notification.Builder(context, CHANNEL)
        .setSmallIcon(android.R.drawable.sym_action_email)
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setAutoCancel(true)

fun hideMessages(context: Context, thread: Long) =
    context.getSystemService(NotificationManager::class.java).cancel("sms-$thread", NOTIFICATION)

private suspend fun showMessage(context: Context, message: SmsGateway.Received) {
    val manager = alerts(context)
    if (!manager.areNotificationsEnabled()) return
    val people = (deviceRepositories(context).contacts.load() as? Content.Ready)?.value.orEmpty()
    val name =
        people.filter { p -> p.numbers.any { matchNumber(it, message.number) } }.singleOrNull()?.name
            ?: message.number
    val sender = android.app.Person.Builder().setName(name).build()
    val style =
        Notification.MessagingStyle(android.app.Person.Builder().setName("You").build())
    val waiting = unread(context, message.thread).takeLast(8)
    waiting.forEach { style.addMessage(it.body, it.date, sender) }
    if (!message.saved) style.addMessage(message.body, System.currentTimeMillis(), sender)
    val target = Uri.fromParts("smsto", message.number, null)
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
    val open =
        PendingIntent.getActivity(
            context,
            0,
            Intent(Intent.ACTION_SENDTO, target)
                .setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
    val note =
        builder(context)
            .setStyle(style)
            .setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(builder(context).setContentTitle("New message").build())
            .addAction(
                Notification.Action.Builder(
                        null,
                        "Mark read",
                        broadcast(READ, PendingIntent.FLAG_IMMUTABLE),
                    )
                    .build()
            )
    if (canReply(message.number)) {
        // Android writes the typed reply into this intent.
        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        note.addAction(
            Notification.Action.Builder(null, "Reply", broadcast(REPLY, mutable))
                .addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Message").build())
                .build()
        )
    }
    manager.notify("sms-" + message.thread, NOTIFICATION, note.build())
}
