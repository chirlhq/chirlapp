package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val NEAR = 4
private const val RECENT = 3
private const val MATCHES = 30

/** People to choose from before anything is typed: favourites first, then who you were in touch with. */
internal class Near(val first: List<Person>, val recent: List<Pair<Person, Interaction?>>)

internal fun nearPeople(people: List<Person>, events: List<Interaction>, favourite: (Person) -> Boolean): Near {
    val by = people.associateBy { it.id }
    // Newest first already, so the first event of each person is the last one with them.
    val last = LinkedHashMap<String, Interaction>()
    events.forEach { if (it.personId in by) last.putIfAbsent(it.personId, it) }
    val touched = last.keys.mapNotNull(by::get)
    val first = (people.filter(favourite) + touched).distinct().take(NEAR)
    return Near(first, (touched + people).distinct().filter { it !in first }.take(RECENT).map { it to last[it.id] })
}

/** Asks for one person, or [nobody] when that is an answer too. */
@Composable
internal fun WhoSheet(state: AppState, title: String, close: () -> Unit, nobody: String? = null, picked: (Person?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val near = remember(state.people, state.feed, state.prefs) { nearPeople(state.contacts, state.events) { it.favorite(state.prefs) } }
    val found = remember(query, state.people) { if (query.isBlank()) emptyList() else state.contacts.filter { it.matches(query.trim()) }.take(MATCHES) }
    ChirlSheet(title, close) {
        if (state.contacts.isEmpty()) {
            if (state.people == Content.Loading) Loading()
            else Text("No contacts to choose from.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            SearchField(query, { query = it }, "Find someone", Modifier.fillMaxWidth())
            if (query.isBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    near.first.forEach { FaceTile(it, Modifier.weight(1f)) { picked(it) } }
                    // One or two people keep the width that four would have.
                    repeat(NEAR - near.first.size) { Spacer(Modifier.weight(1f)) }
                }
                Column { near.recent.forEach { (person, event) -> Who(person, event?.let { lastWords(it) }) { picked(person) } } }
            } else
                Column {
                    found.forEach { Who(it, app.chirl.phone.displayNumber(it.phone)) { picked(it) } }
                    if (found.isEmpty()) Text("No one by that name.", Modifier.padding(4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
        }
        if (nobody != null)
            BigButton(nobody, color = MaterialTheme.colorScheme.surfaceContainer, ink = MaterialTheme.colorScheme.onSurface, icon = Glyph.Note) { picked(null) }
    }
}

@Composable
private fun Who(person: Person, detail: String?, tap: () -> Unit) =
    ChirlRow(
        AnnotatedString(person.name),
        detail = detail?.let(::AnnotatedString),
        lead = { Face(person, 44.dp) },
        lines = 1,
        click = tap,
    )

@Composable
private fun FaceTile(person: Person, modifier: Modifier, tap: () -> Unit) {
    Column(
        modifier.clip(Corners.Row).clickable(role = Role.Button, onClick = tap).heightIn(min = 92.dp).padding(vertical = 4.dp),
        Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Face(person, 60.dp)
        Text(
            app.chirl.phone.shortName(person.name),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
