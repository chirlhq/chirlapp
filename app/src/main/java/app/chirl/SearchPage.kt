package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.phone.placeVoiceCall
import app.chirl.reminders.dueLabel
import app.chirl.reminders.editReminder
import app.chirl.smart.Found
import app.chirl.smart.Library
import app.chirl.smart.Near
import app.chirl.smart.around
import app.chirl.smart.asked
import app.chirl.smart.find
import app.chirl.smart.near
import app.chirl.chat.senderTitle
import app.chirl.phone.CallMenu
import app.chirl.phone.CallRow
import app.chirl.phone.callGroups
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.vector.ImageVector
import java.time.LocalDate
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
private fun Ideas(state: AppState, title: String, ask: (String) -> Unit) {
    val ideas = remember(state.conversations, state.events) { ideas(state) }
    Column {
        SectionHead(title)
        ideas.forEach { (icon, words) -> LinkRow(icon, words.replaceFirstChar(Char::uppercase)) { ask(words) } }
    }
}

@Composable
internal fun SearchScreen(start: String, state: AppState, model: ConnectModel, go: (Screen) -> Unit, back: () -> Unit) {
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
    val answer by
        produceState(lastAnswer?.takeIf { it.query == query }, query, library) {
            delay(120)
            value =
                withContext(Dispatchers.Default) {
                    val now = System.currentTimeMillis()
                    val zone = ZoneId.systemDefault()
                    val found = find(query, library, now, zone)
                    Answer(query, found, if (found.empty) near(query, library, now, zone) else null)
                }
            lastAnswer = value
        }
    var asking by remember { mutableStateOf<List<Interaction>?>(null) }
    asking?.let { CallMenu(it, state, model, go) { asking = null } }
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
            Modifier.padding(top = 8.dp).fillMaxWidth().focusRequester(focus),
            back,
        )
        if (query.isBlank()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) { Ideas(state, "Try asking") { query = it } }
            return@Column
        }
        val asked = remember(query) { asked(query, System.currentTimeMillis(), ZoneId.systemDefault()) }
        if (asked.isNotEmpty())
            FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) {
                asked.forEach { AskChip(it.label) { query = it.rest } }
            }
        val near = answer?.near
        val result = near?.found ?: answer?.found
        val nothing = answer?.query == query && result?.empty == true
        // The word to point at in a long text. Only one that was typed or meant is worth it.
        val word = near?.word ?: query.trim().takeIf { asked.isEmpty() && it.length > 1 }
        val today = LocalDate.now()
        val loading = state.people == Content.Loading || state.calls == Content.Loading || state.messages == Content.Loading
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            when {
                result == null || result.empty && loading -> item { WaitingRows() }
                state.people == Content.Retry || state.messages == Content.Retry || state.calls == Content.Retry ->
                    item { Failed("Couldn’t search everything", model::retry) }
                near != null -> item(key = "near") { SectionHead("No “${query.trim()}”. Close to it") }
                nothing -> item(key = "nothing") { SectionHead("No “${query.trim()}”") }
            }
            if (result == null) return@LazyColumn
            if (result.people.isNotEmpty()) {
                if (near == null) item { SectionHead(counted(result.people.size, "person", "people")) }
                items(result.people, key = { "p-" + it.id }) { person ->
                    val number = person.preferred(state.prefs)
                    Wide {
                        ChirlRow(
                            pointed(person.name, word),
                            it,
                            AnnotatedString(app.chirl.phone.displayNumber(number)),
                            lead = { Face(person) },
                            trail = if (number.isBlank()) null else ({ RowCall("Call " + person.name) { placeVoiceCall(context, number) } }),
                        ) {
                            go(Screen(Page.Timeline, person.id))
                        }
                    }
                }
            }
            val calls = callGroups(result.events.filter { it.id.startsWith("call-") })
            if (calls.isNotEmpty()) {
                if (near == null) item { SectionHead(counted(calls.sumOf { it.size }, "call")) }
                items(calls, key = { "c-" + it.first().id }) { CallRow(it, state, go, today) { asking = it } }
            }
            val texts = result.events.filterNot { it.id.startsWith("call-") }
            if (texts.isNotEmpty()) {
                if (near == null) item { SectionHead(counted(texts.size, "text")) }
                items(texts, key = { "e-" + it.id }) { FoundText(it, state, word, go) }
            }
            if (result.payments.isNotEmpty()) {
                if (near == null) item { SectionHead(counted(result.payments.size, "payment")) }
                items(result.payments, key = { "m-" + it.id }) { PaymentRow(it, go) }
            }
            if (result.reminders.isNotEmpty()) {
                if (near == null) item { SectionHead(counted(result.reminders.size, "reminder")) }
                items(result.reminders, key = { "r-" + it.id }) { reminder ->
                    Wide {
                        ChirlRow(pointed(reminder.text, word), it, AnnotatedString(dueLabel(context, reminder)), lead = { QuietLead(Glyph.Bell) }) {
                            go(editReminder(reminder))
                        }
                    }
                }
            }
            if (result.notes.isNotEmpty()) {
                if (near == null) item { SectionHead(counted(result.notes.size, "note")) }
                items(result.notes, key = { "n-" + it.id }) { note ->
                    Wide {
                        ChirlRow(
                            pointed(if (word == null) note.text.take(120) else around(note.text, word).take(120), word),
                            it,
                            state.directory.person(note.personId)?.let { person -> AnnotatedString("About " + person.name) },
                            lead = { QuietLead(Glyph.Note) },
                        ) {
                            go(if (note.personId.isEmpty()) Screen(Page.Note, item = note.id) else Screen(Page.Timeline, note.personId))
                        }
                    }
                }
            }
            if (near != null || nothing && !loading)
                item(key = "elsewhere") {
                    Column {
                        SectionHead("Look somewhere else")
                        LinkRow(Glyph.Phone, "Look through your calls") { go(Screen(Page.Calls)) }
                        LinkRow(Glyph.Note, "Look through your notes") { go(Screen(Page.Notes)) }
                        LinkRow(Glyph.Bin, "Look in the Trash") { go(Screen(Page.Trash)) }
                    }
                }
            // After a question, a few more it understands.
            else if (asked.isNotEmpty()) item(key = "ideas") { Ideas(state, "You can also ask for") { query = it } }
        }
    }
}

