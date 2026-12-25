package app.chirl.chat

import app.chirl.look.*
import androidx.compose.ui.text.style.TextAlign
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.onClick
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

@Composable
internal fun SelectionTop(count: Int, total: Int, close: () -> Unit, all: (Boolean) -> Unit) {
    val every = total > 0 && count == total
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpringIconButton(close) { Icon(Glyph.Close, "Stop selecting") }
        Text(
            if (count == 0) "Tap to select" else "$count selected",
            Modifier.weight(1f).padding(start = 4.dp),
            maxLines = 1,
            style = MaterialTheme.typography.titleLarge,
        )
        Row(
            Modifier.clip(CircleShape)
                .toggleable(every, enabled = total > 0, role = Role.Checkbox, onValueChange = all)
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Select all", style = MaterialTheme.typography.labelLarge)
            CheckCircle(every)
        }
    }
}

@Composable
internal fun SelectionActions(actions: @Composable RowScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(4.dp), content = actions)
    }
}

@Composable
internal fun RowScope.SelectionAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    danger: Boolean = false,
    act: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    TextButton(
        act,
        Modifier.weight(1f).heightIn(min = 48.dp),
        enabled,
        // The usual pill would cut the corners of a wide label.
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(2.dp),
        colors =
            ButtonDefaults.textButtonColors(
                contentColor = if (danger) colors.error else colors.onSurface
            ),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null)
            // Two words may take two lines, so five actions fit.
            Capped {
                Text(
                    label,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

/** An empty ring that fills when chosen. The row around it carries the meaning for TalkBack. */
@Composable
internal fun CheckCircle(chosen: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val fill by
        animateFloatAsState(
            if (chosen) 1f else 0f,
            if (LocalReducedMotion.current) snap() else spring(.5f, 700f),
            label = "chosen",
        )
    Box(
        modifier.size(24.dp).border(2.dp, colors.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    scaleX = fill
                    scaleY = fill
                    alpha = fill.coerceIn(0f, 1f)
                }
                .background(colors.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Glyph.Check, null, Modifier.size(16.dp), tint = colors.onPrimary)
        }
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
            .padding(vertical = if (selecting) 1.dp else 0.dp)
            .background(
                if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = .14f)
                else Color.Transparent,
                RoundedCornerShape(16.dp),
            )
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
            if (selecting) CheckCircle(chosen, Modifier.padding(horizontal = 8.dp))
            Box(Modifier.weight(1f)) { content() }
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
