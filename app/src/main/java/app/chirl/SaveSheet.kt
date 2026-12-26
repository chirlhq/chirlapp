package app.chirl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.chirl.look.ChirlSheet
import app.chirl.look.Glyph
import app.chirl.look.SheetRow
import app.chirl.phone.displayNumber

/** Keeps a number: as someone new, or with someone who is saved already. */
@Composable
internal fun SaveSheet(number: String, state: AppState, go: (Screen) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    fun new() {
        close()
        go(Screen(Page.NewNumber, number))
    }
    // With nobody saved there is only one answer, so nothing is asked.
    if (state.contacts.isEmpty()) {
        LaunchedEffect(Unit) { new() }
        return
    }
    if (adding)
        WhoSheet(state, "Whose number is it?", close) { person ->
            close()
            when {
                person == null -> Unit
                // Other apps use this contact too, so the contacts app changes it.
                person.lookupUri != null -> deviceEditor(context, person, number)
                else -> go(Screen(Page.EditContact, person.id, number))
            }
        }
    else
        ChirlSheet("Save this number", close, displayNumber(number)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SheetRow(Glyph.AddPerson, "New contact", tap = ::new)
                SheetRow(Glyph.Person, "Add to a contact") { adding = true }
            }
        }
}
