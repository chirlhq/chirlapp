package dev.connect.app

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

enum class Access(val title: String, val why: String, val role: String? = null) {
    Phone("Phone", "Use Connect to answer calls and see call history.", RoleManager.ROLE_DIALER),
    Sms("SMS", "Use Connect to send and receive text messages.", RoleManager.ROLE_SMS),
    Contacts("Contacts", "Find people already saved on this device."),
    Notifications("Notifications", "Show alerts for calls, messages and reminders."),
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
data class Handlers(val phone: Boolean = true, val sms: Boolean = false)

fun Context.handlers() = Handlers(sms = resources.getBoolean(R.bool.sms_ready))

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

fun Context.linePermissions(): List<String> =
    listOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG,
        )
        .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

fun Context.grants(handlers: Handlers = handlers()): Map<Access, Grant> {
    val roles = getSystemService(RoleManager::class.java)
    val notifications = getSystemService(NotificationManager::class.java)
    return Access.entries.associateWith { item ->
        val perm = item.permission()
        when {
            item.role != null ->
                if (
                    item == Access.Phone &&
                        roles.isRoleHeld(RoleManager.ROLE_DIALER) &&
                        linePermissions().isNotEmpty()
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
            item == Access.Notifications && !notifications.areNotificationsEnabled() ->
                Grant.Settings
            else -> Grant.Ready
        }
    }
}

@Composable
fun accessRequester(refresh: () -> Unit): (Access) -> Unit {
    val context = LocalContext.current
    val external =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refresh()
        }
    var denied by remember { mutableStateOf(emptySet<Access>()) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            result ->
            val asked = Access.entries.filter { it.permission() in result.keys }
            if (
                result.keys.any { it in context.linePermissions() } && result.values.contains(false)
            )
                denied = denied + Access.Phone
            denied = (denied - asked.toSet()) + asked.filter { result[it.permission()] == false }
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
            grant == Grant.Settings || item in denied ->
                external.launch(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        ("package:" + context.packageName).toUri(),
                    )
                )
            item == Access.Phone &&
                context
                    .getSystemService(RoleManager::class.java)
                    .isRoleHeld(RoleManager.ROLE_DIALER) ->
                permission.launch(context.linePermissions().toTypedArray())
            role != null ->
                external.launch(
                    context.getSystemService(RoleManager::class.java).createRequestRoleIntent(role)
                )
            perm != null -> permission.launch(arrayOf(perm))
        }
    }
}
