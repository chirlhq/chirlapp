package app.chirl.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.look.*
import app.chirl.sms.TRASH_DAYS
import app.chirl.sms.TrashEntry

@Composable
internal fun ColumnScope.TrashList(state: AppState, model: ConnectModel) {
    var erasing by remember { mutableStateOf<List<TrashEntry>?>(null) }
    /** The entry whose choices are open. */
    var chosen by remember { mutableStateOf<TrashEntry?>(null) }
    val entries = (state.trash as? Content.Ready)?.value.orEmpty()
    val total = entries.sumOf { it.count }
    PageHead(
        detail = if (total == 0) null else (if (total == 1) "1 text" else "$total texts") + ", kept for $TRASH_DAYS days",
        end = if (entries.isEmpty()) null else ({ QuietButton("Empty", says = "Empty Trash", ink = MaterialTheme.colorScheme.error) { erasing = entries } }),
    )
    erasing?.let { list ->
        val count = list.sumOf { it.count }
        ChirlDialog(
            if (count == 1) "Delete this text forever?" else "Delete $count texts forever?",
            "Delete forever",
            danger = true,
            cancel = { erasing = null },
            text = { Text("Nobody can bring them back after this.") },
        ) {
            erasing = null
            model.deleteForever(list.map { it.id })
        }
    }
    chosen?.let { entry ->
        ChirlSheet(state.trashName(entry), { chosen = null }, entry.preview) {
            Joined(
                listOf(
                    Part("Delete forever", Glyph.BinOff, danger = true) {
                        chosen = null
                        erasing = listOf(entry)
                    },
                    Part("Restore", Glyph.Restore) {
                        chosen = null
                        model.restoreTrash(listOf(entry.id))
                    },
                ),
                main = 1,
            )
        }
    }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
        when (state.trash) {
            Content.Loading -> item { Loading() }
            Content.Retry, is Content.Denied -> item { Failed("Couldn’t read Trash", model::retry) }
            else ->
                if (entries.isEmpty()) item { EmptyState(Art.Bin, "Trash is empty", "Deleted texts wait here for $TRASH_DAYS days.") }
                else {
                    items(entries, key = { it.id }) { entry ->
                        Box(if (LocalReducedMotion.current) Modifier else Modifier.animateItem()) {
                            TrashRow(entry, state, { chosen = entry }) { model.restoreTrash(listOf(entry.id)) }
                        }
                    }
                    item { Footnote("After that they are gone for good. Uninstalling Chirl deletes them too.") }
                }
        }
    }
}

@Composable
private fun AppState.trashName(entry: TrashEntry): String =
    if (entry.members.isNotEmpty()) groupName(entry.members)
    else owner(entry.number)?.name
        ?: if (app.chirl.smart.isService(entry.number)) app.chirl.smart.friendlySender(entry.number, listOf(entry.preview))
        else senderTitle(entry.number, emptyList())

@Composable
private fun TrashRow(entry: TrashEntry, state: AppState, open: () -> Unit, restore: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val days = entry.daysLeft(System.currentTimeMillis())
    Row(
        Modifier.fillMaxWidth().bleed().clip(Corners.Row).clickable(onClickLabel = "Restore or delete", onClick = open)
            .heightIn(min = 76.dp).padding(horizontal = 4.dp + Bleed, vertical = 6.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        if (entry.members.isNotEmpty()) GroupFace(entry.members, state, 48.dp) else Face(state.owner(entry.number), 48.dp, number = entry.number)
        Column(Modifier.weight(1f)) {
            Text(state.trashName(entry), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(entry.preview, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(
                listOfNotNull(if (entry.count > 1) "${entry.count} texts" else null, if (days == 1) "1 day left" else "$days days left").joinToString(", "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        CloseDot(restore, Glyph.Restore, "Restore")
    }
}
