package app.chirl.chat

import app.chirl.look.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.sms.TRASH_DAYS
import app.chirl.sms.TrashEntry

/** What the person wrote, without labels such as "Photo". */
internal val Interaction.written
    get() = if (download != null) "" else caption ?: label

internal fun copyText(context: Context, text: String) {
    context
        .getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Message", text))
    // Android 13 and later show their own confirmation.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

/** What is chosen on a screen. It stays open with nothing chosen, until it is closed. */
@Stable
internal class Selection(active: Boolean = false, ids: Set<String> = emptySet()) {
    var active by mutableStateOf(active)
        private set

    var ids by mutableStateOf(ids)
        private set

    fun start() {
        active = true
    }

    fun toggle(id: String) {
        ids = if (id in ids) ids - id else ids + id
        active = true
    }

    fun choose(all: Collection<String>) {
        ids = all.toSet()
    }

    fun close() {
        active = false
        ids = emptySet()
    }

    companion object {
        val Saver =
            listSaver<Selection, String>(
                { listOf(it.active.toString()) + it.ids },
                { Selection(it.first().toBoolean(), it.drop(1).toSet()) },
            )
    }
}

/** The bar over a list while choosing. [more] holds what is done less often. */
@Composable
internal fun SelectionTop(count: Int, total: Int, close: () -> Unit, more: List<Part> = emptyList(), all: (Boolean) -> Unit) {
    val every = total > 0 && count == total
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpringIconButton(close) { Icon(Glyph.Close, "Stop selecting") }
        Text(
            if (count == 0) "Tap to select" else "$count selected",
            Modifier.weight(1f).padding(start = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge,
        )
        TextButton({ all(!every) }, enabled = total > 0) {
            // With large text the count needs the room.
            if (cramped()) Text(if (every) "None" else "All", Modifier.semantics { contentDescription = if (every) "Select none" else "Select all" })
            else Text(if (every) "Select none" else "Select all")
        }
        if (more.isNotEmpty())
            Box {
                SpringIconButton({ open = true }) { Icon(Glyph.More, "More actions") }
                DropdownMenu(open, { open = false }) {
                    more.forEach { part ->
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
}

/** At most four, so each one has room. The others go in the bar at the top. */
@Composable
internal fun SelectionActions(actions: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
        Arrangement.spacedBy(8.dp),
        content = actions,
    )
}

/** A grey button with its word below it. */
@Composable
internal fun RowScope.SelectionAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    danger: Boolean = false,
    act: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val touches = remember { MutableInteractionSource() }
    Column(
        Modifier.weight(1f)
            .squish(touches, .94f)
            .alpha(if (enabled) 1f else .4f)
            .clickable(touches, null, enabled, role = Role.Button, onClick = act),
        Arrangement.spacedBy(7.dp),
        Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth()
                .height(56.dp)
                .clip(Corners.button(64.dp))
                .background(colors.surfaceContainer)
                .indication(touches, ripple()),
            Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(26.dp), if (danger) colors.error else colors.onSurface)
        }
        Capped { Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
    }
}

/** Holding anywhere on a message selects it, including on a photo that also opens with a tap. */
@Composable
internal fun Selectable(
    chosen: Boolean,
    selecting: Boolean,
    toggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    val current by rememberUpdatedState(toggle)
    val active by rememberUpdatedState(selecting)
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier.fillMaxWidth()
            .padding(vertical = if (selecting) 2.dp else 0.dp)
            .bleed()
            .background(
                if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = .2f)
                else Color.Transparent,
                Corners.Note,
            )
            .padding(horizontal = Bleed, vertical = if (selecting) 6.dp else 0.dp)
            .semantics(mergeDescendants = selecting) {
                if (selecting) {
                    role = Role.Checkbox
                    toggleableState = ToggleableState(chosen)
                    onClick {
                        current()
                        true
                    }
                } else
                    onLongClick("Select") {
                        current()
                        true
                    }
            }
            // Restarting when selection begins would let the same touch open the photo.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(false, PointerEventPass.Initial)
                    if (active) return@awaitEachGesture
                    val held =
                        try {
                            withTimeout(viewConfiguration.longPressTimeoutMillis) {
                                while (true) {
                                    val change =
                                        awaitPointerEvent(PointerEventPass.Final).changes
                                            .firstOrNull { it.id == down.id }
                                    val moved =
                                        change == null ||
                                            (change.position - down.position).getDistance() >
                                                viewConfiguration.touchSlop
                                    if (moved || !change!!.pressed) break
                                }
                                false
                            }
                        } catch (_: PointerEventTimeoutCancellationException) {
                            true
                        }
                    if (held) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        current()
                        // Lifting the finger must not also open the photo below it.
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                }
            }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { content() }
            // At the end, as in the inbox, so what they wrote stays where it was.
            if (selecting) CheckBox(chosen, Modifier.padding(start = 12.dp, end = 4.dp))
        }
        // Takes the taps. It has no semantics, so a screen reader still finds the text below.
        if (selecting)
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { current() } })
    }
}

@Composable
internal fun ColumnScope.TrashList(state: AppState, model: ConnectModel) {
    var erasing by remember { mutableStateOf<List<TrashEntry>?>(null) }
    val entries = (state.trash as? Content.Ready)?.value
    erasing?.let { list ->
        val count = list.sumOf { it.count }
        AlertDialog(
            onDismissRequest = { erasing = null },
            title = { Text(if (count == 1) "Delete this message forever?" else "Delete $count messages forever?") },
            text = { Text("They can’t be restored after this.") },
            confirmButton = {
                TextButton({
                    erasing = null
                    model.deleteForever(list.map { it.id })
                }) {
                    Text("Delete forever", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ erasing = null }) { Text("Cancel") } },
        )
    }
    LazyColumn(Modifier.weight(1f)) {
        item {
            Text(
                "Deleted messages stay here for $TRASH_DAYS days. Uninstalling Chirl also deletes them.",
                Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.trash == Content.Loading) item { Loading() }
        else if (entries == null) item { Failed("Couldn’t read Trash", model::retry) }
        else if (entries.isEmpty()) item { EmptyState(Art.Bin, "Trash is empty") }
        else
            items(entries, key = { it.id }) { entry ->
                TrashRow(entry, state, { erasing = listOf(entry) }) {
                    model.restoreTrash(listOf(entry.id))
                }
            }
    }
    if (!entries.isNullOrEmpty())
        TextButton({ erasing = entries }, Modifier.align(Alignment.CenterHorizontally)) {
            Text("Empty Trash", color = MaterialTheme.colorScheme.error)
        }
}

@Composable
private fun TrashRow(entry: TrashEntry, state: AppState, erase: () -> Unit, restore: () -> Unit) {
    val group = entry.members.isNotEmpty()
    val person = state.owner(entry.number)
    val days = entry.daysLeft(System.currentTimeMillis())
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Face(person, group = group)
        Column(Modifier.weight(1f)) {
            Text(
                if (group) state.names(entry.members)
                else person?.name ?: entry.number.ifBlank { "Unknown sender" },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                entry.preview,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                (if (entry.count == 1) "1 message" else "${entry.count} messages") +
                    if (days == 1) ", 1 day left" else ", $days days left",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SpringIconButton(restore) { Icon(Glyph.Unbin, "Restore") }
        SpringIconButton(erase) { Icon(Glyph.BinOff, "Delete forever") }
    }
}
