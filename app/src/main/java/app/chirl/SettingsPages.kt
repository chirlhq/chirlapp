package app.chirl

import app.chirl.look.*
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** One screen for everything Chirl can be told. The promise it is built on stands first. */
@Composable
internal fun SettingsScreen(state: AppState, go: (Screen) -> Unit) {
    fun open(page: Page): () -> Unit = { go(Screen(page)) }
    val context = LocalContext.current
    PageBody {
        StateHead("Nothing leaves this phone", "Chirl has no Internet permission.")
        Column {
            MenuRow(Glyph.Palette, "Appearance", "Colours, theme, motion", click = open(Page.Appearance))
            MenuRow(Glyph.Phone, "Calls", "SIMs, speed dial, recordings", click = open(Page.Calling))
            MenuRow(Glyph.Message, "Messages", "Inbox rules, codes, old offers", click = open(Page.Rules))
            val blocked = state.blocked
            MenuRow(
                Glyph.Shield,
                "Spam and blocking",
                when {
                    blocked == null -> "Unknown callers and blocked numbers"
                    blocked.isEmpty() -> "No numbers blocked"
                    blocked.size == 1 -> "1 number blocked"
                    else -> "${blocked.size} numbers blocked"
                },
                click = open(Page.Protection),
            )
        }
        Column {
            MenuRow(Glyph.Bell, "Alerts", "Sound, pop-ups and lock screen", click = open(Page.Alerts))
            MenuRow(Glyph.Clock, "Reminders", "Follow-ups, birthdays and bills", click = open(Page.Reminders))
            MenuRow(Glyph.People, "Contacts", "Import, export and duplicates", click = open(Page.ContactTools))
            MenuRow(ImageVector.vectorResource(R.drawable.ic_bird), "Suggestions", "What Chirl can help with", click = open(Page.Suggestions))
        }
        Column {
            MenuRow(Glyph.Save, "Privacy and backup", backupLine(context), click = open(Page.Privacy))
            MenuRow(Glyph.Tiles, "Widgets", "Quick dial, next reminder", click = open(Page.Widgets))
            MenuRow(Glyph.Bin, "Trash", "Kept for 30 days", click = open(Page.Trash))
            MenuRow(Glyph.Chats, "Messaging support", "SMS, RCS and WhatsApp", click = open(Page.Channels))
        }
        val off = Access.entries.filter { state.grants[it] != Grant.Ready && state.grants[it] != Grant.Unavailable }
        Column {
            MenuRow(
                Glyph.Check,
                "Default apps and access",
                if (off.isEmpty()) "Everything is on" else off.joinToString(" and ") { it.title } + if (off.size == 1) " is off" else " are off",
                warm = true,
                click = open(Page.Setup),
            )
        }
    }
}

@Composable
private fun backupLine(context: Context): String {
    val plan by produceState(app.chirl.data.BackupPlan()) { value = app.chirl.data.BackupPlans(context).load() }
    val last = plan.last
    return if (plan.broken) "The last backup didn’t work" else if (last == 0L) "No backup yet" else "Last backup " + inline(dayOf(last))
}

/** Every choice shows at once on the card above it, in the colours of the moment. */
@Composable
internal fun AppearanceScreen(prefs: Preferences, change: ((Preferences) -> Preferences) -> Unit) {
    PageBody(0.dp) {
        Preview()
        if (WALLPAPER) {
            SectionHead("Colours")
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(), Arrangement.spacedBy(4.dp)) {
                Source("Wallpaper", "Your phone’s colours", Glyph.Palette, 0, prefs.wallpaper, Modifier.weight(1f)) {
                    change { it.copy(wallpaper = true) }
                }
                Source("Chirl green", "The same everywhere", ImageVector.vectorResource(R.drawable.ic_bird), 1, !prefs.wallpaper, Modifier.weight(1f)) {
                    change { it.copy(wallpaper = false) }
                }
            }
        }
        SectionHead("Theme")
        Segments(
            listOf("System" to "System", "Light" to "Light", "Dark" to "Dark"),
            prefs.theme,
            height = 56.dp,
            quiet = MaterialTheme.colorScheme.surfaceContainer,
        ) { theme ->
            change { it.copy(theme = theme) }
        }
        SectionHead("Comfort")
        Column {
            SwitchRow(null, "Pure black", "In the dark theme, for OLED screens", prefs.black) { on -> change { it.copy(black = on) } }
            SwitchRow(null, "Reduce motion", "Screens change without bouncing", prefs.reducedMotion) { on -> change { it.copy(reducedMotion = on) } }
            SwitchRow(null, "Haptics", "A small tap when something lands", prefs.haptics) { on -> change { it.copy(haptics = on) } }
        }
        Footnote("Contrast and text size follow your Android settings.")
    }
}

