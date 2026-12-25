package app.chirl.phone

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.chirl.Person
import app.chirl.hasWhatsApp
import app.chirl.look.*
import app.chirl.videoHandoff

/**
 * Chooses how to make a video call. A SIM is offered only when its carrier supports it, and
 * nothing opens without a tap.
 */
@Composable
internal fun VideoSheet(person: Person, number: String, dismiss: () -> Unit) {
    val context = LocalContext.current
    val lines = remember { videoLines(context) }
    val usual =
        remember {
            val prefs = CallSettings.of(context)
            val use = chooseLine(prefs.callLine, prefs.callLines[app.chirl.addressKey(number)].orEmpty(), lines.map { it.key })
            lines.indexOfFirst { it.key == (use as? LineUse.Line)?.key }.coerceAtLeast(0)
        }
    VideoChoice(
        if (person.id.isEmpty()) displayNumber(number) else shortName(person.name),
        lines.map { lineLabel(context, it) },
        remember { context.hasWhatsApp() },
        usual,
        dismiss,
    ) { sim ->
        dismiss()
        if (sim == null) videoHandoff(context, number)
        else placeVoiceCall(context, number, lines[sim], video = true)
    }
}

/** [start] gets the place of the SIM, or null for WhatsApp. */
@Composable
internal fun VideoChoice(who: String, sims: List<String>, whatsapp: Boolean, usual: Int, close: () -> Unit, start: (Int?) -> Unit) {
    var sim by remember { mutableStateOf(usual.takeIf { sims.isNotEmpty() }) }
    val colors = MaterialTheme.colorScheme
    ChirlSheet("Video call $who", close) {
        if (sims.isEmpty() && !whatsapp) {
            Text(
                "Your SIM doesn’t offer video calls, and WhatsApp isn’t on this phone.",
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurfaceVariant,
            )
            BigButton("Close", tap = close)
            return@ChirlSheet
        }
        Column(Modifier.selectableGroup()) {
            sims.forEachIndexed { i, name ->
                AnswerRow(if ("SIM" in name) name else "$name SIM", "Your carrier may charge for it", sim == i) { sim = i }
            }
            if (whatsapp) AnswerRow("WhatsApp", "Opens WhatsApp", sim == null) { sim = null }
        }
        Text(
            if (sim != null) "With the SIM, their phone and network must support video too."
            else (if (sims.isEmpty()) "Your SIM doesn’t offer video calls. " else "") + "You start the call in WhatsApp.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
        )
        Joined(
            listOf(
                Part("Cancel", tap = close),
                Part(if (sim == null) "Open WhatsApp" else "Start video", if (sim == null) Glyph.Open else Glyph.Video, share = 1.6f) { start(sim) },
            ),
            main = 1,
            height = androidx.compose.ui.unit.Dp(56f),
        )
    }
}
