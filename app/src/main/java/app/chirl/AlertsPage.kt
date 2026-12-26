package app.chirl

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.chirl.look.*

private class AlertKind(val id: String, val title: String, val icon: ImageVector)

private val alertKinds =
    listOf(
        "Calls" to
            listOf(
                AlertKind("voice_calls", "Incoming calls", Glyph.Phone),
                AlertKind("missed_calls", "Missed calls", Glyph.Missed),
                AlertKind("silenced_calls", "Silenced calls", Glyph.PhoneOff),
            ),
        "Texts" to
            listOf(
                AlertKind("messages", "Messages", Glyph.Message),
                AlertKind("codes", "Login codes", Glyph.Key),
                AlertKind("scheduled", "Scheduled texts", Glyph.Clock),
            ),
        "Yours" to listOf(AlertKind("reminders", "Reminders", Glyph.Bell)),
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

/** Whether the lock screen hides what an alert says. Null when this phone does not tell. */
private fun wordsHidden(context: Context): Boolean? =
    runCatching { Settings.Secure.getInt(context.contentResolver, "lock_screen_allow_private_notifications") == 0 }.getOrNull()

@Composable
internal fun AlertsScreen() {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        round++
        onPauseOrDispose {}
    }
    fun open(id: String) {
        val known = context.getSystemService(NotificationManager::class.java).getNotificationChannel(id) != null
        launchExternal(
            context,
            Intent(if (known) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, id),
        )
    }
    fun openLock() {
        // The phone's own page for alerts has the lock screen choice. Not every phone lets apps open it.
        runCatching { context.startActivity(Intent("android.settings.NOTIFICATION_SETTINGS")) }
            .onFailure { launchExternal(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
    }
    PageHead(detail = "Tap one to change it in Android")
    PageBody(0.dp) {
        key(round) {
            alertKinds.forEach { (title, kinds) ->
                SectionHead(title)
                kinds.forEach { kind -> SettingRow(kind.icon, kind.title, alertState(context, kind.id)) { open(kind.id) } }
            }
            SectionHead("Lock screen")
            val hidden = remember { wordsHidden(context) }
            SettingRow(
                null,
                "Hide what texts say",
                when (hidden) {
                    true -> "On. Words wait until you unlock"
                    false -> "Off. This phone shows them while it is locked"
                    null -> "Choose it in Android"
                },
                trail = hidden?.let { { Toggle(it) } },
                click = ::openLock,
            )
        }
        Footnote("To quiet one person, open their details or hold their conversation and choose Mute.")
    }
}
