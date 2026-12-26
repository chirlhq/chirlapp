package app.chirl

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chirl.chat.PhotoTile
import app.chirl.chat.StarredRow
import app.chirl.chat.star
import app.chirl.chat.starred
import app.chirl.look.*
import app.chirl.phone.CallMenu
import app.chirl.recording.spoken

/** Calls by day, the newest first. One tap shows all that can be done with a call. */
internal fun LazyListScope.callHistory(calls: List<Interaction>, lines: Map<String, String>, open: (Interaction) -> Unit) =
    calls.groupBy { lastDay(dayOf(it.timestamp)) }.forEach { (day, list) ->
        item(key = "day-$day", contentType = "day") { SectionHead(day) }
        items(list, key = { it.id }, contentType = { "call" }) { call ->
            // The arrow and the words tell a missed call, so a long list of them is not a wall of red.
            KnownRow(callIcon(call), callWords(call.label), callFoot(call, lines)) { open(call) }
        }
    }

/** One part of what was with a person: their calls, photos, starred texts, notes or recordings. */
@Composable
internal fun LookBack(what: String, person: Person, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val number = person.preferred(state.prefs)
    val events = remember(state.events, person.id) { state.events.filter { it.personId == person.id && it.members.isEmpty() } }
    val room = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp)
    fun head(count: Int, one: String) = if (count == 1) "1 $one" else "$count ${one}s"
    val name = if (person.nameless) app.chirl.phone.displayNumber(number) else person.name
    when (what) {
        "calls" -> {
            val calls = remember(events) { events.filter { it.id.startsWith("call-") } }
            var held by remember { mutableStateOf<Interaction?>(null) }
            held?.let { CallMenu(listOf(it), state, model, go) { held = null } }
            val lines = callLineNames(state)
            PageHead(name, head(calls.size, "call"))
            // The last one can be deleted while the page is open.
            if (calls.isEmpty()) QuietPage(Glyph.Phone, "No calls left", "New calls show up here.")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = room) { callHistory(calls, lines) { held = it } }
        }
        "photos" -> {
            val photos = remember(events) { events.flatMap { e -> e.media.filter { it.image } } }
            PageHead(name, head(photos.size, "photo"))
            LazyVerticalGrid(
                GridCells.Adaptive(152.dp),
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(photos, key = { it.id }) { PhotoTile(it, Modifier.fillMaxWidth().aspectRatio(1f), Corners.Tile, model.notices::fail) }
            }
        }
        "starred" -> {
            val stars = remember(events, state.prefs?.stars) { events.filter { state.prefs?.starred(it) == true } }
            PageHead(name, head(stars.size, "starred text"))
            if (stars.isEmpty()) QuietPage(Glyph.Star, "Nothing starred", "Hold a text in a conversation, then tap Star.")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
                items(stars, key = { it.id }) { text ->
                    StarredRow(text, state, { go(Screen(Page.Chat, text.number, text.id)) }) {
                        model.change { it.star(listOf(text), false) }
                        model.notices.offer("Star removed", "Undo") { model.change { it.star(listOf(text), true) } }
                    }
                }
            }
        }
        "notes" -> {
            val notes = remember(state.notes, person.id) { state.allNotes.filter { it.personId == person.id && it.text.isNotBlank() }.sortedByDescending { it.timestamp } }
            PageHead(name, head(notes.size, "note"))
            FootList({ BigButton("Add a note", icon = Glyph.Plus) { go(Screen(Page.Note, person.id)) } }) {
                items(notes, key = { it.id }) { note ->
                    KnownRow(Glyph.Note, note.text.replace(Regex("\\s+"), " "), shortDay(dayOf(note.timestamp))) { go(noteScreen(note)) }
                }
            }
        }
        else -> {
            val recordings = remember(state.recordings, person) { state.recordingsOf(person.numbers) }
            PageHead(name, head(recordings.size, "recording"))
            if (recordings.isEmpty()) QuietPage(Glyph.Mic, "No recordings left", "Recordings of calls with them show up here.")
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
                items(recordings, key = { it.id }) {
                    KnownRow(Glyph.Mic, shortDay(dayOf(it.at)) + " at " + localTime(it.at), spoken(it.length), trail = { Onward() }) { go(Screen(Page.Recording, it.id)) }
                }
            }
        }
    }
}
