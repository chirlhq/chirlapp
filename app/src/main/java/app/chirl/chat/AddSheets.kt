package app.chirl.chat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.look.*
import app.chirl.reminders.ReliabilityNotice
import app.chirl.smart.laterChoices
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Everything the plus in a chat can add. What cannot be done here is not shown. */
@Composable
internal fun AddSheet(
    close: () -> Unit,
    person: Person?,
    /** False when no more photos fit. */
    room: Boolean,
    photo: () -> Unit,
    card: () -> Unit,
    later: (() -> Unit)?,
    reminder: (() -> Unit)?,
    note: (() -> Unit)?,
    emoji: () -> Unit,
) {
    val then = { act: () -> Unit ->
        {
            close()
            act()
        }
    }
    ChirlSheet("Add to your text", close) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AskRow(Glyph.Image, "Photo", "Android shows only the ones you pick", room, then(photo))
            AskRow(Glyph.Person, "Contact card", "Share someone’s name and number", room, then(card))
            later?.let { AskRow(Glyph.Clock, "Send later", "Write now, it goes out at a time you choose", tap = then(it)) }
            reminder?.let { AskRow(Glyph.Bell, "Reminder", "For you, ${person?.first ?: "they"} ${if (person == null) "don’t" else "doesn’t"} see it", tap = then(it)) }
            note?.let { AskRow(Glyph.Note, "Note", "Only you see it", tap = then(it)) }
            AskRow(Glyph.Smile, "Emoji", "When your keyboard has none", tap = then(emoji))
        }
    }
}

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

/** When the words in the box should go out. The likely moments are one tap away. */
@Composable
internal fun SendLaterSheet(
    words: String,
    state: AppState,
    go: (Screen) -> Unit,
    close: () -> Unit,
    pick: () -> Unit,
    send: (Long) -> Unit,
) {
    val choices = remember { laterChoices(LocalDateTime.now()) }
    var chosen by remember { mutableStateOf(choices.find { it.name == "Tomorrow morning" } ?: choices.first()) }
    fun moment(at: LocalDateTime) = nextDay(at.toLocalDate()).let { if (it == "Today" || it == "Tomorrow") at.format(DateTimeFormatter.ofPattern("EEEE")) else it } + ", " + at.format(CLOCK)
    ChirlSheet("Send later", close, "“" + (if (words.length > 120) words.take(117).trimEnd() + "…" else words) + "”") {
        Column {
            choices.forEach { AnswerRow(it.name, if (it.name == "Tonight") it.at.format(CLOCK) else moment(it.at), it == chosen) { chosen = it } }
            AnswerRow("Pick a time", "Any day and hour", false) {
                close()
                pick()
            }
        }
        Text(
            "Chirl sends it even if the app is closed. The phone must be on.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ReliabilityNotice(
            state,
            { target ->
                close()
                go(target)
            },
            quiet = "Chirl can’t tell you when a scheduled text needs you.",
            late = "This text may go out late",
        )
        Joined(
            listOf(
                Part("Cancel", tap = close),
                Part("Send " + moment(chosen.at), Glyph.Clock, share = 1.8f) { send(chosen.at.millis()) },
            ),
            main = 1,
        )
    }
}
