package app.chirl.phone

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chirl.deviceRepositories
import app.chirl.addressKey
import app.chirl.look.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Places a call that was started outside the main screen, and asks for a SIM when that is needed.
 * It shows nothing else, so it only appears for a moment.
 */
class DialActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Chirl draws its own colour under the system buttons.
        window.isNavigationBarContrastEnforced = false
        val number = intent.data?.schemeSpecificPart.orEmpty()
        val video = intent.getBooleanExtra(VIDEO, false)
        if (!intent.getBooleanExtra(CHOOSE, false)) {
            if (savedInstanceState == null) {
                // Calling back answers the missed call, so its alert goes.
                if (intent.getBooleanExtra(MISSED, false)) answered(this, number)
                placeVoiceCall(this, number, video = video)
            }
            finish()
            return
        }
        val gone = intent.getBooleanExtra(GONE, false)
        val prefs = CallSettings.of(this)
        setContent {
            ConnectTheme(prefs.theme, prefs.reducedMotion, prefs.haptics, prefs.wallpaper, prefs.black) {
                val lines = remember { if (video) videoLines(this) else accounts(this) }
                val person by
                    produceState<app.chirl.Person?>(null) {
                        value =
                            try {
                                withContext(Dispatchers.IO) { deviceRepositories(applicationContext).contacts.find(number) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                // The number alone still says who is called.
                                null
                            }
                    }
                val shown = displayNumber(number)
                SimSheet(
                    if (gone) "The SIM you chose isn’t in this phone. Pick another." else listOfNotNull(person?.name, shown).joinToString(", "),
                    person?.name?.let(::shortName) ?: "this number",
                    lines.map { lineLabel(this, it) },
                    always = !video,
                    { finish() },
                ) { i, always ->
                    val line = lines[i]
                    if (always) save(this, null) { rememberLine(it, number, line.key) }
                    placeVoiceCall(this, number, line, video)
                    finish()
                }
            }
        }
    }

    companion object {
        private const val VIDEO = "video"
        private const val CHOOSE = "choose"
        private const val GONE = "gone"
        private const val MISSED = "missed"

        internal fun answered(context: Context, number: String) =
            app.chirl.model.AppGraph.of(context).background { MissedCalls(context.applicationContext).handled(number) }

        private fun intent(context: Context, number: String) =
            Intent(context, DialActivity::class.java)
                .setData(Uri.fromParts("tel", number, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

        /** [missed] is for the alert of a missed call, which this ends. */
        fun pending(context: Context, number: String, missed: Boolean = false): PendingIntent =
            PendingIntent.getActivity(
                context,
                if (missed) 1 else 0,
                intent(context, number).putExtra(MISSED, missed),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        internal fun choose(context: Context, number: String, video: Boolean, gone: Boolean) =
            context.startActivity(
                intent(context, number)
                    .putExtra(CHOOSE, true)
                    .putExtra(VIDEO, video)
                    .putExtra(GONE, gone)
            )
    }
}

/** Calls to [number] use this SIM from now on, like the choice on a person's page. */
private suspend fun rememberLine(context: Context, number: String, key: String) {
    val settings = deviceRepositories(context).settings
    app.chirl.model.settingsLock.withLock {
        val prefs = settings.preferences()
        settings.update(prefs.copy(callLines = prefs.callLines + (addressKey(number) to key)))
    }
    CallSettings.outside.update { it + 1 }
}

/** Which SIM to call with. The box starts empty, because someone who asked to be asked meant it. */
@Composable
internal fun SimSheet(who: String, short: String, sims: List<String>, always: Boolean, close: () -> Unit, call: (Int, Boolean) -> Unit) {
    var keep by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    ChirlSheet("Call with", close, who) {
        Joined(
            sims.mapIndexed { i, sim -> Part(sim, Glyph.Sim, says = "Call with $sim") { call(i, keep) } },
            quiet = colors.secondaryContainer,
            ink = colors.onSecondaryContainer,
            height = 72.dp,
        )
        if (always)
            Row(
                Modifier.fillMaxWidth().clip(Corners.Row).toggleable(keep, role = Role.Checkbox) { keep = it }
                    .heightIn(min = 52.dp).padding(horizontal = 4.dp),
                Arrangement.spacedBy(14.dp),
                Alignment.CenterVertically,
            ) {
                CheckBox(keep)
                Text("Always use it for $short", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            }
        BigButton("Cancel", color = colors.surfaceContainer, ink = colors.onSurface, tap = close)
    }
}
