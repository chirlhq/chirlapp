package app.chirl

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.chirl.data.BackupPlan
import app.chirl.data.BackupPlans
import app.chirl.look.*
import app.chirl.phone.ASK
import app.chirl.phone.accounts
import app.chirl.phone.key
import app.chirl.phone.lineLabel
import app.chirl.smart.fits
import java.text.NumberFormat

/** One line in Settings. [inside] is what else can be found on its page, for the search. */
private class Entry(val icon: ImageVector, val title: String, val detail: String, val page: Page, val inside: String = "", val done: Boolean = false)

private class Group(val title: String, val rows: List<Entry>)

/** One screen for everything Chirl can be told. The promise it is built on stands first. */
@Composable
internal fun SettingsScreen(state: AppState, go: (Screen) -> Unit) {
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val field = remember { FocusRequester() }
    BackHandler(query != null) { query = null }
    PageHead(end = if (query != null) null else ({ SpringIconButton({ query = "" }) { Icon(Glyph.Search, "Search settings") } }))
    val groups = groups(state)
    val asked = query
    PageBody(0.dp) {
        if (asked == null) {
            StateHead("Nothing leaves this phone", "Chirl has no internet permission.")
            groups.forEach { group ->
                SectionHead(group.title)
                group.rows.forEach { Line(it, go) }
            }
        } else {
            LaunchedEffect(Unit) { field.requestFocus() }
            FindField(asked, "Search settings", Modifier.padding(top = 4.dp, bottom = 8.dp).focusRequester(field)) { query = it }
            val found = groups.flatMap { it.rows }.filter { fits(asked, it.title, it.detail, it.inside) }
            found.forEach { Line(it, go) }
            if (found.isEmpty()) Footnote("No setting has these words.")
        }
    }
}

@Composable
private fun Line(entry: Entry, go: (Screen) -> Unit) =
    SettingRow(entry.icon, entry.title, entry.detail, trail = if (entry.done) ({ Tick() }) else null) { go(Screen(entry.page)) }

@Composable
private fun groups(state: AppState): List<Group> {
    val prefs = state.prefs ?: Preferences()
    val context = LocalContext.current
    val lines = remember(state.grants) { accounts(context).associate { it.key to lineLabel(context, it) } }
    val off = Access.entries.filter { state.grants[it] != Grant.Ready && state.grants[it] != Grant.Unavailable }
    return listOf(
        Group(
            "Everyday",
            listOf(
                Entry(Glyph.Palette, "Look and feel", lookLine(prefs), Page.Appearance, "colour theme dark light wallpaper pure black less motion small taps haptics"),
                Entry(Glyph.Phone, "Calls", callLine(prefs.callLine, lines), Page.Calling, "SIM speed dial voicemail recordings forwarding call waiting video"),
                Entry(Glyph.Sort, "Inbox rules", rulesLine(prefs), Page.Rules, "messages texts codes offers blocked senders clear trash signature language swipe opens on"),
                Entry(Glyph.Bell, "Alerts", "Sound, pop-ups and lock screen", Page.Alerts, "notifications missed calls messages codes reminders scheduled mute"),
                Entry(Glyph.Shield, "Spam and blocking", blockedLine(state.blocked), Page.Protection, "unknown callers hidden numbers silence"),
            ),
        ),
        Group(
            "Your data",
            listOf(
                Entry(Glyph.Clock, "Reminders", "Follow-ups, birthdays and bills", Page.Reminders, "notes"),
                Entry(Glyph.People, "Contacts", "Merge, import and export", Page.ContactTools, "duplicates people"),
                Entry(Glyph.Save, "Backup", backupLine(context), Page.Backup, "restore passphrase bring back"),
                Entry(Glyph.Bin, "Trash", trashLine(state.trash), Page.Trash, "deleted texts"),
                Entry(
                    Glyph.Key,
                    "Access",
                    if (off.isEmpty()) "Everything Chirl needs is on" else off.joinToString(" and ") { it.title } + if (off.size == 1 && off[0] != Access.Alarms) " is off" else " are off",
                    Page.Setup,
                    "default apps permissions phone SMS contacts notifications alarms internet",
                    off.isEmpty(),
                ),
            ),
        ),
        Group("Home screen", listOf(Entry(Glyph.Tiles, "Widgets and tiles", "Quick dial, next reminder", Page.Widgets, "quick settings keypad"))),
        Group(
            "Help",
            listOf(
                Entry(Glyph.Smile, "What Chirl can do", "Catch up, reply, sum up", Page.Suggestions, "suggestions summaries help"),
                Entry(Glyph.Chats, "What works here", "Texts, video calls, WhatsApp", Page.Channels, "RCS MMS SMS"),
                Entry(Glyph.Lock, "Privacy", "What stays on this phone", Page.Privacy, "private storage encrypted"),
            ),
        ),
    )
}

private fun lookLine(prefs: Preferences) =
    (if (prefs.wallpaper && WALLPAPER) "Your wallpaper" else "Chirl green") +
        when (prefs.theme) {
            "Dark" -> ", always dark"
            "Light" -> ", always light"
            else -> ", follows the phone"
        }

