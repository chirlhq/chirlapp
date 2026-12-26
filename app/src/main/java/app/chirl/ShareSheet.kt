package app.chirl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.chirl.look.AnswerRow
import app.chirl.look.BigButton
import app.chirl.look.ChirlSheet
import app.chirl.look.Glyph
import app.chirl.phone.shortName
import kotlinx.coroutines.launch

/** Three ways to hand someone's name and number on. Notes never go with them. */
@Composable
internal fun ShareSheet(person: Person, state: AppState, model: ConnectModel, go: (Screen) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var way by rememberSaveable { mutableStateOf("card") }
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (choosing) {
        PersonPicker(state, "Send to", close) { _, number ->
            close()
            model.addToDraft(number, person.words())
            go(Screen(Page.Chat, number))
        }
        return
    }
    val name = if (person.nameless) "this contact" else shortName(person.name)
    ChirlSheet("Share $name", close) {
        Column(Modifier.selectableGroup()) {
            AnswerRow("Contact card", "Opens in other contacts apps", way == "card") { way = "card" }
            AnswerRow("Text message", "Name and number, as a text", way == "text") { way = "text" }
            AnswerRow("Another app", "Name and number, as words", way == "words") { way = "words" }
        }
        if (state.allNotes.any { it.personId == person.id })
            Text("Your note about $name is never shared.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BigButton(
            when (way) {
                "card" -> "Share card"
                "text" -> "Choose who"
                else -> "Share words"
            },
            icon = if (way == "text") Glyph.Message else Glyph.Share,
        ) {
            when (way) {
                "text" -> choosing = true
                "words" -> {
                    shareWords(context, person)
                    close()
                }
                else ->
                    scope.launch {
                        try {
                            shareCard(context, person)
                        } catch (_: java.io.IOException) {
                            model.notices.fail("Couldn’t make the contact card. Your phone may be full.")
                        }
                        close()
                    }
            }
        }
    }
}