private fun counted(count: Int, one: String, many: String = one + "s") = if (count == 1) "1 $one" else "$count $many"

/** [text] with the first [word] in it marked. */
@Composable
private fun pointed(text: String, word: String?): AnnotatedString {
    val at = word?.let { text.indexOf(it, ignoreCase = true) } ?: -1
    if (at < 0) return AnnotatedString(text)
    val colors = MaterialTheme.colorScheme
    return marked(text, at..<at + word!!.length, colors.primaryContainer, colors.onPrimaryContainer)
}

/** Opens a text in its conversation, at the text itself. */
@Composable
private fun FoundText(event: Interaction, state: AppState, word: String?, go: (Screen) -> Unit) {
    val person = state.directory.person(event.personId)
    val words = eventWords(event)
    Wide {
        ChirlRow(
            AnnotatedString(person?.name ?: senderTitle(event.number, listOf(event))),
            it,
            pointed(if (word == null) words else around(words, word), word),
            lead = { Face(person, number = event.number) },
            trail = { NewAt(rowTime(event.timestamp)) },
        ) {
            if (event.number.isNotBlank()) go(Screen(Page.Chat, event.number, event.id)) else if (person != null) go(event.destination())
        }
    }
}

private class Answer(val query: String, val found: Found, val near: Near?)

/** The last answer, so coming back from a result shows it without a wait. Memory only. */
private var lastAnswer: Answer? = null
