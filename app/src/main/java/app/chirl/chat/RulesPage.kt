package app.chirl.chat

import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.look.*
import app.chirl.smart.Lane
import java.util.Locale

/** What Messages does on its own: what it clears, where it opens and what it adds to a text. */
@Composable
internal fun RulesScreen(state: AppState, change: ((Preferences) -> Preferences) -> Unit) {
    val prefs = state.prefs ?: return
    var opening by remember { mutableStateOf(false) }
    var signing by remember { mutableStateOf(false) }
    val gone = (state.trash as? Content.Ready)?.value.orEmpty().sumOf { it.count }
    PageBody(0.dp) {
        StateHead(
            if (gone == 0) "Trash is empty" else textCount(gone) + " in Trash",
            "What Chirl moves there can come back for 30 days.",
            icon = Glyph.Bin,
        )
        SectionHead("Move to Trash after")
        SegmentRow("Codes", "Copied or ended", listOf(0 to "Never", 1 to "1 day", 7 to "7 days"), prefs.codesFor) { days -> change { it.copy(codesFor = days) } }
        SegmentRow("Offers", "Sales texts", OFFER_DAYS, prefs.offersFor) { days -> change { it.copy(offersFor = days) } }
        SegmentRow("Blocked senders", "Texts from before you blocked them", OFFER_DAYS, prefs.blockedFor) { days -> change { it.copy(blockedFor = days) } }
        Footnote("People and starred texts are never moved.")
        SectionHead("Inbox")
        SettingRow(null, "Messages opens on", prefs.firstLane) { opening = true }
        SettingRow(null, "Signature", prefs.signature.ifEmpty { "Off" }) { signing = true }
        SwitchRow(null, "Swipe a conversation", if (prefs.rowSwipes) "Right to call, left to archive" else "Off. A swipe moves between tabs", prefs.rowSwipes) { on ->
            change { it.copy(rowSwipes = on) }
        }
        // Android 13 and newer keep a language for each app.
        if (Build.VERSION.SDK_INT >= 33) {
            val context = LocalContext.current
            SettingRow(null, "Language", language(context)) {
                launchExternal(context, Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
        }
    }
    if (opening)
        ChirlSheet("Messages opens on", { opening = false }) {
            LanePicks(Lane.entries.find { it.name == prefs.firstLane }) { lane ->
                change { it.copy(firstLane = lane.name) }
                opening = false
            }
        }
    if (signing) {
        var words by remember { mutableStateOf(prefs.signature) }
        ChirlSheet("Signature", { signing = false }, "Added under each text you send. It counts towards the length of the text.") {
            WordsBox("Your words", words, { words = it.replace('\n', ' ').take(60) })
            BigButton("Save", height = 60.dp) {
                change { it.copy(signature = words.trim()) }
                signing = false
            }
        }
    }
}

/** "English", or "English (India)" once the person chose a region for Chirl. */
@RequiresApi(33)
private fun language(context: Context): String {
    val chosen = context.getSystemService(LocaleManager::class.java).applicationLocales
    return if (chosen.isEmpty) "English" else chosen[0].getDisplayName(Locale.ENGLISH)
}
