package app.chirl

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

private const val WHATSAPP = "com.whatsapp"

internal fun Context.hasWhatsApp() =
    runCatching { packageManager.getPackageInfo(WHATSAPP, 0) }.isSuccess

/** Runs the action with the answer. It asks only when [permission] is first needed. */
@Composable
internal fun rememberPermission(permission: String): ((Boolean) -> Unit) -> Unit {
    val context = LocalContext.current
    var next by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            next?.invoke(it)
            next = null
        }
    return { action ->
        if (context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            action(true)
        else {
            next = action
            launcher.launch(permission)
        }
    }
}
