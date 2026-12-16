package dev.connect.app.sms

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast
import dev.connect.app.MainActivity
import dev.connect.app.initRegion
import dev.connect.app.smart.Code

private const val CHANNEL = "codes"
private const val CODE = 724
private const val LOCKED = 725
private const val COPY = "dev.connect.app.CODE_COPY"
private const val DELETE = "dev.connect.app.CODE_DELETE"
private const val CLOSED = "dev.connect.app.CODE_CLOSED"
private const val HALF_HOUR = 30 * 60_000L

/** Copies only the code. Android hides a sensitive clip in its preview and keyboards skip it. */
fun copyCode(context: Context, code: String) {
    val clip = ClipData.newPlainText("Code", code)
    clip.description.extras =
        PersistableBundle().apply {
            // ClipDescription.EXTRA_IS_SENSITIVE on Android 13 and later.
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    // Android 13 and later show their own confirmation.
    if (Build.VERSION.SDK_INT < 33)
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
        }
}

/** When the text says how long a code lasts, counted from when it was sent if that is plausible. */
internal fun codeExpiry(code: Code, sentAt: Long, receivedAt: Long): Long? =
    code.validFor?.let {
        (if (sentAt in receivedAt - CODE_LIFE..receivedAt) sentAt else receivedAt) + it
    }

private fun tag(thread: Long) = "code-$thread"

fun hideCode(context: Context, thread: Long) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.cancel(tag(thread), CODE)
    manager.cancel(tag(thread), LOCKED)
}

/**
 * The alert with the code is never allowed on the lock screen, even where the person lets other
 * alerts show their content there. If the phone is locked, a second alert says only "New code".
 */
internal fun showCode(context: Context, message: SmsGateway.Received, code: Code, name: String) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL, "Codes", NotificationManager.IMPORTANCE_HIGH)
    )
    if (!manager.areNotificationsEnabled()) return
    val now = System.currentTimeMillis()
    val expiry = codeExpiry(code, message.sentAt, message.date)?.takeIf { it > now }
    val life = expiry?.minus(now) ?: HALF_HOUR
    val target = Uri.fromParts("smsto", message.number, null)
    fun broadcast(action: String) =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, CodeReceiver::class.java)
                .setAction(action)
                .setData(Uri.fromParts("code", message.thread.toString(), null))
                .putExtra("code", code.value)
                .putExtra("row", message.row)
                .putExtra("date", message.date)
                .putExtra("number", message.number),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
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
    fun builder() =
        Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(life)
    fun action(label: String, key: String) =
        Notification.Action.Builder(null, label, broadcast(key))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }
            .build()
    val locked = context.getSystemService(KeyguardManager::class.java).isDeviceLocked
    val alert =
        builder()
            .setContentTitle(code.spaced)
            .setContentText(name)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setDeleteIntent(broadcast(CLOSED))
            .addAction(action("Copy code", COPY))
    if (message.row != null) alert.addAction(action("Delete", DELETE))
    if (expiry != null)
        alert.setShowWhen(true).setWhen(expiry).setUsesChronometer(true).setChronometerCountDown(true)
    manager.cancel(tag(message.thread), LOCKED)
    if (locked) {
        // Only one of the two makes a sound.
        alert.setGroup(CHANNEL).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        UnlockWatcher.start(context)
        manager.notify(
            tag(message.thread),
            LOCKED,
            builder()
                .setContentTitle("New code")
                .setContentText("Unlock to see it")
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build(),
        )
    }
    manager.notify(tag(message.thread), CODE, alert.build())
}

/** After unlocking, the real alert is visible and the stand-in has no use. */
private object UnlockWatcher : BroadcastReceiver() {
    private var watching = false

    @Synchronized
    fun start(context: Context) {
        if (watching) return
        context.applicationContext.registerReceiver(this, IntentFilter(Intent.ACTION_USER_PRESENT))
        watching = true
    }

    @Synchronized
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications
            .filter { it.id == LOCKED }
            .forEach { manager.cancel(it.tag, LOCKED) }
        context.applicationContext.unregisterReceiver(this)
        watching = false
    }
}

class CodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val thread = intent.data?.schemeSpecificPart?.toLongOrNull() ?: return
        val code = intent.getStringExtra("code") ?: return
        val number = intent.getStringExtra("number") ?: return
        val row = intent.getLongExtra("row", -1)
        val date = intent.getLongExtra("date", -1)
        if (intent.action == COPY) copyCode(context, code)
        hideCode(context, thread)
        if (row < 0) return
        background {
            initRegion(context)
            val event = codeEvent(context, row, date, number) ?: return@background
            when (intent.action) {
                COPY -> SmsGateway(context).markRead(listOf(row))
                DELETE -> Trash(context).move(listOf(event))
            }
        }
    }
}
