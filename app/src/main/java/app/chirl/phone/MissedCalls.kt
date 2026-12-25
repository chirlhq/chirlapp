package app.chirl.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CallLog.Calls
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.widget.Toast
import app.chirl.Access
import app.chirl.Grant
import app.chirl.MainActivity
import app.chirl.Person
import app.chirl.R
import app.chirl.addressKey
import app.chirl.deviceRepositories
import app.chirl.emblem
import app.chirl.faceIcon
import app.chirl.grants
import app.chirl.initRegion
import app.chirl.localTime
import app.chirl.reminders.LocalReminders
import app.chirl.reminders.Reminder
import app.chirl.reminders.ReminderKind
import app.chirl.smart.writtenTitle
import app.chirl.sms.background
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CHANNEL = "missed_calls"
private const val QUIET = "silenced_calls"
private const val NOTIFICATION = 724
private const val HUSHED = "app.chirl.MISSED_HUSHED"
private const val SILENT = "silenced"
private const val REMIND = "app.chirl.MISSED_REMIND"
private const val SEEN = "app.chirl.MISSED_SEEN"

internal data class MissedCall(val row: Long, val number: String, val time: Long, val line: PhoneAccountHandle? = null)

/** One alert for each caller. Callers that hide their number share one. */
internal fun missedAlerts(calls: List<MissedCall>, key: (String) -> String) =
    calls.sortedByDescending { it.time }.groupBy { if (it.number.isBlank()) "" else key(it.number) }

/** "Missed call from Mum", "Akash Mehta called twice". */
internal fun missedTitle(name: String, times: Int): String =
    when (times) {
        1 -> "Missed call from $name"
        2 -> "$name called twice"
        else -> "$name called $times times"
    }

