package dev.connect.app.phone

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.connect.app.ConnectTheme
import dev.connect.app.Group
import dev.connect.app.MenuRow

/**
 * Places a call that was started outside the main screen, and asks for a SIM when that is needed.
 * It shows nothing else, so it only appears for a moment.
 */
class DialActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val number = intent.data?.schemeSpecificPart.orEmpty()
        val video = intent.getBooleanExtra(VIDEO, false)
        if (!intent.getBooleanExtra(CHOOSE, false)) {
            if (savedInstanceState == null) placeVoiceCall(this, number, video = video)
            finish()
            return
        }
        val gone = intent.getBooleanExtra(GONE, false)
        val prefs = CallSettings.of(this)
        setContent {
            ConnectTheme(prefs.theme, prefs.reducedMotion, prefs.haptics) {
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
                                MenuRow(Icons.Outlined.SimCard, lineLabel(this@DialActivity, line), "") {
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

        private fun intent(context: Context, number: String) =
            Intent(context, DialActivity::class.java)
                .setData(Uri.fromParts("tel", number, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)

        fun pending(context: Context, number: String): PendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                intent(context, number),
                PendingIntent.FLAG_IMMUTABLE,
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