/** A made-up person and two texts, never someone from the phone. */
@Composable
private fun Preview() {
    val colors = MaterialTheme.colorScheme
    val person = remember { Person("", "Priya Nair", "415 555 0123", hue = 0) }
    Surface(
        Modifier.fillMaxWidth().padding(top = 4.dp).semantics(mergeDescendants = true) { contentDescription = "Preview" },
        shape = RoundedCornerShape(32.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.padding(18.dp).silent(), Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Face(person, 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(person.name, style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp))
                    Faint(person.phone, 14)
                }
                Bird(Modifier.size(38.dp))
            }
            Said(false) { Text("Table for two booked", Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
            Said(true, Modifier.align(Alignment.End)) { Text("See you at 8", Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
        }
    }
}

/** Where the colours come from. */
@Composable
private fun Source(title: String, detail: String, icon: ImageVector, place: Int, on: Boolean, modifier: Modifier, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = on,
        onClick = choose,
        modifier = modifier.fillMaxHeight(),
        shape = Corners.beside(place, 2, 22.dp),
        color = if (on) colors.primary else colors.surfaceContainer,
        contentColor = if (on) colors.onPrimary else colors.onSurface,
    ) {
        Column(Modifier.heightIn(min = 112.dp).padding(15.dp), Arrangement.SpaceBetween) {
            Icon(icon, null, Modifier.size(24.dp))
            Column(Modifier.padding(top = 12.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp))
                Text(detail, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 19.sp))
            }
        }
    }
}

/** What one kind of access is for, on the first page and in Settings. */
private data class Ask(val icon: ImageVector, val title: String, val why: String)

private fun Access.ask() =
    when (this) {
        Access.Phone -> Ask(Glyph.Phone, "Phone app", "Answer calls and see your last chat")
        Access.Sms -> Ask(Glyph.Message, "SMS app", "Send texts and sort your inbox")
        Access.Contacts -> Ask(Glyph.People, "Contacts", "Show names, not just numbers")
        Access.Notifications -> Ask(Glyph.Bell, "Notifications", "Calls, texts and reminders")
    }

/** The first page. [first] also says what Chirl is. Nothing here is required to go on. */
@Composable
fun Setup(state: AppState, request: (Access) -> Unit, first: Boolean = false, finish: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 28.dp),
        ) {
            if (first) {
                Spacer(Modifier.weight(1f))
                Singing()
                Text(
                    "One history for every person",
                    Modifier.padding(top = 26.dp),
                    style = MaterialTheme.typography.displayMedium.copy(fontSize = 50.sp, lineHeight = 50.sp, letterSpacing = (-.035).em),
                )
                Text(
                    "Calls, texts, notes and reminders, side by side. It all stays on this phone.",
                    Modifier.padding(top = 26.dp, bottom = 24.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 27.sp),
                    color = colors.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
            }
            Column {
                Access.entries.forEach { item ->
                    val grant = state.grants[item] ?: Grant.Unavailable
                    val ask = item.ask()
                    val open = grant == Grant.Ask || grant == Grant.Settings
                    ChirlRow(
                        AnnotatedString(ask.title),
                        detail =
                            AnnotatedString(
                                when (grant) {
                                    Grant.Unavailable -> "Unavailable on this device"
                                    Grant.NeedsHandler -> "Default app support isn’t available in this build."
                                    Grant.Settings -> "Turn it on in Android settings"
                                    else -> ask.why
                                }
                            ),
                        lead = { Lead(ask.icon) },
                        trail = {
                            if (grant == Grant.Ready)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Glyph.Check, null, Modifier.size(20.dp), colors.primary)
                                    Text("On", style = MaterialTheme.typography.titleSmall, color = colors.primary)
                                }
                            else if (open)
                                SpringButton({ request(item) }, Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Turn on " + ask.title }) {
                                    Text("Turn on")
                                }
                        },
                    )
                }
            }
            state.error?.let { Text(it, Modifier.padding(top = 8.dp), color = colors.error) }
            BigButton(
                "Continue",
                Modifier.padding(top = 16.dp),
                color = colors.primaryContainer,
                ink = colors.onPrimaryContainer,
                tap = finish,
            )
        }
    }
}

/** The bird in full voice. */
@Composable
private fun Singing() {
    val color = MaterialTheme.colorScheme.primary
    Row {
        Bird(Modifier.size(150.dp, 141.dp), Pose.Attentive)
        Canvas(Modifier.size(45.dp, 141.dp)) {
            // The two arcs of the board, in its units of 1.5 dp.
            val unit = 1.5.dp.toPx()
            fun wave(x: Float, y: Float, radius: Float, sweep: Float) =
                drawArc(
                    color.copy(alpha = .25f),
                    -sweep / 2,
                    sweep,
                    false,
                    Offset((x - 2 * radius) * unit, (y - radius) * unit),
                    Size(2 * radius * unit, 2 * radius * unit),
                    style = Stroke(5 * unit, cap = StrokeCap.Round),
                )
            wave(9.6f, 40f, 13f, 87f)
            wave(22f, 40f, 25f, 92f)
        }
    }
}
