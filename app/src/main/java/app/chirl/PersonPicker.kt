package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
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
                leadingIcon = { Icon(Glyph.Search, null) },
            )
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                if (typed != null && found.none { matchNumber(it.second, typed) })
                    item {
                        MenuRow(Glyph.Dial, typed, "Use this number") {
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

/** A choice that is on or off. The whole row reacts, not only the switch. */
@Composable
internal fun SwitchRow(
    icon: ImageVector?,
    title: String,
    detail: String,
    on: Boolean,
    enabled: Boolean = true,
    change: (Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    ChirlRow(
        AnnotatedString(title),
        Modifier.toggleable(on, enabled, Role.Switch, onValueChange = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            change(it)
        }),
        detail = AnnotatedString(detail),
        lead = icon?.let { { Lead(it) } },
        trail = { Toggle(on, enabled) },
        lines = 3,
    )
}

/** One of several choices in a page or a sheet. */
@Composable
internal fun ChoiceRow(title: String, selected: Boolean, choose: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    AnswerRow(title, chosen = selected) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        choose()
    }
}
