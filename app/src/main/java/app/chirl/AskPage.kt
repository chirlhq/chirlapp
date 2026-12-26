package app.chirl

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chirl.look.*
import app.chirl.recording.lines
import app.chirl.reminders.pendingReminders
import app.chirl.smart.remindersAhead
import app.chirl.smart.show
import app.chirl.smart.spending
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** What Chirl can help with. Each row opens a page that the phone fills by itself. */
@Composable
internal fun SuggestionScreen(state: AppState, go: (Screen) -> Unit, change: ((Preferences) -> Preferences) -> Unit) {
    val prefs = state.prefs ?: return
    fun short(event: Interaction) = (state.directory.person(event.personId)?.name ?: event.number).substringBefore(' ')
    val people = state.conversations.filter { it.latest.personId.isNotEmpty() && it.latest.members.isEmpty() }
    val recent = people.firstOrNull { it.latest.incoming }?.latest
    // The one with the most from the last two weeks is the hardest to catch up on.
    val busiest =
        remember(state.conversations) {
            val now = System.currentTimeMillis()
            people.map { it to lines(it.messages, now).count { line -> !line.mine } }.filter { it.second > 0 }.maxByOrNull { it.second }?.first?.latest
        }
    val away = remember(state.events) { state.events.filter { it.missed && it.unread }.map { it.personId.ifEmpty { it.address } }.distinct().size }
    val today = LocalDate.now()
    val spent = remember(state.money, today) { spending(state.money, today, ZoneId.systemDefault()).total }
    val ahead =
        remember(state.reminders, today) {
            val now = System.currentTimeMillis()
            val (due, later) = state.pendingReminders.partition { it.dueAt <= now }
            remindersAhead(later.map { dayOf(it.dueAt) }, due.size, today)
        }
    PageBody(0.dp) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Bird(Modifier.size(60.dp, 57.dp), Pose.Attentive)
            Text(
                "You choose what gets sent. All of it happens on this phone.",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingRow(Glyph.Missed, "Who called while I was away?", if (away == 0) "Nobody" else if (away == 1) "1 person" else "$away people") { go(Screen(Page.Search, "missed calls")) }
            recent?.let { SettingRow(Glyph.Message, "Reply to " + short(it), "You see it before it goes") { go(Screen(Page.Chat, it.number)) } }
            busiest?.let { SettingRow(Glyph.List, "Sum up messages from " + short(it), "The last two weeks") { go(Screen(Page.Summary, "chat:" + it.number)) } }
            SettingRow(
                Glyph.Card,
                "Show my payments",
                if (spent.minor == 0L) "Nothing spent this month" else spent.show() + " in " + today.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
            ) {
                go(Screen(Page.Finance))
            }
            SettingRow(Glyph.Bell, "Check my reminders", ahead) { go(Screen(Page.Reminders)) }
        }
        SectionHead("Choose")
        SwitchRow(null, "Needs you", "Missed calls, bills and reminders first on Activity", prefs.suggestions) { on -> change { it.copy(suggestions = on) } }
        SwitchRow(null, "Summaries", "Quotes the main points of calls and chats", prefs.summaries) { on -> change { it.copy(summaries = on) } }
        if (!prefs.suggestions) Footnote("Missed calls and bills still show in What’s new.")
    }
}
