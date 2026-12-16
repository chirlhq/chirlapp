package dev.connect.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.phone.placeVoiceCall
import dev.connect.app.reminders.dueLabel
import dev.connect.app.reminders.editReminder
import dev.connect.app.smart.Found
import dev.connect.app.smart.Library
import dev.connect.app.smart.find
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val ideas =
    listOf(
        "UPI payments today",
        "Missed calls",
        "Unread messages",
        "Calls yesterday",
        "Payments this month",
        "Photos",
    )

@Composable
internal fun SearchScreen(start: String, state: AppState, go: (Screen) -> Unit, retry: () -> Unit) {
    var query by rememberSaveable { mutableStateOf(start) }
    val context = LocalContext.current
    val library =
        remember(state.people, state.payments, state.notes, state.reminders, state.events, state.prefs?.money) {
            Library(
                state.contacts,
                state.money,
                (state.notes as? Content.Ready)?.value.orEmpty(),
                (state.reminders as? Content.Ready)?.value.orEmpty(),
                state.events,
            )
        }
    // Thousands of texts take a moment, so typing never waits for the result.
    val found by
        produceState<Pair<String, Found>?>(null, query, library) {
            delay(120)
            value =
                withContext(Dispatchers.Default) {
                    query to find(query, library, System.currentTimeMillis(), ZoneId.systemDefault())
                }
        }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (start.isEmpty()) runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth().focusRequester(focus),
            singleLine = true,
            shape = CircleShape,
            placeholder = { Text("Search people, calls, messages") },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty())
                    SpringIconButton({ query = "" }) { Icon(Icons.Outlined.Close, "Clear search") }
            },
        )
        if (query.isBlank()) {
            FlowRow(
                Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ideas.forEach { SuggestionChip({ query = it }, { Text(it) }, shape = CircleShape) }
            }
            return@Column
        }
        val result = found?.second
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when {
                result == null ->
                    item { CircularProgressIndicator(Modifier.padding(16.dp)) }
                state.people == Content.Retry || state.messages == Content.Retry || state.calls == Content.Retry ->
                    item {
                        EmptyState(Art.Unplugged, "Couldn’t search everything") {
                            SpringButton(retry) { Text("Retry") }
                        }
                    }
                result.empty && found?.first == query ->
                    item {
                        EmptyState(
                            Art.CardFile,
                            "No matches",
                            "Try a name, a number, or words from a message.",
                        ) {
                            SpringTonalButton({ query = "" }) { Text("Clear search") }
                        }
                    }
            }
            if (result == null) return@LazyColumn
            if (result.people.isNotEmpty()) {
                item { SmallTitle("People") }
                items(result.people, key = { "p-" + it.id }) { person ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            PersonLine(person, person.preferred(state.prefs)) {
                                go(Screen(Page.Timeline, person.id))
                            }
                        }
                        RowCall("Call " + person.name) {
                            placeVoiceCall(context, person.preferred(state.prefs))
                        }
                    }
                }
            }
            if (result.payments.isNotEmpty()) {
                item { SmallTitle("Payments") }
                items(result.payments, key = { "m-" + it.id }) { Group { PaymentRow(it, go) } }
            }
            if (result.reminders.isNotEmpty()) {
                item { SmallTitle("Reminders") }
                items(result.reminders, key = { "r-" + it.id }) { reminder ->
                    Group {
                        MenuRow(Icons.Outlined.Notifications, reminder.text, dueLabel(context, reminder)) {
                            go(editReminder(reminder))
                        }
                    }
                }
            }
            if (result.notes.isNotEmpty()) {
                item { SmallTitle("Private notes") }
                items(result.notes, key = { "n-" + it.id }) { note ->
                    Group {
                        MenuRow(
                            Icons.Outlined.EditNote,
                            note.text.take(120),
                            state.contacts.find { it.id == note.personId }?.name.orEmpty(),
                        ) {
                            go(Screen(Page.Timeline, note.personId))
                        }
                    }
                }
            }
            if (result.events.isNotEmpty()) {
                item { SmallTitle("Calls and messages") }
                items(result.events, key = { "e-" + it.id }) { event ->
                    SearchEvent(event, state, go)
                }
            }
        }
    }
}

/** Opens a text in its conversation and a call in its timeline, so the source is one tap away. */
@Composable
private fun SearchEvent(event: Interaction, state: AppState, go: (Screen) -> Unit) {
    val person = state.contacts.firstOrNull { it.id == event.personId }
    val label = event.number.ifBlank { "Private caller" }
    val day = dayOf(event.timestamp)
    PersonLine(
        person ?: Person("unknown", label, event.number, hue = 3),
        event.summary,
        if (day == java.time.LocalDate.now()) event.time else localTime(event.timestamp, "d MMM"),
    ) {
        if (event.number.isNotBlank() && !event.id.startsWith("call-"))
            go(Screen(Page.Chat, event.number))
        else if (event.number.isNotBlank() || person != null) go(event.destination())
    }
}