private fun callLine(choice: String, lines: Map<String, String>) =
    when {
        lines.size < 2 -> "Speed dial, voicemail, recordings"
        choice == ASK -> "${lines.size} SIMs, asks which one to use"
        choice.isEmpty() -> "${lines.size} SIMs, Android chooses"
        else -> "${lines.size} SIMs" + (lines[choice]?.let { ", calls with $it" } ?: ", asks which one to use")
    }

private fun rulesLine(prefs: Preferences): String {
    fun days(n: Int) = if (n == 1) "1 day" else "$n days"
    return when {
        prefs.codesFor > 0 -> "Codes go after " + days(prefs.codesFor)
        prefs.offersFor > 0 -> "Offers go after " + days(prefs.offersFor)
        else -> "Every text stays"
    }
}

internal fun blockedLine(blocked: List<String>?) =
    when {
        blocked == null -> "Unknown callers and blocked numbers"
        blocked.isEmpty() -> "No numbers blocked"
        blocked.size == 1 -> "1 number blocked"
        else -> "${blocked.size} numbers blocked"
    }

private fun trashLine(trash: Content<List<app.chirl.sms.TrashEntry>>): String {
    val count = (trash as? Content.Ready)?.value.orEmpty().sumOf { it.count }
    return if (count == 0) "Empty" else textCount(count) + ", kept for 30 days"
}

internal fun textCount(count: Int) = if (count == 1) "1 text" else NumberFormat.getIntegerInstance().format(count) + " texts"

@Composable
private fun backupLine(context: Context): String {
    val plan by produceState<BackupPlan?>(null) { value = BackupPlans(context).load() }
    val known = plan ?: return ""
    return when {
        known.broken -> "The last one didn’t work"
        known.last == 0L -> "None yet"
        else -> "Last one " + dayWords(dayOf(known.last)).let { if (it[0].isUpperCase()) "on $it" else it }
    }
}

/** What Chirl keeps and where. It is true because the app cannot go online. */
@Composable
internal fun PrivacyScreen(go: (Screen) -> Unit) {
    PageBody(8.dp) {
        StateHead("Nothing leaves this phone", "No account, no contact uploads and no ads.")
        SettingRow(Glyph.Lock, "Private storage", "Chirl locks its own contacts, notes and choices with keys of this phone. Android’s backup leaves them out.")
        SettingRow(Glyph.People, "Contacts of the phone", "Chirl only reads them while you allow it, and makes no copy") { go(Screen(Page.Setup)) }
        SettingRow(Glyph.Save, "Backup", "One locked file, only if you want it") { go(Screen(Page.Backup)) }
    }
}

/** Every choice shows at once on the card above it, in the colours of the moment. */
@Composable
internal fun AppearanceScreen(prefs: Preferences, change: ((Preferences) -> Preferences) -> Unit) {
    PageBody(0.dp) {
        Preview()
        if (WALLPAPER) {
            SectionHead("Colour")
            val tiles: @Composable (Modifier) -> Unit = { place ->
                ColourTile("Your wallpaper", "Changes with it", sampleOf(true), prefs.wallpaper, place) { change { it.copy(wallpaper = true) } }
                ColourTile("Chirl green", "Always the same", sampleOf(false), !prefs.wallpaper, place) { change { it.copy(wallpaper = false) } }
            }
            if (cramped()) Column(Modifier.selectableGroup(), Arrangement.spacedBy(6.dp)) { tiles(Modifier.fillMaxWidth()) }
            else Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(6.dp)) { tiles(Modifier.weight(1f)) }
        }
        SectionHead("Light or dark")
        Segments(listOf("System" to "Same as phone", "Light" to "Light", "Dark" to "Dark"), prefs.theme, height = 52.dp) { theme -> change { it.copy(theme = theme) } }
        Spacer(Modifier.height(10.dp))
        SwitchRow(null, "Pure black", "In the dark, for OLED screens", prefs.black) { on -> change { it.copy(black = on) } }
        SwitchRow(null, "Less motion", "Screens change without bouncing", prefs.reducedMotion) { on -> change { it.copy(reducedMotion = on) } }
        SwitchRow(null, "Small taps", "You feel it when something lands", prefs.haptics) { on -> change { it.copy(haptics = on) } }
        Footnote("Text size and contrast follow your Android settings.")
    }
}

/** A made-up person and two texts, never someone from the phone. */
@Composable
private fun Preview() {
    val person = remember { Person("", "Priya Nair", "415 555 0123", hue = 1) }
    Surface(
        Modifier.fillMaxWidth().padding(top = 4.dp).semantics(mergeDescendants = true) { contentDescription = "Preview" },
        shape = Corners.Dialog,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp).silent(), Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Face(person, 44.dp)
                Text(person.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Bird(Modifier.size(28.dp))
            }
            Said(false) { Text("Table for two booked", Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
            Said(true, Modifier.align(Alignment.End)) { Text("See you at 8", Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
        }
    }
}
