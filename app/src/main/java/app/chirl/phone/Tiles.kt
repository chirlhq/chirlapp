package app.chirl.phone

import kotlinx.coroutines.sync.withLock
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.chirl.MainActivity
import app.chirl.deviceRepositories
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Opens Chirl from Quick Settings, after unlocking if the phone is locked. */
private fun TileService.open(intent: Intent) {
    intent.setClass(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (Build.VERSION.SDK_INT >= 34)
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
    else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(intent)
}

class KeypadTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            // It opens something and is never on, so it stays grey.
            state = Tile.STATE_INACTIVE
            subtitle = "Open"
            updateTile()
        }
    }

    override fun onClick() = open(Intent(Intent.ACTION_DIAL))
}

/** The same switch as in Spam and blocking. Only the phone app may keep a call quiet. */
class SilenceTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun allowed() = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_DIALER)

    private fun show(on: Boolean) {
        qsTile?.apply {
            state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            subtitle = if (on) "On" else "Off"
            updateTile()
        }
    }

    override fun onStartListening() {
        scope.launch { show(allowed() && withContext(Dispatchers.IO) { CallSettings.of(this@SilenceTile).silenceUnknown }) }
    }

    override fun onClick() {
        if (!allowed()) {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("chirl://open/protection")))
            return
        }
        scope.launch {
            runCatching {
                val settings = deviceRepositories(applicationContext).settings
                val next =
                    app.chirl.model.settingsLock.withLock {
                        settings.preferences().let { it.copy(silenceUnknown = !it.silenceUnknown) }.also { settings.update(it) }
                    }
                CallSettings.outside.update { it + 1 }
                show(next.silenceUnknown)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
