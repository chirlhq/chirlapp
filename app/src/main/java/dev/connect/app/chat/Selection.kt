package dev.connect.app.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.connect.app.*
import dev.connect.app.sms.TRASH_DAYS
import dev.connect.app.sms.TrashEntry

/** What the person wrote, without labels such as "Photo". */
internal val Interaction.written
    get() = if (download != null) "" else caption ?: label

internal fun toggle(list: List<String>, id: String) = if (id in list) list - id else list + id

internal fun copyText(context: Context, text: String) {
    context
        .getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Message", text))
    // Android 13 and later show their own confirmation.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}

@Composable
internal fun SelectionBar(count: Int, close: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpringIconButton(close) { Icon(Icons.Outlined.Close, "Stop selecting") }
        Text(
            "$count selected",
            Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        actions()
    }
}

@Composable
internal fun SelectedMark() {
    Box(
        Modifier.size(48.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.onPrimary)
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
            .background(
                if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = .14f)
                else Color.Transparent,
                RoundedCornerShape(16.dp),
            )
            .semantics {
                selected = chosen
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
        content()
        if (selecting) Box(Modifier.matchParentSize().clickable { current() })
    }
}

@Composable
internal fun ColumnScope.TrashList(
    state: AppState,
    model: ConnectModel,
    show: (String, List<String>) -> Unit,
) {
    var erasing by remember { mutableStateOf<List<TrashEntry>?>(null) }
    val entries = state.trash
    erasing?.let { list ->
        val count = list.sumOf { it.count }
        AlertDialog(
            onDismissRequest = { erasing = null },
            title = { Text(if (count == 1) "Delete this message forever?" else "Delete $count messages forever?") },
            text = { Text("They can’t be restored after this.") },
            confirmButton = {
                TextButton({
                    erasing = null
                    model.deleteForever(list.map { it.id }) { show(it, emptyList()) }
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
                "Deleted messages stay here for $TRASH_DAYS days. Uninstalling Connect also deletes them.",
                Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (entries == null) item { Panel("Couldn’t read Trash.") }
        else if (entries.isEmpty()) item { Panel("Trash is empty.") }
        else
            items(entries, key = { it.id }) { entry ->
                TrashRow(entry, state, { erasing = listOf(entry) }) {
                    model.restoreTrash(listOf(entry.id)) { show(it, emptyList()) }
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
        Avatar(person, group)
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
                    if (days == 1) " · 1 day left" else " · $days days left",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SpringIconButton(restore) { Icon(Icons.Outlined.RestoreFromTrash, "Restore") }
        SpringIconButton(erase) { Icon(Icons.Outlined.DeleteForever, "Delete forever") }
    }
}
