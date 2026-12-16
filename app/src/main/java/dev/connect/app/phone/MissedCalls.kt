package dev.connect.app.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CallLog.Calls
import android.telecom.TelecomManager
import android.widget.Toast
import dev.connect.app.Access
import dev.connect.app.Grant
import dev.connect.app.MainActivity
import dev.connect.app.R
import dev.connect.app.addressKey
import dev.connect.app.deviceRepositories
import dev.connect.app.grants
import dev.connect.app.initRegion
import dev.connect.app.localTime
import dev.connect.app.reminders.LocalReminders
import dev.connect.app.reminders.Reminder
import dev.connect.app.reminders.ReminderKind
import dev.connect.app.sms.background
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CHANNEL = "missed_calls"
private const val QUIET = "silenced_calls"
private const val NOTIFICATION = 724
private const val REMIND = "dev.connect.app.MISSED_REMIND"
private const val SEEN = "dev.connect.app.MISSED_SEEN"

internal data class MissedCall(val row: Long, val number: String, val time: Long)

/** One alert for each caller. Callers that hide their number share one. */
internal fun missedAlerts(calls: List<MissedCall>, key: (String) -> String) =
    calls.sortedByDescending { it.time }.groupBy { if (it.number.isBlank()) "" else key(it.number) }

/**
 * Android hands missed calls to the default phone app. In the call history, "new" means the alert
 * has not been handled, and "read" means the person has looked at the call.
 */
