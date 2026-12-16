package dev.connect.app.reminders

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import dev.connect.app.Content
import dev.connect.app.Feed
import dev.connect.app.MainActivity
import dev.connect.app.content
import dev.connect.app.data.PrivateStore
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private const val CHANNEL = "reminders"
private const val NOTIFICATION = 722
private const val ALARM_EXACT = "dev.connect.app.REMINDER_EXACT"
private const val ALARM_BACKUP = "dev.connect.app.REMINDER_BACKUP"
private const val DONE = "dev.connect.app.REMINDER_DONE"
private const val SNOOZE = "dev.connect.app.REMINDER_SNOOZE"

interface RemindersRepository : Feed<Reminder> {
    /** Increases whenever saved reminders change, including from a notification action. */
    val revision: StateFlow<Int>

    suspend fun put(reminder: Reminder)

    suspend fun delete(id: String)

    /** Gives one person's reminders to another, after their contacts were merged. */
    suspend fun move(from: String, to: String)

    suspend fun complete(id: String, version: Int? = null)

    suspend fun snooze(id: String, until: Long, version: Int? = null)

    /** Delivers anything due and arms the next alarm. Safe to repeat. */
    suspend fun reconcile()
}

/**
 * The encrypted list is the only authority. An alarm carries no reminder data and only asks for a
 * reconcile, so a cancelled reminder cannot fire from an alarm that was already set.
 */
class LocalReminders(context: Context) : RemindersRepository {
    private val context = context.applicationContext
    private val store = PrivateStore(this.context)
    override val revision = changes.asStateFlow()

    private fun read(): List<Reminder> =
        store.read(KEY)?.let { json.decodeFromString<List<Reminder>>(it) }.orEmpty()

    override suspend fun load(): Content<List<Reminder>> =
        withContext(Dispatchers.IO) { read().sortedBy { it.dueAt }.content() }

    private suspend fun modify(change: (List<Reminder>) -> List<Reminder>) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val before = read()
                val now = System.currentTimeMillis()
                val zone = ZoneId.systemDefault()
                val ready = change(before).map { it.refreshed(now, zone) }
                val after =
                    ready.map { reminder ->
                        if (reminder.pending && !reminder.notified && reminder.dueAt <= now) {
                            context.showReminder(reminder)
                            reminder.copy(notified = true)
                        } else reminder
                    }
                if (after != before) {
                    store.write(KEY, json.encodeToString(after))
                    val showing = after.filter { it.pending && it.notified }.map { it.id }.toSet()
                    before.filter { it.id !in showing }.forEach { context.hideReminder(it.id) }
                    changes.update { it + 1 }
                    dev.connect.app.widget.Widgets.refresh(context)
                }
                context.armReminders(
                    after.filter { it.pending && !it.notified }.minOfOrNull { it.dueAt }
                )
            }
        }

    private suspend fun edit(id: String, version: Int?, change: (Reminder) -> Reminder) =
        modify { list ->
            list.map {
                if (it.id == id && it.pending && (version == null || version == it.version))
                    change(it).copy(version = it.version + 1)
                else it
            }
        }

    override suspend fun put(reminder: Reminder) = modify { list ->
        val version = (list.find { it.id == reminder.id }?.version ?: -1) + 1
        list.filterNot { it.id == reminder.id } + reminder.copy(version = version)
    }

    override suspend fun delete(id: String) = modify { list -> list.filterNot { it.id == id } }

    override suspend fun move(from: String, to: String) = modify { list ->
        list.map { if (it.personId == from) it.copy(personId = to) else it }
    }

    override suspend fun complete(id: String, version: Int?) =
        edit(id, version) { it.completed(System.currentTimeMillis(), ZoneId.systemDefault()) }

    override suspend fun snooze(id: String, until: Long, version: Int?) =
        edit(id, version) { it.snoozed(until) }

    override suspend fun reconcile() = modify { it }

    private companion object {
        const val KEY = "reminders.v1"
        val json = Json { ignoreUnknownKeys = true }
        // The screen and the receiver each create an instance in the same process.
        val lock = Mutex()
        val changes = MutableStateFlow(0)
    }
}

fun Context.canScheduleExactly(): Boolean =
    Build.VERSION.SDK_INT < 31 ||
        getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

private fun Context.broadcast(action: String, data: Uri? = null, version: Int = 0): PendingIntent =
    PendingIntent.getBroadcast(
        this,
        0,
        Intent(this, ReminderReceiver::class.java)
            .setAction(action)
            .setData(data)
            .putExtra("version", version),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

private fun Context.armReminders(next: Long?) {
    val alarms = getSystemService(AlarmManager::class.java)
    val exact = broadcast(ALARM_EXACT)
    val backup = broadcast(ALARM_BACKUP)
    alarms.cancel(exact)
    alarms.cancel(backup)
    if (next == null) return
    // Android drops exact alarms when their access is revoked. This one survives.
    alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, backup)
    if (!canScheduleExactly()) return
    try {
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, exact)
    } catch (_: SecurityException) {
        /* Revoked after the check. The backup alarm is already set. */
    }
}

private fun Context.showReminder(reminder: Reminder) {
    val manager = getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH)
    )
    val data = Uri.fromParts("reminder", reminder.id, null)
    val open =
        PendingIntent.getActivity(
            this,
            0,
            Intent(Intent.ACTION_VIEW, Uri.parse("connect://open/reminders"))
                .setClass(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
    fun builder() =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(dev.connect.app.R.drawable.ic_stat_bell)
            .setCategory(Notification.CATEGORY_REMINDER)
    val locked = builder().setContentTitle("Reminder").build()
    fun action(label: String, key: String) =
        Notification.Action.Builder(null, label, broadcast(key, data, reminder.version)).build()
    manager.notify(
        reminder.id,
        NOTIFICATION,
        builder()
            .setContentTitle(reminder.text)
            .setContentText(reminder.kind.label)
            .setStyle(Notification.BigTextStyle().bigText(reminder.kind.label))
            // Android can drop alerts with an old timestamp, such as after weeks switched off.
            .setWhen(maxOf(reminder.dueAt, System.currentTimeMillis() - 24 * HOUR))
            .setShowWhen(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setPublicVersion(locked)
            .setVisibility(
                // Text from a private note must never reach the lock screen.
                if (reminder.kind == ReminderKind.Note) Notification.VISIBILITY_SECRET
                else Notification.VISIBILITY_PRIVATE
            )
            .addAction(action("Done", DONE))
            .addAction(action("In 1 hour", SNOOZE))
            .build(),
    )
}

private fun Context.hideReminder(id: String) =
    getSystemService(NotificationManager::class.java).cancel(id, NOTIFICATION)

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val known =
            setOf(
                ALARM_EXACT,
                ALARM_BACKUP,
                DONE,
                SNOOZE,
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_TIME_CHANGED,
                // AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED on Android 12+
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            )
        if (action !in known) return
        val id = intent.data?.schemeSpecificPart.orEmpty()
        val version = intent.getIntExtra("version", -1)
        val result = goAsync()
        scope.launch {
            try {
                val reminders = LocalReminders(context)
                when (action) {
                    DONE -> reminders.complete(id, version)
                    SNOOZE -> reminders.snooze(id, System.currentTimeMillis() + HOUR, version)
                    else -> reminders.reconcile()
                }
            } catch (_: Exception) {
                // Encrypted storage may be unavailable. Opening Connect reconciles again.
            } finally {
                result.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
