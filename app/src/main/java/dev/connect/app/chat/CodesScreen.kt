package dev.connect.app.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.connect.app.*
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.sms.CODE_LIFE
import dev.connect.app.sms.copyCode
import kotlinx.coroutines.delay

/** Counts down only when the text said how long the code lasts. */
@Composable
internal fun timeLeft(expiry: Long?): String? {
    if (expiry == null) return null
    val left by
        produceState(expiry - System.currentTimeMillis(), expiry) {
            while (value > 0) {
                delay(1_000)
                value = expiry - System.currentTimeMillis()
            }
        }
    if (left <= 0) return "Expired"
    val seconds = left / 1_000
    return "%d:%02d left".format(seconds / 60, seconds % 60)
}

@Composable
internal fun CopyCode(message: Interaction) {
    val code = message.code ?: return
    val context = LocalContext.current
    val left = timeLeft(message.codeExpiry)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton({ copyCode(context, code.value) }) {
            Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Copy ${code.spaced}")
        }
        left?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ColumnScope.CodesList(
    state: AppState,
    go: (Screen) -> Unit,
    trash: (List<Interaction>, () -> Unit) -> Unit,
) {
    val all =
        remember(state.messages) {
            (state.messages as? Content.Ready)?.value.orEmpty().filter { it.code != null }
        }
    val start = System.currentTimeMillis() - CODE_LIFE
    val (recent, earlier) = all.partition { it.timestamp > start }
    // A code from someone you know may be part of a conversation.
    val old = earlier.filter { it.personId.isEmpty() }
    LazyColumn(Modifier.weight(1f)) {
        item {
            Text(
                "New codes move to Trash after 24 hours. Codes from your contacts stay.",
                Modifier.padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (all.isEmpty()) item { EmptyState(Art.Wheels, "No codes") }
        items(recent, key = { it.id }) { CodeRow(it, state, go) }
        if (earlier.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Heading("Older") }
                    if (old.isNotEmpty())
                        TextButton({ trash(old) {} }) {
                            Text("Delete old codes", color = MaterialTheme.colorScheme.error)
                        }
                }
            }
            items(earlier, key = { it.id }) { CodeRow(it, state, go) }
        }
    }
}

@Composable
private fun CodeRow(message: Interaction, state: AppState, go: (Screen) -> Unit) {
    val code = message.code ?: return
    val context = LocalContext.current
    val left = timeLeft(message.codeExpiry)
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = "Open message") { go(Screen(Page.Chat, message.number)) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                code.spaced,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            val name = state.owner(message.number)?.name ?: message.number
            Text(
                listOfNotNull(name, localTime(message.timestamp, "d MMM, HH:mm"), left)
                    .joinToString(" / "),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SpringIconButton({ copyCode(context, code.value) }) {
            Icon(Icons.Outlined.ContentCopy, "Copy code")
        }
    }
}
