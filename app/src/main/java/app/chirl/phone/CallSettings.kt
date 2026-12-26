package app.chirl.phone

import android.content.Intent
import android.telecom.TelecomManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.look.*
import app.chirl.recording.CallRecorder
import app.chirl.recording.recorded

@Composable
fun CallSettingsScreen(
    state: AppState,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
    /** The SIMs by key, and the ones that offer video. A picture of this page brings its own. */
    lines: List<Pair<String, String>> = LocalContext.current.let { context -> remember(state.grants) { accounts(context).map { it.key to lineLabel(context, it) } } },
    video: List<String> = LocalContext.current.let { context -> remember(state.grants) { videoLines(context).map { lineLabel(context, it) } } },
) {
    val context = LocalContext.current
    val prefs = state.prefs ?: return
    PageBody(0.dp) {
        if (lines.size > 1) {
            SectionHead("SIM for calls")
            val choices = listOf(ASK to "Always ask") + lines + ("" to "Automatic")
            ChipBar(Modifier.selectableGroup(), chosen = choices.indexOfFirst { it.first == prefs.callLine }.coerceAtLeast(0)) {
                choices.forEach { (key, label) -> PickChip(label, prefs.callLine == key, inset = 9.dp) { change { it.copy(callLine = key) } } }
            }
            Footnote((if (prefs.callLine.isEmpty()) "Automatic leaves it to Android. " else "") + "You can pick another SIM for one person in their details.", Modifier.padding(bottom = 10.dp))
        }
        SectionHead("Quicker")
        SettingRow(
            Glyph.Keys,
            "Speed dial",
            when (prefs.speedDial.size) {
                0 -> "Hold a key to call someone"
                1 -> "1 key set"
                else -> "${prefs.speedDial.size} keys set"
            },
        ) {
            go(Screen(Page.SpeedDial))
        }
        SettingRow(Glyph.Voicemail, "Voicemail", "Or hold 1 on the keypad") { callVoicemail(context) }
        SectionHead("Kept and blocked")
        SettingRow(
            Glyph.Record,
            "Recordings",
            when (val count = state.recorded.size) {
                0 -> if (CallRecorder.supported(context)) "None yet" else "Keep audio files with a person"
                1 -> "1 call"
                else -> "$count calls"
            },
        ) {
            go(Screen(Page.Recordings))
        }
        SettingRow(Glyph.Shield, "Spam and blocking", blockedLine(state.blocked)) { go(Screen(Page.Protection)) }
        SectionHead("From your carrier")
        SettingRow(Glyph.Forward, "Forwarding and call waiting", "Opens your phone’s own settings") {
            launchExternal(context, Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS))
        }
        SettingRow(
            Glyph.Video,
            "Video calls",
            if (video.isEmpty()) "Your SIM doesn’t offer them" else "Available with " + video.distinct().joinToString(" and "),
            trail = if (video.isEmpty()) null else ({ Tick() }),
        )
    }
}

/** The keys as they lie on the keypad. The first one is always voicemail. */
@Composable
fun SpeedDialScreen(state: AppState, change: ((Preferences) -> Preferences) -> Unit) {
    val prefs = state.prefs ?: return
    var asked by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    fun who(digit: String) = prefs.speedDial[digit]?.let { n -> state.contacts.find { p -> p.numbers.any { matchNumber(it, n) } } }
    PageHead(detail = "Hold a key on the keypad to call")
    PageBody(0.dp) {
        val columns = if (cramped()) 2 else 3
        Column(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp)) {
            ('1'..'9').map(Char::toString).chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { digit -> Key(digit, prefs.speedDial[digit], who(digit), Modifier.weight(1f)) { if (prefs.speedDial[digit] == null) picking = digit else asked = digit } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Footnote("Tap a key to choose someone. Key 1 always calls voicemail.")
    }
    asked?.let { digit ->
        val number = prefs.speedDial[digit].orEmpty()
        ChirlSheet("Key $digit", { asked = null }, listOfNotNull(who(digit)?.name, displayNumber(number)).joinToString(", ")) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                QuickRow("Choose someone else", Glyph.Person) {
                    asked = null
                    picking = digit
                }
                QuickRow("Clear this key", Glyph.Close) {
                    asked = null
                    change { it.copy(speedDial = it.speedDial - digit) }
                }
            }
        }
    }
    picking?.let { digit ->
        PersonPicker(state, "Key $digit", { picking = null }) { _, number ->
            change { it.copy(speedDial = it.speedDial + (digit to number)) }
            picking = null
        }
    }
}

@Composable
private fun Key(digit: String, number: String?, person: Person?, modifier: Modifier, tap: () -> Unit) {
    if (digit == "1") {
        KeyTile(digit, "Voicemail", "Key 1, voicemail", modifier, { PlainLead(Glyph.Voicemail) }, null)
        return
    }
    val name = person?.name ?: number?.let { displayNumber(it) }
    KeyTile(
        digit,
        person?.name?.substringBefore(' ') ?: name,
        "Key $digit, " + (name ?: "not set"),
        modifier,
        {
            if (number != null) Face(person ?: Person("unknown", number, number), 44.dp)
            else Icon(Glyph.Plus, null, Modifier.size(22.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        },
        tap,
    )
}
