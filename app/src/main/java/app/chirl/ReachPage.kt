package app.chirl

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.look.*
import app.chirl.phone.lineLabel
import app.chirl.phone.videoLines
import app.chirl.sms.smsLines

/** What this phone and its SIMs can do, and what Android keeps for others. */
@Composable
internal fun ChannelsScreen(state: AppState) {
    val context = LocalContext.current
    val lines = remember(state.grants) { smsLines(context).map { it.label } }
    val video = remember(state.grants) { videoLines(context).map { lineLabel(context, it) }.distinct() }
    val whatsApp = remember { context.hasWhatsApp() }
    PageHead(detail = if (lines.size > 1) "On this phone, with these SIMs" else "On this phone")
    PageBody(14.dp) {
        @Composable
        fun Way(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, works: Boolean) =
            SettingRow(icon, title, detail, trail = {
                Text(
                    if (works) "Works" else "No",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (works) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            })
        Way(
            Glyph.Message,
            "Texts and photos",
            when (lines.size) {
                0 -> "No SIM in this phone."
                1 -> "SMS and MMS, with ${lines[0]}."
                else -> "SMS and MMS, with " + lines.distinct().joinToString(" or ") + "."
            },
            lines.isNotEmpty(),
        )
        Way(
            Glyph.Video,
            "Video calls",
            if (video.isEmpty()) "Your SIM doesn’t offer them." else video.joinToString(" and ") + (if (video.size == 1) " offers them." else " offer them.") + " The other phone must support them too.",
            video.isNotEmpty(),
        )
        Way(Glyph.Chats, "WhatsApp", if (whatsApp) "Opens from someone’s details. The history stays in WhatsApp." else "Not installed on this phone.", whatsApp)
        Way(Glyph.Mail, "RCS", "Android doesn’t let other apps use it, so texts go as SMS or MMS.", false)
    }
}
