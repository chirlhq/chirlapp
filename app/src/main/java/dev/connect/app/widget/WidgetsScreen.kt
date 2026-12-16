package dev.connect.app.widget

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.connect.app.*
import dev.connect.app.reminders.dueLabel
import dev.connect.app.reminders.pendingReminders

@Composable
internal fun WidgetsScreen(state: AppState, go: (Screen) -> Unit) {
    val context = LocalContext.current
    var manual by remember { mutableStateOf(false) }
    fun add(dial: Boolean) {
        manual = !Widgets.pin(context, dial)
    }
    PageColumn {
        WidgetCard("Quick dial", "Your starred contacts, one tap to call.", { add(true) }) {
            val stars = state.contacts.filter { it.favorite(state.prefs) }.take(3)
            if (stars.isEmpty())
                MenuRow(Icons.Outlined.StarBorder, "Star a contact first", "Open someone and tap the star") {
                    go(Screen(Page.Contacts))
                }
            else
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    stars.forEach { Face(it) }
                }
        }
        WidgetCard("Next reminder", "What’s due next, and a button to add one.", { add(false) }) {
            val next = state.pendingReminders.minByOrNull { it.dueAt }
            MenuRow(
                Icons.Outlined.Notifications,
                next?.text ?: "No reminders",
                next?.let { dueLabel(context, it) } ?: "Follow-ups, birthdays and bills",
            ) {
                go(Screen(Page.Reminders))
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
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium)
            }
            Surface(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
                preview()
            }
            SpringButton(add, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Add to Home screen")
            }
        }
    }
}
