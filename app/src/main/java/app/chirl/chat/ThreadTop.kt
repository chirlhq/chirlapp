package app.chirl.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.look.*
import app.chirl.reminders.editReminder
import app.chirl.reminders.pendingReminders
import app.chirl.smart.isService

/** The ground of a chat's top. It runs up behind the clock. */
@Composable
internal fun ThreadGround(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Beside the list the ground around the page has the paler grey already.
    Surface(Modifier.fillMaxWidth(), shape = Corners.Head, color = if (LocalPanes.current) colors.surfaceContainer else colors.surfaceContainerLow) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp), content = content)
    }
}

/** "Talked Sunday, 28 min": the last real talk says more than the last text, which shows below anyway. */
internal fun lastLine(story: List<Interaction>): String? {
    val talk = story.firstOrNull { it.id.startsWith("call-") && talkSeconds(it.label) != null }
    val seconds = talk?.let { talkSeconds(it.label) } ?: return story.firstOrNull { !it.id.startsWith("note-") }?.let { lastWords(it) }
    return lastWords(talk) + ", " + if (seconds >= 60) "${(seconds + 30) / 60} min" else "$seconds sec"
}

/** Who you are writing with, the way to call them, and what comes next with them. */
@Composable
internal fun ThreadTop(
    number: String,
    person: Person?,
    members: List<String>,
    title: String,
    line: String,
    state: AppState,
    go: (Screen) -> Unit,
    back: () -> Unit,
    /** Opens who this is. */
    open: () -> Unit,
    /** Null when nobody can answer, or should be called. */
    call: (() -> Unit)?,
    menu: List<Part>,
    /** For a group, beside the menu: its sound. */
    mute: Part? = null,
) = ThreadGround {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.heightIn(min = 64.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        SpringIconButton(back) { Icon(Glyph.Back, "Back") }
        Row(
            Modifier.weight(1f).clip(Corners.Row).clickable(onClickLabel = "Open details", onClick = open).padding(vertical = 4.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            if (members.size > 1) GroupFace(members, state) else Face(person, group = members.isNotEmpty(), number = number)
            Column(Modifier.weight(1f)) {
                val large = MaterialTheme.typography.titleLarge
                Text(
                    title,
                    maxLines = if (cramped()) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    // A whole number is worth more than large digits.
                    autoSize = TextAutoSize.StepBased(MaterialTheme.typography.titleSmall.fontSize, large.fontSize),
                    style = large,
                )
                Text(line, maxLines = if (cramped()) 3 else 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
        call?.let {
            Surface(it, Modifier.size(52.dp).semantics { contentDescription = "Call" }, shape = Corners.Tile, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                Box(contentAlignment = Alignment.Center) { Icon(Glyph.Phone, null, Modifier.size(24.dp)) }
            }
        }
        mute?.let { SpringIconButton(it.tap) { Icon(it.icon!!, it.label) } }
        if (menu.isNotEmpty()) PartMenu(menu)
    }
    val next = remember(state.reminders, person, number) {
        state.pendingReminders
            .filter { if (person != null) it.personId == person.id else it.number.isNotEmpty() && addressKey(it.number) == addressKey(number) }
            .minByOrNull { it.dueAt }
    }
    if (next != null)
        Box(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp)) {
            val late = next.dueAt < System.currentTimeMillis()
            val day = dayOf(next.dueAt)
            NextStrip(
                Glyph.Bell,
                next.text,
                ", " + if (late) "due since " + (if (day == java.time.LocalDate.now()) localTime(next.dueAt) else nextInline(day)) else nextInline(day) + " " + localTime(next.dueAt),
            ) {
                go(editReminder(next))
            }
        }
}

/** What is done less often, behind three dots. */
@Composable
internal fun PartMenu(parts: List<Part>) {
    var open by remember { mutableStateOf(false) }
    Box {
        SpringIconButton({ open = true }) { Icon(Glyph.More, "More actions") }
        DropdownMenu(open, { open = false }) {
            parts.forEach { part ->
                DropdownMenuItem(
                    { Text(part.label) },
                    {
                        open = false
                        part.tap()
                    },
                    enabled = part.enabled,
                    leadingIcon = part.icon?.let { { Icon(it, null) } },
                )
            }
        }
    }
}

/** What a business is called says little about who it is, so its sender ID stands below its name. */
internal fun strangerLine(number: String, title: String) =
    if (!isService(number)) "Not in your contacts" else if (title == number) "Business sender" else number
