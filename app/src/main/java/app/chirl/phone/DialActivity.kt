package app.chirl.phone

import app.chirl.look.Glyph
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chirl.look.ConnectTheme
import app.chirl.look.Group
import app.chirl.MenuRow

/**
 * Places a call that was started outside the main screen, and asks for a SIM when that is needed.
 * It shows nothing else, so it only appears for a moment.
 */
class DialActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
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
                ModalBottomSheet({ finish() }) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                        Text(
                            "Call with",
                            Modifier.padding(horizontal = 8.dp),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            if (gone) "The SIM you chose isn’t in this phone. Pick another for this call."
                            else number,
                            Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val lines =
                            remember { if (video) videoLines(this@DialActivity) else accounts(this@DialActivity) }
                        Group {
                            lines.forEach { line ->
                                MenuRow(Glyph.Sim, lineLabel(this@DialActivity, line), "") {
                                    placeVoiceCall(this@DialActivity, number, line, video)
                                    finish()
                                }
                            }
                        }
                    }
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
