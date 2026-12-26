package app.chirl.sms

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
import app.chirl.asChirl
import app.chirl.Interaction
import app.chirl.addressKey
import app.chirl.chat.codeTitle
import app.chirl.chat.starKey
import app.chirl.emblem
import app.chirl.MainActivity
import app.chirl.initRegion
import app.chirl.model.AppGraph
import app.chirl.smart.Code
import app.chirl.smart.codePurpose
import app.chirl.smart.senderName

private const val CHANNEL = "codes"
private const val CODE = 724
private const val LOCKED = 725
private const val COPY = "app.chirl.CODE_COPY"
private const val DELETE = "app.chirl.CODE_DELETE"
private const val CLOSED = "app.chirl.CODE_CLOSED"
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

/** Copies the code of [message] and remembers that it did, so the list of codes can say so. */
fun copyCode(context: Context, message: Interaction) {
    val code = message.code ?: return
    copyCode(context, code.value)
    AppGraph.of(context).copied.mark(message.starKey, System.currentTimeMillis())
}

/** When the text says how long a code lasts, counted from when it was sent if that is plausible. */
internal fun codeExpiry(code: Code, sentAt: Long, receivedAt: Long): Long? =
    code.validFor?.let {
        (if (sentAt in receivedAt - CODE_LIFE..receivedAt) sentAt else receivedAt) + it
    }

private fun tag(thread: Long) = "code-$thread"

/**
 * What the locked screen says instead of the code: what it is for, and the one thing to check
 * before using it. Codes are how accounts get taken over, so the check is the useful part.
 */
internal fun lockedLines(who: String, purpose: String?): Pair<String, String> =
    when {
        purpose == null -> "Code from $who" to "Unlock to see it"
        purpose.startsWith("Payment ₹") ->
            "${purpose.removePrefix("Payment ")} payment code from $who" to
                "Use it only if you are paying ${purpose.removePrefix("Payment ")} right now"
        purpose == "Payment" -> "Payment code from $who" to "Use it only if you are paying right now"
        purpose == "Login" -> "Login code from $who" to "Not you logging in? Don't share it"
        purpose == "Password reset" -> "Password reset code from $who" to "Didn't ask for a reset? Someone may be trying your account"
        purpose == "Sign-up" -> "Sign-up code from $who" to "Didn't sign up? Ignore it"
        purpose == "Delivery" -> "Delivery code from $who" to "Give it only once the parcel is in your hands"
        else -> "Code from $who" to "Unlock to see it"
    }

/** The text as sent, with the code in bold wherever it appears, even written as "123-456". */
internal fun marked(body: String, code: String): CharSequence {
    val shape = Regex(code.toCharArray().joinToString("[- ]?") { Regex.escape(it.toString()) })
    return android.text.SpannableString(body).apply {
        shape.findAll(body).forEach {
            setSpan(
                android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                it.range.first,
                it.range.last + 1,
                0,
            )
        }
    }
}

fun hideCode(context: Context, thread: Long) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.cancel(tag(thread), CODE)
    manager.cancel(tag(thread), LOCKED)
}

/**
 * The alert with the code is never allowed on the lock screen, even where the person lets other
 * alerts show their content there. If the phone is locked, a second alert names only the sender,
 * and its Copy button asks for the fingerprint, face or PIN first.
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
            .asChirl(context)
            .setLargeIcon(emblem(context, app.chirl.R.drawable.ic_stat_key))
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(life)
    fun action(label: String, key: String) =
        Notification.Action.Builder(null, label, broadcast(key))
            .apply { if (Build.VERSION.SDK_INT >= 31) setAuthenticationRequired(true) }
            .build()
    // The sender as Android names it, such as JM-JIONET-S, so it matches the Messages list.
    val who = name
    // What the code is for, in the words that Codes uses.
    val title = codeTitle(message.body, message.number, name.takeIf { it != message.number })
    val purpose = codePurpose(message.body)
    val locked = context.getSystemService(KeyguardManager::class.java).isDeviceLocked
    val alert =
        builder()
            // The code is what everyone looks for, so it comes first.
            .setContentTitle(code.spaced)
            .setContentText(title)
            // Pulled down, the whole text shows, so the person can see what the code is for.
            .setStyle(Notification.BigTextStyle().setBigContentTitle(code.spaced).bigText(marked(message.body, code.value)))
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setDeleteIntent(broadcast(CLOSED))
            .addAction(action("Copy code", COPY))
    if (message.row != null) alert.addAction(action("Delete", DELETE))
    alert.expires(expiry)
    manager.cancel(tag(message.thread), LOCKED)
    if (locked) {
        // Only one of the two makes a sound.
        alert.setGroup(CHANNEL).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        UnlockWatcher.start(context)
        manager.notify(
            tag(message.thread),
            LOCKED,
            builder()
                .apply {
                    val (head, line) = lockedLines(who, purpose)
                    setContentTitle(head).setContentText(line)
                    expires(expiry)
                    setLargeIcon(emblem(context, app.chirl.R.drawable.ic_stat_lock, quiet = true))
                }
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                // Before Android 12 a button could not ask to unlock first, so there is none.
                .apply { if (Build.VERSION.SDK_INT >= 31) addAction(action("Copy code", COPY)) }
                .build(),
        )
    }
    manager.notify(tag(message.thread), CODE, alert.build())
}

/** Counts down by itself. The words "Expires in" would leave no room for what the code is for. */
private fun Notification.Builder.expires(at: Long?) {
    if (at == null) return
    setShowWhen(true).setWhen(at).setUsesChronometer(true).setChronometerCountDown(true)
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
        val copiedAt = System.currentTimeMillis()
        if (intent.action == COPY) copyCode(context, code)
        hideCode(context, thread)
        if (row < 0) return
        background {
            initRegion(context)
            val event = codeEvent(context, row, date, number) ?: return@background
            when (intent.action) {
                COPY -> {
                    // The region is set by now, so the key matches the one in Messages.
                    AppGraph.of(context).copied.mark(starKey(addressKey(number), date), copiedAt).join()
                    SmsGateway(context).markRead(listOf(row))
                }
                DELETE -> Trash(context).move(listOf(event))
            }
        }
    }
}
