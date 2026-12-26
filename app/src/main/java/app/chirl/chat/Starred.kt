package app.chirl.chat

import app.chirl.look.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import app.chirl.art.Art
import app.chirl.art.EmptyState
import java.time.LocalDate

/**
 * Names a text by who and when. Android gives a text a new row when it comes back from Trash or
 * from a backup, so the row cannot be used.
 */
internal fun starKey(address: String, timestamp: Long) = "$address|$timestamp"

internal val Interaction.starKey
    get() = starKey(address, timestamp)

internal fun Preferences.starred(message: Interaction) = message.starKey in stars

internal fun Preferences.star(messages: List<Interaction>, on: Boolean): Preferences {
    val keys = messages.map { it.starKey }.toSet()
    return copy(stars = if (on) stars + keys else stars - keys)
}

@Composable
internal fun ColumnScope.StarredList(state: AppState, go: (Screen) -> Unit, model: ConnectModel) {
    val prefs = state.prefs ?: return
    PageHead { SpringIconButton({ go(Screen(Page.Search)) }) { Icon(Glyph.Search, "Search") } }
    val all = (state.messages as? Content.Ready)?.value.orEmpty()
    val starred = remember(all, prefs.stars) { if (prefs.stars.isEmpty()) emptyList() else all.filter(prefs::starred) }
    LazyColumn(
        Modifier.weight(1f),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        when {
            state.messages == Content.Loading -> item { Loading() }
            state.messages == Content.Retry -> item { Failed("Couldn’t read your messages", model::retry) }
            starred.isEmpty() ->
                item {
                    EmptyState(
                        Art.CardFile,
                        "Nothing starred yet",
                        "Hold a text in a conversation, then tap Star.",
                    )
                }
            else -> {
                items(starred, key = { it.id }) { message ->
                    Box(if (LocalReducedMotion.current) Modifier else Modifier.animateItem()) {
                        StarredRow(message, state, { go(Screen(Page.Chat, message.number, message.id)) }) {
                            model.change { it.star(listOf(message), false) }
                            model.notices.offer("Star removed", "Undo") {
                                model.change { it.star(listOf(message), true) }
                            }
                        }
                    }
                }
                item { Footnote("No clean-up rule ever removes a starred text.") }
            }
        }
    }
}

@Composable
internal fun StarredRow(message: Interaction, state: AppState, open: () -> Unit, remove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val group = message.members.isNotEmpty()
    val person = state.directory.person(message.personId)
    val title = if (group) state.groupName(message.members) else person?.name ?: senderTitle(message.number, listOf(message))
    Row(
        Modifier.fillMaxWidth().bleed().clip(Corners.Row).clickable(onClickLabel = "Open conversation", onClick = open)
            .padding(horizontal = 4.dp + Bleed, vertical = 14.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        if (group) GroupFace(message.members, state, 44.dp) else Face(person, 44.dp, number = message.number)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // Your own words can be starred too, so the row says whose they are.
                    if (message.incoming) title else "You to $title",
                    Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold,
                )
                When(if (dayOf(message.timestamp) == LocalDate.now()) message.time else localTime(message.timestamp, "d MMM"))
            }
            Text(message.label, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        SpringIconButton(remove) { Icon(Glyph.StarOn, "Remove star", tint = colors.primary) }
    }
}
