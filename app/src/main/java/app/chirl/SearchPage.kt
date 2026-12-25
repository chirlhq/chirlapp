package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.phone.placeVoiceCall
import app.chirl.reminders.dueLabel
import app.chirl.reminders.editReminder
import app.chirl.smart.Found
import app.chirl.smart.Library
import app.chirl.smart.find
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import app.chirl.smart.heard
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Questions about people this person really texts and talks to. */
private fun ideas(state: AppState): List<Pair<ImageVector, String>> {
    fun first(id: String?) = id?.let(state.directory::person)?.name?.substringBefore(' ')
    val texts = first(state.conversations.firstOrNull { it.latest.personId.isNotEmpty() }?.latest?.personId)
    val calls = first(state.events.filter { it.personId.isNotEmpty() }.maxByOrNull { talkSeconds(it.label) ?: 0 }?.personId)
    return listOfNotNull(
        Glyph.Wallet to "UPI payments today",
        texts?.let { Glyph.Image to "texts from $it with photos" } ?: (Glyph.Missed to "missed calls this week"),
        Glyph.Note to "notes about birthdays",
        calls?.let { Glyph.Phone to "long calls with $it" } ?: (Glyph.Receipt to "bills this month"),
    )
}

/** Questions that Chirl understands. Tapping one asks it. */
@Composable
private fun Ideas(state: AppState, ask: (String) -> Unit) {
    val ideas = remember(state.conversations, state.events) { ideas(state) }
    Column {
        SectionHead("Try asking")
        Group { ideas.forEach { (icon, words) -> MenuRow(icon, words, "") { ask(words) } } }
    }
}

@Composable
internal fun SearchScreen(start: String, state: AppState, go: (Screen) -> Unit, retry: () -> Unit, back: () -> Unit) {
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
    // Coming back from a result shows the last answer at once, then checks it again.
    val found by
        produceState(lastFound?.takeIf { it.first == query }, query, library) {
            delay(120)
            value =
                withContext(Dispatchers.Default) {
                    query to find(query, library, System.currentTimeMillis(), ZoneId.systemDefault())
                }
            lastFound = value
        }
    val focus = remember { FocusRequester() }
    // The keyboard opens once, not again on coming back from a result.
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (start.isEmpty() && !focused) runCatching { focus.requestFocus() }
        focused = true
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SearchField(
            query,
            { query = it },
            "Search or ask",
            Modifier.padding(top = 6.dp).fillMaxWidth().focusRequester(focus),
            back,
        )
        if (query.isBlank()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) { Ideas(state) { query = it } }
            return@Column
        }
        val heard =
            remember(query) {
                val now = System.currentTimeMillis()
                app.chirl.smart.readQuery(query, now, ZoneId.systemDefault()).heard(now, ZoneId.systemDefault())
            }
        val result = found?.second
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when {
                result == null || result.empty && (state.people == Content.Loading || state.calls == Content.Loading || state.messages == Content.Loading) ->
                    item { Loading() }
                state.people == Content.Retry || state.messages == Content.Retry || state.calls == Content.Retry ->
                    item { Failed("Couldn’t search everything", retry) }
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
            if (heard != null && !result.empty) item(key = "heard") { Understood(heard) }
            if (result.people.isNotEmpty()) {
                item { SectionHead("People") }
                items(result.people.size, key = { "p-" + result.people[it].id }) { i ->
                    val person = result.people[i]
                    ListRow(i, result.people.size) {
                        ChirlRow(
                            AnnotatedString(person.name),
                            detail = AnnotatedString(app.chirl.phone.displayNumber(person.preferred(state.prefs))),
                            lead = { Face(person) },
                            trail = { RowCall("Call " + person.name) { placeVoiceCall(context, person.preferred(state.prefs)) } },
                        ) {
                            go(Screen(Page.Timeline, person.id))
                        }
                    }
                }
            }
            if (result.payments.isNotEmpty()) {
                item { SectionHead("Payments") }
                items(result.payments.size, key = { "m-" + result.payments[it].id }) { ListRow(it, result.payments.size) { PaymentRow(result.payments[it], go) } }
            }
            if (result.reminders.isNotEmpty()) {
                item { SectionHead("Reminders") }
                items(result.reminders, key = { "r-" + it.id }) { reminder ->
                    Group {
                        MenuRow(Glyph.Bell, reminder.text, dueLabel(context, reminder)) {
                            go(editReminder(reminder))
                        }
                    }
                }
            }
            if (result.notes.isNotEmpty()) {
                item { SectionHead("Private notes") }
                items(result.notes, key = { "n-" + it.id }) { note ->
                    Group {
                        MenuRow(
                            Glyph.Note,
                            note.text.take(120),
                            state.directory.person(note.personId)?.name.orEmpty(),
                        ) {
                            go(Screen(Page.Timeline, note.personId))
                        }
                    }
                }
            }
            if (result.events.isNotEmpty()) {
                if (heard == null || result.people.isNotEmpty() || result.payments.isNotEmpty()) item { SectionHead("Calls and messages") }
                items(result.events.size, key = { "e-" + result.events[it].id }) { ListRow(it, result.events.size) { SearchEvent(result.events[it], state, go) } }
            }
            // After a question, a few more it understands.
            if (heard != null || result.empty) item(key = "ideas") { Ideas(state) { query = it } }
        }
    }
}

/** "Showing missed calls since Monday", so a wrong guess is easy to see. */
@Composable
private fun Understood(heard: app.chirl.smart.Heard) {
    Row(Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Bird(Modifier.size(28.dp), Pose.Attentive)
        val strong = SpanStyle(fontWeight = FontWeight.Bold)
        Text(
            buildAnnotatedString {
                append("Showing ")
                withStyle(strong) { append(heard.what) }
                heard.days?.let {
                    append(" ")
                    // "since" is a joining word. What follows is what was understood.
                    val at = it.lastIndexOf("since ").let { i -> if (i == 0) 6 else 0 }
                    append(it.take(at))
                    withStyle(strong) { append(it.drop(at)) }
                }
            },
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Normal, lineHeight = 21.sp),
        )
    }
}

/** Opens a text in its conversation and a call in its timeline, so the source is one tap away. */
@Composable
private fun SearchEvent(event: Interaction, state: AppState, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val person = state.directory.person(event.personId)
    val call = event.id.startsWith("call-")
    ChirlRow(
        AnnotatedString(person?.name ?: event.number.ifBlank { "Private caller" }),
        detail =
            if (call)
                buildAnnotatedString {
                    withStyle(SpanStyle(color = if (event.missed) colors.error else colors.onSurfaceVariant)) { append(if (event.missed) "Missed" else callWords(event.label)) }
                    append(" · " + lastDay(dayOf(event.timestamp)) + " " + event.time)
                }
            else AnnotatedString(eventWords(event)),
        mark = if (call) callIcon(event) else null,
        markTint = if (event.missed) colors.error else colors.onSurfaceVariant,
        lead = { Face(person, number = event.number) },
        trail = {
            if (call && event.number.isNotBlank()) RowCall("Call " + (person?.name ?: event.number)) { placeVoiceCall(context, event.number) }
            else When(rowTime(event.timestamp))
        },
    ) {
        if (event.number.isNotBlank() && !call) go(Screen(Page.Chat, event.number, event.id))
        else if (event.number.isNotBlank() || person != null) go(event.destination())
    }
}

/** The last answer, so coming back from a result shows it without a spinner. Memory only. */
private var lastFound: Pair<String, Found>? = null
