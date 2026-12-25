package app.chirl

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import app.chirl.look.*

@Composable
internal fun SuggestionScreen(
    state: AppState,
    go: (Screen) -> Unit,
    change: ((Preferences) -> Preferences) -> Unit,
) {
    val prefs = state.prefs ?: return
    val recent =
        state.conversations
            .firstOrNull {
                it.latest.incoming && it.latest.personId.isNotEmpty() && it.latest.members.isEmpty()
            }
            ?.latest
    // The one with the most from the last two weeks is the hardest to catch up on.
    val busiest =
        remember(state.conversations) {
            val now = System.currentTimeMillis()
            state.conversations
                .filter { it.latest.personId.isNotEmpty() && it.latest.members.isEmpty() }
                .maxByOrNull { chat ->
                    app.chirl.recording.lines(chat.messages, now).count { !it.mine }
                }
                ?.latest
        }
    val missed = state.events.count { it.missed && it.unread }
    PageColumn {
        StateHead("What Chirl can do", "Help you catch up. You choose what gets sent.", if (prefs.suggestions) Pose.Attentive else Pose.Quiet)
        Column {
            if (recent != null) {
                val name = state.directory.person(recent.personId)?.name ?: recent.number
                MenuRow(
                    Glyph.Message,
                    "Reply to " + name.substringBefore(' '),
                    "Review before sending",
                ) {
                    go(Screen(Page.Chat, recent.number))
                }
            }
            busiest?.let { chat ->
                val name = state.directory.person(chat.personId)?.name ?: chat.number
                MenuRow(
                    Glyph.Note,
                    "Sum up messages from " + name.substringBefore(' '),
                    "Made on this phone",
                ) {
                    go(Screen(Page.Summary, "chat:" + chat.number))
                }
            }
            MenuRow(
                Glyph.Missed,
                "Who called while I was away?",
                if (missed > 0) "$missed missed" else "",
            ) {
                go(Screen(Page.Search, "missed calls"))
            }
            MenuRow(Glyph.Wallet, "Show my payments", "") {
                go(Screen(Page.Finance))
            }
            MenuRow(Glyph.Bell, "Check my reminders", "") {
                go(Screen(Page.Reminders))
            }
        }
        Column {
            SwitchRow(Glyph.Bell, "Needs you", "Missed calls, bills and reminders first on Activity.", prefs.suggestions) { on ->
                change { it.copy(suggestions = on) }
            }
            SwitchRow(
                Glyph.Note,
                "Summaries",
                "Quotes the main points. Nothing leaves this phone.",
                prefs.summaries,
            ) { on ->
                change { it.copy(summaries = on) }
            }
        }
        if (!prefs.suggestions) Footnote("They still show in What’s new.")
    }
}
