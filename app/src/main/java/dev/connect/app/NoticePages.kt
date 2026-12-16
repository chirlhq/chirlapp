package dev.connect.app

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PhoneMissed
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.chat.editPlanned
import dev.connect.app.chat.scheduled
import dev.connect.app.reminders.dueLabel
import dev.connect.app.reminders.editReminder
import dev.connect.app.reminders.pendingReminders
import dev.connect.app.sms.Hold
import dev.connect.app.sms.copyCode
import dev.connect.app.smart.bills
import dev.connect.app.smart.show
import java.time.LocalDate

/** A notice keeps its source. Dismissing it only clears this list and the matching alert. */
@Composable
internal fun NotificationsScreen(
    state: AppState,
    go: (Screen) -> Unit,
    retry: () -> Unit,
    dismiss: (List<Interaction>) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val prefs = state.prefs ?: return
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val open =
        remember(state.events, prefs.dismissed) {
            state.events.filter { (it.missed || it.unread) && it.id !in prefs.dismissed }
        }
    val missed =
        remember(open) {
            open.filter { it.missed }.groupBy { it.personId.ifEmpty { it.address } }.values.toList()
        }
    val texts =
        remember(open) { open.filter { !it.missed && !it.id.startsWith("call-") }.groupBy { it.address }.values.toList() }
    val money = remember(state.payments, prefs.money) { state.money.associateBy { it.id } }
    val bills = remember(money, prefs.dismissed) { state.money.bills(LocalDate.now(), prefs.dismissed) }
        .filter { it.money.due!! <= LocalDate.now().plusDays(7) }
    val due = state.pendingReminders.filter { it.dueAt <= now }
    val held = state.scheduled.filter { it.hold != Hold.None }
    val updates = texts.isNotEmpty() || bills.isNotEmpty() || due.isNotEmpty() || held.isNotEmpty()
    PageColumn {
        if (state.grants[Access.Notifications] != Grant.Ready)
            Group {
                MenuRow(
                    Icons.Outlined.NotificationsOff,
                    "Alerts are off",
                    "Calls and texts arrive without a sound or banner.",
                ) {
                    go(Screen(Page.Setup))
                }
            }
        if (state.messages == Content.Retry || state.calls == Content.Retry || state.reminders == Content.Retry)
            EmptyState(Art.Unplugged, "Couldn’t load everything") {
                SpringButton(retry) { Text("Retry") }
            }
        else if (missed.isEmpty() && !updates) EmptyState(Art.Bell, "You’re all caught up")
        if (missed.isNotEmpty()) {
            SmallTitle("Calls")
            Group {
                missed.forEach { calls ->
                    val last = calls.first()
                    Notice({ dismiss(calls) }) {
                        val person = state.contacts.find { it.id == last.personId }
                        val label = last.number.ifBlank { "Private caller" }
                        PersonLine(
                            person ?: Person("", label, last.number, hue = 3),
                            (if (calls.size > 1) "${calls.size} missed calls, last " else "Missed call ") +
                                whenLabel(last.timestamp),
                            click =
                                if (last.number.isBlank()) null else ({ go(last.destination()) }),
                        )
                    }
                }
            }
        }
        if (updates) SmallTitle("Updates")
        if (updates)
            Group {
                held.forEach { plan ->
                    MenuRow(Icons.Outlined.ErrorOutline, "Scheduled text not sent", plan.hold.why) {
                        go(editPlanned(plan))
                    }
                }
                due.forEach { reminder ->
                    MenuRow(Icons.Outlined.Alarm, reminder.text, dueLabel(context, reminder)) {
                        go(editReminder(reminder))
                    }
                }
                bills.forEach { bill ->
                    Notice({ change { it.copy(dismissed = it.dismissed + bill.id) } }, flush = true) {
                        MenuRow(
                            Icons.AutoMirrored.Outlined.ReceiptLong,
                            bill.billName() + " / " + (bill.money.amount?.show() ?: "amount unknown"),
                            "Due " + inline(bill.money.due!!),
                        ) {
                            go(Screen(Page.Transaction, bill.id))
                        }
                    }
                }
                texts.forEach { list ->
                    val last = list.first()
                    val payment = money[last.id]
                    val code = last.code
                    fun chat() = go(Screen(Page.Chat, last.number))
                    Notice({ dismiss(list) }, flush = code != null || payment != null) {
                        when {
                            code != null ->
                                MenuRow(Icons.Outlined.Password, "Login code", code.spaced + " / tap to copy") {
                                    copyCode(context, code.value)
                                }
                            payment != null ->
                                MenuRow(Icons.Outlined.AccountBalance, payment.sender, payment.title()) {
                                    go(Screen(Page.Transaction, payment.id))
                                }
                            else -> {
                                val person = state.contacts.find { it.id == last.personId }
                                PersonLine(
                                    person ?: Person("", last.number, last.number, hue = 3),
                                    last.summary,
                                    if (list.size > 1) "${list.size} new" else "",
                                    click = ::chat,
                                )
                            }
                        }
                    }
                }
            }
        val all = missed.flatten() + texts.flatten()
        if (all.size > 1)
            SpringTonalButton({ dismiss(all) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Clear all")
            }
        Group {
            MenuRow(Icons.Outlined.Notifications, "Reminders", "Follow-ups, birthdays and bills") {
                go(Screen(Page.Reminders))
            }
            MenuRow(Icons.Outlined.Tune, "Alert settings", "Sound, pop-ups and lock screen") {
                go(Screen(Page.Alerts))
            }
        }
    }
}

@Composable
private fun Notice(dismiss: () -> Unit, flush: Boolean = false, content: @Composable () -> Unit) {
    Row(
        Modifier.padding(start = if (flush) 0.dp else 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { content() }
        SpringIconButton(dismiss) {
            Icon(
                Icons.Outlined.Close,
                "Dismiss",
                Modifier.size(20.dp),
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private class AlertKind(val id: String, val title: String, val icon: ImageVector)

private val alertKinds =
    listOf(
        AlertKind("voice_calls", "Incoming calls", Icons.Outlined.Phone),
        AlertKind("missed_calls", "Missed calls", Icons.AutoMirrored.Outlined.PhoneMissed),
        AlertKind("silenced_calls", "Silenced calls", Icons.Outlined.PhoneDisabled),
        AlertKind("messages", "Messages", Icons.Outlined.ChatBubbleOutline),
        AlertKind("codes", "Login codes", Icons.Outlined.Password),
        AlertKind("reminders", "Reminders", Icons.Outlined.Notifications),
        AlertKind("scheduled", "Scheduled texts", Icons.Outlined.Schedule),
    )

/** Android owns these choices, so Chirl shows the real state and opens the right page. */
private fun alertState(context: Context, id: String): String {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (!manager.areNotificationsEnabled()) return "Off"
    return when (manager.getNotificationChannel(id)?.importance) {
        null -> "On, not used yet"
        NotificationManager.IMPORTANCE_NONE -> "Off"
        NotificationManager.IMPORTANCE_MIN,
        NotificationManager.IMPORTANCE_LOW -> "Silent"
        NotificationManager.IMPORTANCE_DEFAULT -> "Sound"
        else -> "Sound and pop-up"
    }
}

@Composable
internal fun AlertsScreen() {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        round++
        onPauseOrDispose {}
    }
    fun open(id: String?) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val known = id != null && manager.getNotificationChannel(id) != null
        launchExternal(
            context,
            Intent(
                    if (known) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
                    else Settings.ACTION_APP_NOTIFICATION_SETTINGS
                )
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, id),
        )
    }
    PageColumn {
        key(round) {
            Group {
                alertKinds.forEach { kind ->
                    MenuRow(kind.icon, kind.title, alertState(context, kind.id)) { open(kind.id) }
                }
            }
        }
        Group {
            MenuRow(
                Icons.Outlined.Lock,
                "Lock screen",
                "Codes, notes and message text stay hidden there until you unlock.",
            ) {
                open(null)
            }
        }
        Text(
            "To quiet one person, open their details or hold their conversation and choose Mute.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
