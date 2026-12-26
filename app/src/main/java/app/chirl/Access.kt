package app.chirl

import app.chirl.look.*
import android.os.SystemClock
import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.chirl.reminders.canScheduleExactly

enum class Access(val title: String, val why: String, val role: String? = null) {
    Phone("Phone", "Use Chirl to answer calls and see call history.", RoleManager.ROLE_DIALER),
    Sms("SMS", "Use Chirl to send and receive text messages.", RoleManager.ROLE_SMS),
    Contacts("Contacts", "Find people already saved on this device."),
    Notifications("Notifications", "Show alerts for calls, messages and reminders."),
    Alarms("Alarms", "Bring reminders on the minute."),
}

enum class Grant {
    Ready,
    Ask,
    Settings,
    Unavailable,
    NeedsHandler,
}

// Register role candidates only alongside the working dialer and SMS services.
// A stub default handler would take calls or texts away from the user's existing app.
data class Handlers(val phone: Boolean = true, val sms: Boolean = true)

fun roleState(available: Boolean, implemented: Boolean, held: Boolean) =
    when {
        !available -> Grant.Unavailable
        !implemented -> Grant.NeedsHandler
        held -> Grant.Ready
        else -> Grant.Ask
    }

fun Access.permission(): String? =
    when (this) {
        Access.Contacts -> Manifest.permission.READ_CONTACTS
        Access.Notifications ->
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.POST_NOTIFICATIONS else null
        else -> null
    }

/** Permissions asked together for [this]. Contacts requests read and write in one dialog. */
private fun Access.requestPermissions(): Array<String> =
    when (this) {
        Access.Contacts -> arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        Access.Notifications ->
            if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        else -> emptyArray()
    }

/** Whether Chirl may save contacts to Android's shared Contacts Provider. */
fun Context.canWriteContacts(): Boolean =
    checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED

/**
 * Being the default app normally brings these along, but each can still be switched off in Android
 * settings. Connect then stays the default app and can't read or receive anything.
 */
private fun Access.rolePermissions(): List<String> =
    when (this) {
        Access.Phone ->
            listOf(
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_CALL_LOG,
            )
        Access.Sms ->
            listOf(
                Manifest.permission.READ_SMS,
                Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_SMS,
                Manifest.permission.RECEIVE_MMS,
                Manifest.permission.RECEIVE_WAP_PUSH,
            )
        else -> emptyList()
    }

fun Context.missingPermissions(access: Access): List<String> =
    access.rolePermissions().filter {
        checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
    }

fun Context.grants(handlers: Handlers = Handlers()): Map<Access, Grant> {
    val roles = getSystemService(RoleManager::class.java)
    val notifications = getSystemService(NotificationManager::class.java)
    return Access.entries.associateWith { item ->
        val perm = item.permission()
        when {
            item.role != null ->
                if (
                    roles?.isRoleHeld(item.role) == true && missingPermissions(item).isNotEmpty()
                )
                    Grant.Ask
                else
                    roleState(
                        roles?.isRoleAvailable(item.role) == true,
                        if (item == Access.Phone) handlers.phone else handlers.sms,
                        roles?.isRoleHeld(item.role) == true,
                    )
            perm != null && checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED ->
                Grant.Ask
            // Android has a page of its own for this one, and no question to ask.
            item == Access.Alarms -> if (canScheduleExactly()) Grant.Ready else Grant.Settings
            item == Access.Notifications && !notifications.areNotificationsEnabled() ->
                Grant.Settings
            else -> Grant.Ready
        }
    }
}

@Composable
fun accessRequester(refresh: () -> Unit): (Access) -> Unit {
    val context = LocalContext.current
    // Android answers at once, showing nothing, after "Don't ask again". Then only its settings help.
    val asked = remember { Asked() }
    val external =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val role = asked.role
            asked.role = null
            if (role != null && asked.unseen() && !context.getSystemService(RoleManager::class.java).isRoleHeld(role))
                context.openSettings(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            refresh()
        }
    var denied by remember { mutableStateOf(emptySet<Access>()) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            result ->
            val wanted = Access.entries.filter { it.permission() in result.keys }
            denied =
                denied +
                    Access.entries.filter { item ->
                        context.missingPermissions(item).any { it in result.keys }
                    }
            denied = (denied - wanted.toSet()) + wanted.filter { result[it.permission()] == false }
            if (asked.unseen() && result.values.any { !it }) context.openSettings(context.appSettings())
            refresh()
        }
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose {}
    }
    return { item ->
        val grant = context.grants()[item]
        val role = item.role
        val perm = item.permission()
        when {
            grant == Grant.Ready || grant == Grant.Unavailable || grant == Grant.NeedsHandler ->
                Unit
            item == Access.Alarms ->
                if (Build.VERSION.SDK_INT >= 31)
                    launchExternal(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, ("package:" + context.packageName).toUri()))
            grant == Grant.Settings || item in denied ->
                external.launch(context.appSettings())
            role != null &&
                context.getSystemService(RoleManager::class.java).isRoleHeld(role) -> {
                asked.now()
                permission.launch(context.missingPermissions(item).toTypedArray())
            }
            role != null -> {
                asked.now(role)
                external.launch(
                    context.getSystemService(RoleManager::class.java).createRequestRoleIntent(role)
                )
            }
            perm != null -> {
                asked.now()
                permission.launch(item.requestPermissions())
            }
        }
    }
}

/** When Android was last asked for something, and for which role. */
private class Asked {
    var role: String? = null
    private var at = 0L

    fun now(role: String? = null) {
        this.role = role
        at = SystemClock.elapsedRealtime()
    }

    /** Nobody can read and answer a question this fast, so there was none. */
    fun unseen() = SystemClock.elapsedRealtime() - at < 400
}

private fun Context.appSettings() =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, ("package:$packageName").toUri())

private fun Context.openSettings(intent: Intent) {
    runCatching { startActivity(intent) }
}