class MissedCalls(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    private fun waiting(): List<MissedCall> =
        context.contentResolver
            .query(
                Calls.CONTENT_URI,
                arrayOf(Calls._ID, Calls.NUMBER, Calls.DATE, Calls.NUMBER_PRESENTATION),
                "${Calls.TYPE}=${Calls.MISSED_TYPE} AND ${Calls.NEW}=1",
                null,
                Calls.DATE + " DESC",
            )
            ?.use {
                buildList {
                    while (it.moveToNext() && size < 100) {
                        val shown = it.getInt(3) == Calls.PRESENTATION_ALLOWED
                        add(
                            MissedCall(
                                it.getLong(0),
                                if (shown) it.getString(1).orEmpty() else "",
                                it.getLong(2),
                            )
                        )
                    }
                }
            }
            .orEmpty()

    suspend fun show() =
        withContext(Dispatchers.IO) {
            if (context.grants()[Access.Phone] != Grant.Ready) return@withContext
            initRegion(context)
            val groups = missedAlerts(waiting(), ::addressKey)
            val tags = groups.keys.map(::tag).toSet()
            manager.activeNotifications
                .filter { it.id == NOTIFICATION && it.tag !in tags }
                .forEach { manager.cancel(it.tag, NOTIFICATION) }
            if (!manager.areNotificationsEnabled()) return@withContext
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Missed calls", NotificationManager.IMPORTANCE_HIGH)
            )
            manager.createNotificationChannel(
                NotificationChannel(QUIET, "Silenced calls", NotificationManager.IMPORTANCE_LOW)
            )
            val silenced =
                try {
                    SilencedCalls(context).load()
                } catch (_: java.io.IOException) {
                    emptyList()
                }
            groups.forEach { (key, calls) ->
                // A call that was kept quiet must not make a sound afterwards either.
                val quiet =
                    silenced.any {
                        addressKey(it.number) == key && it.time - calls.first().time in -5_000..60_000
                    }
                post(calls, quiet)
            }
        }

    private fun tag(key: String) = "missed-$key"

    private suspend fun post(calls: List<MissedCall>, quiet: Boolean) {
        val last = calls.first()
        val person =
            if (last.number.isBlank()) null
            else
                try {
                    deviceRepositories(context).contacts.find(last.number)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // An alert with only the number is better than none.
                    null
                }
        val name = person?.name ?: last.number.ifBlank { "Private caller" }
        val title = if (calls.size == 1) "Missed call" else "${calls.size} missed calls"
        fun builder() =
            Notification.Builder(context, if (quiet) QUIET else CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_missed)
                .setColor(context.getColor(R.color.ic_launcher_background))
                .setCategory(Notification.CATEGORY_MISSED_CALL)
        val key = if (last.number.isBlank()) "" else addressKey(last.number)
        val note =
            builder()
                .setContentTitle(name)
                .setContentText(title)
                .setWhen(last.time)
                .setShowWhen(true)
                .setNumber(calls.size)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(builder().setContentTitle(title).build())
                .setContentIntent(screen(Intent(Intent.ACTION_VIEW, Uri.parse("connect://open/calls"))))
                .setDeleteIntent(broadcast(SEEN, key, last.number))
        if (last.number.isNotBlank()) {
            note.addAction(action("Call back", DialActivity.pending(context, last.number)))
            note.addAction(
                action(
                    "Message",
                    screen(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", last.number, null))),
                )
            )
            note.addAction(action("Remind me", broadcast(REMIND, key, last.number)))
        }
        manager.notify(tag(key), NOTIFICATION, note.build())
    }

    private fun action(label: String, intent: PendingIntent) =
        Notification.Action.Builder(null, label, intent).build()

    private fun screen(intent: Intent) =
        PendingIntent.getActivity(
            context,
            0,
            intent
                .setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun broadcast(action: String, key: String, number: String) =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, MissedCallReceiver::class.java)
                .setAction(action)
                .setData(Uri.fromParts("missed", key, null))
                .putExtra("number", number),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Ends the alert for one caller. The call stays in the history and the notification centre. */
    suspend fun handled(number: String) =
        withContext(Dispatchers.IO) {
            initRegion(context)
            val key = if (number.isBlank()) "" else addressKey(number)
            manager.cancel(tag(key), NOTIFICATION)
            missedAlerts(waiting(), ::addressKey)[key]?.let { update(it, read = false) }
        }

    /** The person has looked at their calls. */
    @android.annotation.SuppressLint("MissingPermission")
    suspend fun seen() =
        withContext(Dispatchers.IO) {
            manager.activeNotifications
                .filter { it.id == NOTIFICATION }
                .forEach { manager.cancel(it.tag, NOTIFICATION) }
            if (context.grants()[Access.Phone] != Grant.Ready) return@withContext
            try {
                context.contentResolver.update(
                    Calls.CONTENT_URI,
                    ContentValues().apply {
                        put(Calls.NEW, 0)
                        put(Calls.IS_READ, 1)
                    },
                    "${Calls.TYPE}=${Calls.MISSED_TYPE} AND (${Calls.NEW}=1 OR ${Calls.IS_READ} IS NOT 1)",
                    null,
                )
                context.getSystemService(TelecomManager::class.java).cancelMissedCallsNotification()
            } catch (_: SecurityException) {
                // Only the default phone app may do this.
            }
            Unit
        }

    private fun update(calls: List<MissedCall>, read: Boolean) =
        try {
            context.contentResolver.update(
                Calls.CONTENT_URI,
                ContentValues().apply {
                    put(Calls.NEW, 0)
                    if (read) put(Calls.IS_READ, 1)
                },
                Calls._ID + " IN (" + calls.joinToString(",") { it.row.toString() } + ")",
                null,
            )
        } catch (_: SecurityException) {
            0
        }

    suspend fun remind(number: String): Long {
        initRegion(context)
        val person = deviceRepositories(context).contacts.find(number)
        val due = System.currentTimeMillis() + 3_600_000
        LocalReminders(context)
            .put(
                Reminder(
                    UUID.randomUUID().toString(),
                    "Call " + (person?.name ?: number) + " back",
                    due,
                    personId = person?.id.orEmpty(),
                    number = number,
                    kind = ReminderKind.Call,
                )
            )
        handled(number)
        return due
    }
}

class MissedCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val number = intent.getStringExtra("number").orEmpty()
        when (intent.action) {
            TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION ->
                background { MissedCalls(context).show() }
            SEEN -> background { MissedCalls(context).handled(number) }
            REMIND ->
                background {
                    val due = MissedCalls(context).remind(number)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                                context,
                                "Chirl will remind you at " + localTime(due),
                                Toast.LENGTH_LONG,
                            )
                            .show()
                    }
                }
        }
    }
}