/** "2 unknown numbers", with a caller who hides the number as one of them. */
internal fun hushedTitle(numbers: Int): String = if (numbers == 1) "1 unknown number" else "$numbers unknown numbers"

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
                arrayOf(Calls._ID, Calls.NUMBER, Calls.DATE, Calls.NUMBER_PRESENTATION, Calls.PHONE_ACCOUNT_ID, Calls.PHONE_ACCOUNT_COMPONENT_NAME),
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
                                it.getString(5)?.let(ComponentName::unflattenFromString)?.let { from -> PhoneAccountHandle(from, it.getString(4).orEmpty()) },
                            )
                        )
                    }
                }
            }
            .orEmpty()

    internal fun channels() {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Missed calls", NotificationManager.IMPORTANCE_HIGH))
        manager.createNotificationChannel(NotificationChannel(QUIET, "Silenced calls", NotificationManager.IMPORTANCE_LOW))
    }

    suspend fun show() =
        withContext(Dispatchers.IO) {
            if (context.grants()[Access.Phone] != Grant.Ready) return@withContext
            initRegion(context)
            val groups = missedAlerts(waiting(), ::addressKey)
            val tags = groups.keys.map(::tag).toSet()
            manager.activeNotifications
                .filter { it.id == NOTIFICATION && it.tag !in tags && it.tag != SILENT }
                .forEach { manager.cancel(it.tag, NOTIFICATION) }
            if (!manager.areNotificationsEnabled()) return@withContext
            channels()
            val silenced =
                try {
                    SilencedCalls(context).load()
                } catch (_: java.io.IOException) {
                    emptyList()
                }
            // A call that was kept quiet must not make a sound afterwards either.
            val (quiet, loud) =
                groups.entries.partition { (key, calls) ->
                    silenced.any { addressKey(it.number) == key && it.time - calls.first().time in -5_000..60_000 }
                }
            loud.forEach { post(it.value) }
            quiet.forEach { manager.cancel(tag(it.key), NOTIFICATION) }
            hush(quiet.flatMap { it.value })
        }

    /** One quiet line for every silenced call, because none of them is worth its own. */
    internal fun hush(calls: List<MissedCall>) {
        if (calls.isEmpty()) {
            manager.cancel(SILENT, NOTIFICATION)
            return
        }
        val numbers = calls.distinctBy { if (it.number.isBlank()) "" else addressKey(it.number) }.size
        manager.notify(
            SILENT,
            NOTIFICATION,
            Notification.Builder(context, QUIET)
                .setSmallIcon(R.drawable.ic_stat_missed)
                .setLargeIcon(emblem(context, R.drawable.ic_stat_bell_off))
                .setColor(context.getColor(R.color.ic_launcher_background))
                .setContentTitle(hushedTitle(numbers))
                .setContentText(if (calls.size == 1) "It rang silently" else "They rang silently")
                .setWhen(calls.maxOf { it.time })
                .setShowWhen(true)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(screen(Intent(Intent.ACTION_VIEW, Uri.parse("chirl://open/protection"))))
                .setDeleteIntent(broadcast(HUSHED, SILENT, "", calls.map { it.row }.toLongArray()))
                .build(),
        )
    }

    private fun tag(key: String) = "missed-$key"

    private suspend fun post(calls: List<MissedCall>) {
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
        alert(calls, person, detail(last, person))
    }

    /** What helps to decide whether to call back: their last words today, or which SIM it was. */
    private suspend fun detail(last: MissedCall, person: Person?): String? {
        val story = if (last.number.isBlank()) Story() else readStory(context, last.number, person)
        val clock = Clock(System.currentTimeMillis(), ZoneId.systemDefault())
        story.text?.takeIf { !it.mine && it.body != HIDDEN && clock.recent(it.at) }?.let { return "Texted “${it.body}” " + clock.spot(it.at) }
        story.found?.takeIf { person == null }?.let { return writtenTitle(it) }
        return last.line?.takeIf { accounts(context).size > 1 }?.let { "On " + lineLabel(context, it) }
    }

    internal fun alert(calls: List<MissedCall>, person: Person?, detail: String?) {
        val last = calls.first()
        val name = person?.name ?: if (last.number.isBlank()) "a private number" else displayNumber(context, last.number)
        val title = missedTitle(name, calls.size).replaceFirstChar(Char::uppercase)
        val hidden = if (calls.size == 1) "Missed call" else "${calls.size} missed calls"
        fun builder() =
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_missed)
                .setColor(context.getColor(R.color.ic_launcher_background))
                .setCategory(Notification.CATEGORY_MISSED_CALL)
        val key = if (last.number.isBlank()) "" else addressKey(last.number)
        val note =
            builder()
                .setContentTitle(title)
                .setContentText(detail)
                .setLargeIcon(faceIcon(context, person))
                .setWhen(last.time)
                .setShowWhen(true)
                .setNumber(calls.size)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(builder().setContentTitle(hidden).build())
                .setContentIntent(screen(Intent(Intent.ACTION_VIEW, Uri.parse("chirl://open/calls/missed"))))
                .setDeleteIntent(broadcast(SEEN, key, last.number))
        if (last.number.isNotBlank()) {
            note.addAction(action("Call back", DialActivity.pending(context, last.number, missed = true)))
            note.addAction(
                action(
                    "Message",
                    screen(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", last.number, null)).putExtra(ANSWERS, true), 1),
                )
            )
            note.addAction(action("Remind me", broadcast(REMIND, key, last.number)))
        }
        manager.notify(tag(key), NOTIFICATION, note.build())
    }

    private fun action(label: String, intent: PendingIntent) =
        Notification.Action.Builder(null, label, intent).build()

    private fun screen(intent: Intent, code: Int = 0) =
        PendingIntent.getActivity(
            context,
            code,
            intent
                .setClass(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

    private fun broadcast(action: String, key: String, number: String, rows: LongArray? = null) =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, MissedCallReceiver::class.java)
                .setAction(action)
                .setData(Uri.fromParts("missed", key, null))
                .putExtra("number", number)
                .putExtra("rows", rows),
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

    /** The person swiped the quiet line away, so these calls do not bring it back. */
    suspend fun handled(rows: LongArray) =
        withContext(Dispatchers.IO) { if (rows.isNotEmpty()) update(rows.map { MissedCall(it, "", 0) }, read = false) }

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

/** Marks an intent that answers a missed call, so its alert ends. */
internal const val ANSWERS = "answers-missed"

class MissedCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val number = intent.getStringExtra("number").orEmpty()
        when (intent.action) {
            TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION ->
                background { MissedCalls(context).show() }
            HUSHED -> background { MissedCalls(context).handled(intent.getLongArrayExtra("rows") ?: longArrayOf()) }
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
