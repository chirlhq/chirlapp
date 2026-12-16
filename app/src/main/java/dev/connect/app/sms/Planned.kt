package dev.connect.app.sms

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.connect.app.Content
import dev.connect.app.Feed
import dev.connect.app.MainActivity
import dev.connect.app.content
import dev.connect.app.data.PrivateStore
import dev.connect.app.deviceRepositories
import dev.connect.app.model.AppGraph
import dev.connect.app.reminders.canScheduleExactly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val ALARM_EXACT = "dev.connect.app.PLANNED_EXACT"
private const val ALARM_BACKUP = "dev.connect.app.PLANNED_BACKUP"
private const val CHANNEL = "scheduled"
private const val NOTIFICATION = 731

/** A text can go out this much after its time. Anything later waits for the person. */
const val PLANNED_GRACE = 10 * 60_000L

/** Why a scheduled text waits for the person instead of going out. */
@Serializable
enum class Hold(val why: String) {
    None(""),
    Late("Not sent. Your phone was off or busy at that time."),
    Line("Not sent. Its SIM is missing."),
    App("Not sent. Chirl isn’t your SMS app."),
    Failed("Couldn’t be saved for sending."),
    Unsure("May have been sent. Check the conversation first."),
    Restored("Restored from a backup. Review it before it can go out."),
}

@Serializable
data class Planned(
    val id: String,
    val number: String,
    val body: String,
    /** A fixed moment. It stays the same for the recipient when this phone changes time zone. */
    val at: Long,
    val line: Int,
    val hold: Hold = Hold.None,
    /** Saved before sending starts, so a text is never sent twice after a crash. */
    val sending: Boolean = false,
)

/** What to do with one text now. Null leaves it alone. */
internal fun step(plan: Planned, now: Long, smsApp: Boolean, lines: List<Int>): Hold? =
    when {
        plan.hold != Hold.None -> null
        plan.sending -> Hold.Unsure
        plan.at > now -> null
        now - plan.at > PLANNED_GRACE -> Hold.Late
        !smsApp -> Hold.App
        plan.line !in lines -> Hold.Line
        else -> Hold.None
    }

/**
 * The encrypted list is the only authority. An alarm carries nothing and only asks for a
 * reconcile, so a cancelled text cannot go out from an alarm that was already set.
 */
class PlannedTexts(context: Context) : Feed<Planned> {
    private val context = context.applicationContext
    private val store = PrivateStore(this.context)
    val revision = changes.asStateFlow()

    private fun read(): List<Planned> =
        store.read(KEY)?.let { json.decodeFromString<List<Planned>>(it) }.orEmpty()

    private fun save(list: List<Planned>) {
        if (list.isEmpty()) store.remove(KEY) else store.write(KEY, json.encodeToString(list))
        changes.update { it + 1 }
    }

    override suspend fun load(): Content<List<Planned>> =
        withContext(Dispatchers.IO) { read().sortedBy { it.at }.content() }

    suspend fun put(plan: Planned) = change { list -> list.filterNot { it.id == plan.id } + plan }

    suspend fun putAll(plans: List<Planned>) {
        val ids = plans.map { it.id }.toSet()
        change { list -> list.filterNot { it.id in ids } + plans }
    }

    suspend fun delete(id: String) = change { list -> list.filterNot { it.id == id } }

    private suspend fun change(edit: (List<Planned>) -> List<Planned>) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                save(edit(read()))
                arm()
            }
        }

    /** Sends what is due and arms the next alarm. Safe to repeat. */
    suspend fun reconcile() =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val before = read()
                if (before.isEmpty()) return@withLock
                val lines = smsLines(context).map { it.id }
                for (plan in before) {
                    val now = System.currentTimeMillis()
                    when (val next = step(plan, now, isSmsApp(context), lines)) {
                        null -> Unit
                        Hold.None -> send(plan)
                        else -> {
                            replace(plan.copy(hold = next, sending = false))
                            warn(plan, next)
                        }
                    }
                }
                arm()
            }
        }

    private fun replace(plan: Planned) =
        save(read().map { if (it.id == plan.id) plan else it })

    private suspend fun send(plan: Planned) {
        replace(plan.copy(sending = true))
        val saved =
            try {
                AppGraph.of(context).messages.send(plan.number, plan.body, emptyList(), plan.line)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        // From here the message itself shows whether it was sent.
        if (saved) save(read().filterNot { it.id == plan.id })
        else {
            replace(plan.copy(hold = Hold.Failed))
            warn(plan, Hold.Failed)
        }
    }

    private fun alarm(action: String) =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, PlannedReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun arm() {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val exact = alarm(ALARM_EXACT)
        val backup = alarm(ALARM_BACKUP)
        alarms.cancel(exact)
        alarms.cancel(backup)
        val next = read().filter { it.hold == Hold.None }.minOfOrNull { it.at } ?: return
        // Android drops exact alarms when their access is revoked. This one survives.
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, backup)
        if (!context.canScheduleExactly()) return
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, exact)
        } catch (_: SecurityException) {
            /* Revoked after the check. The other alarm is already set. */
        }
    }

    /** Never shows the text itself, because the alert can be on the lock screen. */
    private suspend fun warn(plan: Planned, hold: Hold) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Scheduled texts", NotificationManager.IMPORTANCE_HIGH)
        )
        val name =
            runCatching { deviceRepositories(context).contacts.find(plan.number)?.name }.getOrNull()
                ?: plan.number
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(Intent.ACTION_VIEW, Uri.parse("connect://open/scheduled"))
                    .setClass(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        fun builder() =
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(dev.connect.app.R.drawable.ic_stat_message)
                .setCategory(Notification.CATEGORY_ERROR)
        manager.notify(
            plan.id,
            NOTIFICATION,
            builder()
                .setContentTitle("Scheduled text to $name")
                .setContentText(hold.why)
                .setAutoCancel(true)
                .setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(builder().setContentTitle("A scheduled text needs you").build())
                .build(),
        )
    }

    private companion object {
        const val KEY = "planned.v1"
        val json = Json { ignoreUnknownKeys = true }
        // The screen and the receiver each create an instance in the same process.
        val lock = Mutex()
        val changes = MutableStateFlow(0)
    }
}

class PlannedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val known =
            setOf(
                ALARM_EXACT,
                ALARM_BACKUP,
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED,
                "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            )
        if (intent.action in known) background { PlannedTexts(context).reconcile() }
    }
}
