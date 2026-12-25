package app.chirl.widget

import app.chirl.look.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import app.chirl.*
import app.chirl.reminders.dueLabel
import app.chirl.reminders.pendingReminders

@Composable
internal fun WidgetsScreen(state: AppState, go: (Screen) -> Unit) {
    val context = LocalContext.current
    var manual by remember { mutableStateOf(false) }
    fun add(dial: Boolean) {
        manual = !Widgets.pin(context, dial)
    }
    val colors = MaterialTheme.colorScheme
    PageColumn {
        WidgetCard("Quick dial", "Your first three favourites, one tap to call.", { add(true) }) {
            val stars = state.contacts.filter { it.favorite(state.prefs) }.take(3)
            if (stars.isEmpty())
                Column {
                    MenuRow(Glyph.Star, "Star a contact first", "Open someone and tap the star") { go(Screen(Page.Contacts)) }
                }
            else
                Surface(Modifier.fillMaxWidth(), RoundedCornerShape(36.dp), colors.background) {
                    Row(Modifier.padding(16.dp).silent(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        stars.forEach { Box(Modifier.weight(1f), Alignment.Center) { Face(it, 68.dp) } }
                        repeat(3 - stars.size) { Spacer(Modifier.weight(1f)) }
                        Surface(Modifier.weight(1f).height(68.dp), Corners.button(68.dp), colors.primary, colors.onPrimary) {
                            Box(contentAlignment = Alignment.Center) { Icon(Glyph.Dial, null) }
                        }
                    }
                }
        }
        WidgetCard("Next reminder", "What’s due next, and a button to finish it.", { add(false) }) {
            val next = state.pendingReminders.minByOrNull { it.dueAt }
            Surface(
                Modifier.fillMaxWidth(),
                RoundedCornerShape(36.dp, 36.dp, 36.dp, 10.dp),
                colors.tertiaryContainer,
                colors.onTertiaryContainer,
            ) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 18.dp).silent(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(next?.text ?: "No reminders", maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                        if (next != null) Text(dueLabel(context, next), style = MaterialTheme.typography.bodyMedium)
                    }
                    Surface(Modifier.size(56.dp), Corners.button(56.dp), colors.onTertiaryContainer, colors.tertiaryContainer) {
                        Box(contentAlignment = Alignment.Center) { Icon(if (next == null) Glyph.Plus else Glyph.Check, null) }
                    }
                }
            }
        }
        if (manual)
            Text(
                "Your Home screen doesn’t let apps add widgets. Hold an empty spot there, choose Widgets, then Chirl."
            )
        Text(
            "Widgets can show names and reminders to anyone who sees your Home screen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WidgetCard(
    title: String,
    detail: String,
    add: () -> Unit,
    preview: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            SectionHead(title)
            Text(
                detail,
                Modifier.padding(start = 6.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Stands on a darker ground, as a widget does on a wallpaper.
        Surface(Modifier.fillMaxWidth(), Corners.Card, MaterialTheme.colorScheme.surfaceContainerHigh) {
            Box(Modifier.padding(14.dp)) { preview() }
        }
        BigButton("Add to Home screen", height = 56.dp, tap = add)
    }
}
