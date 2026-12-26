package app.chirl

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.look.*
import app.chirl.model.incoming
import app.chirl.phone.displayNumber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private suspend fun fileName(context: Context, uri: Uri): String? =
    withContext(Dispatchers.IO) {
        runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }
            .getOrNull()
    }

/** Who is in a contact card file. Only the ones that stay ticked are saved. */
@Composable
internal fun ImportScreen(source: String, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf<String?>(null) }
    val found by
        produceState<Pair<List<Person>, Map<String, ByteArray>>?>(null, source) {
            name = fileName(context, source.toUri())
            val cards = readCardFile(context, source.toUri())
            if (cards == null) failed = true else value = people(cards)
        }
    PageHead(detail = name?.let { "From $it" })
    val all = found?.first
    // By place in the file, because the file is read again after the phone is turned.
    var left by rememberSaveable(source) { mutableStateOf(listOf<Int>()) }
    val saveTarget = rememberSaveTarget(state, model)
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        SaveToSheet(saveTarget.target, saveTarget.options, includeChirl = true, close = { picking = false }) {
            saveTarget.choose(it)
            picking = false
        }
    }
    when {
        failed -> EmptyState(Art.Unplugged, "Couldn’t read this file")
        all == null || state.people == Content.Loading -> Loading()
        all.isEmpty() -> EmptyState(Art.CardFile, "No contacts with a number in this file")
        else -> {
            val file = remember(all, state.people) { incoming(all, state.contacts) }
            val place = remember(all) { all.withIndex().associate { it.value.id to it.index } }
            val chosen = file.fresh.filter { place[it.id] !in left }
            FootList({
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (file.fresh.isNotEmpty())
                    BigButton(
                        when (chosen.size) {
                            0 -> "Choose who to save"
                            1 -> "Save 1 contact"
                            else -> "Save ${chosen.size} contacts"
                        },
                        enabled = chosen.isNotEmpty() && !state.saving,
                        icon = Glyph.Check,
                    ) {
                        val used = chosen.mapNotNull { it.photo }.toSet()
                        model.addAll(
                            chosen,
                            found?.second.orEmpty().filterKeys { it in used },
                            target = saveTarget.target,
                        ) { saved ->
                            go(saved.singleOrNull()?.let { Screen(Page.Timeline, it.id) } ?: Screen(Page.Contacts))
                        }
                    }
            }) {
                if (file.fresh.isNotEmpty()) item(key = "saveTo") { SaveToRow(saveTarget.target) { picking = true } }
                if (file.fresh.isNotEmpty()) item(key = "new") { SectionHead("${file.fresh.size} new") }
                items(file.fresh, key = { it.id }) { person ->
                    val at = place.getValue(person.id)
                    val on = at !in left
                    Wide { row ->
                        ChirlRow(
                            AnnotatedString(if (person.nameless) displayNumber(person.phone) else person.name),
                            Modifier.toggleable(on, role = Role.Checkbox) { left = if (it) left - at else left + at }.then(row),
                            AnnotatedString(if (person.numbers.size > 1) "${person.numbers.size} numbers" else if (person.nameless) "No name" else displayNumber(person.phone)),
                            // Its photo is not saved yet, so only the letters can show.
                            lead = { Face(person.copy(photo = null), 48.dp) },
                            trail = { CheckBox(on) },
                        )
                    }
                }
                if (file.known.isNotEmpty()) item(key = "saved") { SectionHead(if (file.fresh.isEmpty()) "Everyone is saved already" else "Already saved") }
                items(file.known, key = { it.first.id }) { (person, why) ->
                    ChirlRow(
                        AnnotatedString(if (person.nameless) displayNumber(person.phone) else person.name),
                        detail = AnnotatedString(why),
                        lead = { Face(person.copy(photo = null), 48.dp) },
                    )
                }
                if (file.fresh.isNotEmpty()) item(key = "where") { Footnote(saveTarget.target.footnote()) }
            }
        }
    }
}
