package dev.connect.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Chooses one person and number. [typing] also accepts a number that is not saved. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PersonPicker(
    state: AppState,
    title: String,
    dismiss: () -> Unit,
    typing: Boolean = true,
    /** Offers people as a whole, without a row for each number. */
    whole: Boolean = false,
    picked: (Person?, String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val found =
        remember(query, state.people) {
            state.contacts
                .filter { it.matches(query.trim()) }
                .flatMap { p -> (if (whole) listOf(p.phone) else p.numbers).map { p to it } }
        }
    val typed = query.trim().takeIf { typing && it.count(Char::isDigit) >= 3 && it.none(Char::isLetter) }
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(true)) {
        Column(Modifier.fillMaxHeight(.8f).padding(horizontal = 16.dp).imePadding()) {
            Text(title, Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                query,
                { query = it },
                Modifier.fillMaxWidth(),
                singleLine = true,
                shape = CircleShape,
                placeholder = { Text(if (typing) "Name or number" else "Search contacts") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
            )
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                if (typed != null && found.none { matchNumber(it.second, typed) })
                    item {
                        MenuRow(Icons.Outlined.Dialpad, typed, "Use this number") {
                            picked(null, typed)
                        }
                    }
                items(found, key = { it.first.id + "/" + it.second }) { (person, number) ->
                    PersonLine(person, number) { picked(person, number) }
                }
                if (found.isEmpty() && typed == null)
                    item {
                        Text(
                            if (query.isBlank()) "No contacts yet" else "No matches",
                            Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
            }
        }
    }
}

internal fun Modifier.clickableRow(click: () -> Unit) = clickable(onClick = click)

@Composable
internal fun SmallTitle(text: String) =
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/** A choice that is on or off. The whole row reacts, not only the switch. */
@Composable
internal fun SwitchRow(
    icon: ImageVector,
    title: String,
    detail: String,
    on: Boolean,
    enabled: Boolean = true,
    change: (Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(on, enabled, Role.Switch, onValueChange = {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                change(it)
            })
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            if (detail.isNotEmpty())
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
        Switch(on, null, enabled = enabled)
    }
}

/** One of several choices. Its mark shows the current one. */
@Composable
internal fun ChoiceRow(title: String, selected: Boolean, choose: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected, role = Role.RadioButton) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                choose()
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.Circle,
            null,
            tint =
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(title, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}
