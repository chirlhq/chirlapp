package app.chirl

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chirl.look.*
import app.chirl.model.alike
import app.chirl.model.duplicates
import app.chirl.phone.displayNumber
import app.chirl.smart.brief
import kotlinx.coroutines.launch

/** Moving contacts in and out, duplicates, and notes whose contact is gone. */
@Composable
internal fun ContactToolsScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var merging by remember { mutableStateOf<List<Person>?>(null) }
    var attach by remember { mutableStateOf<String?>(null) }
    var movingLocal by remember { mutableStateOf(false) }
    val accountOptions by model.accounts.collectAsStateWithLifecycle()
    val write = rememberPermission(Manifest.permission.WRITE_CONTACTS)
    val opener =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it != null) go(Screen(Page.Import, it.toString()))
        }
    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(CARD_TYPE)) { uri ->
            if (uri != null)
                scope.launch {
                    val people = state.contacts
                    if (exportCards(context, people, uri)) model.notices.tell(if (people.size == 1) "Exported 1 contact" else "Exported ${people.size} contacts")
                    else model.notices.fail("Couldn’t write this file. Try another folder.")
                }
        }
    val groups = remember(state.people) { duplicates(state.contacts).map { it to alike(it) } }
    val localOnly = remember(state.people) { state.contacts.filter { it.lookupUri == null } }
    val ids = remember(state.people) { state.contacts.map { it.id }.toSet() }
    val lost =
        // Without contact access everyone would look deleted.
        if (state.grants[Access.Contacts] != Grant.Ready || state.people == Content.Loading) emptyMap()
        else state.allNotes.filter { it.personId.isNotEmpty() && it.personId !in ids }.groupBy { it.personId }
    merging?.let { group ->
        MergeSheet(
            group,
            model,
            { work -> write { if (it) work() else model.notices.fail("Allow Chirl to change contacts in Android settings first.") } },
            { merging = null },
        ) {}
    }
    attach?.let { from ->
        WhoSheet(state, "Whose notes are these?", { attach = null }) { person ->
            if (person != null) model.moveNotes(from, person.id)
            attach = null
        }
    }
    if (movingLocal) {
        SaveToSheet(
            selected = null,
            options = accountOptions,
            includeChirl = false,
            title = if (localOnly.size == 1) "Move contact to" else "Move contacts to",
            close = { movingLocal = false },
        ) { target ->
            movingLocal = false
            model.moveAllToAccount(localOnly, target)
        }
    }
    val count = state.contacts.size
    PageHead(detail = if (state.people == Content.Loading) null else if (count == 1) "1 person" else "$count people")
    PageBody(0.dp) {
        state.error?.let { Text(it, Modifier.padding(4.dp), color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
        SectionHead("Tidy up")
        groups.forEach { (group, why) ->
            val names = group.map { if (it.nameless) displayNumber(it.phone) else it.name }.distinct()
            TidyRow(
                names.joinToString(", "),
                listOfNotNull("${group.size} contacts", why).joinToString(", "),
                { Overlap(52.dp, { Face(group[0], it) }) { Face(group[1], it) } },
                "Merge",
                "Merge " + names.joinToString(" and "),
            ) {
                merging = group
            }
        }
        lost.forEach { (id, notes) ->
            val words = brief(notes.first().text)
            TidyRow(
                if (notes.size == 1) "1 note without a contact" else "${notes.size} notes without a contact",
                // More than one contact can be gone, so the words tell which notes these are.
                "“$words”",
                { QuietLead(Glyph.Note) },
                "Choose",
                "Choose whose note it is, $words",
            ) {
                attach = id
            }
        }
        if (localOnly.isNotEmpty()) {
            TidyRow(
                if (localOnly.size == 1) "1 contact only in Chirl" else "${localOnly.size} contacts only in Chirl",
                if (localOnly.size == 1) "Move it to an account so it stays if you uninstall"
                else "Move them to an account so they stay if you uninstall",
                { QuietLead(Glyph.Lock) },
                "Move",
                "Move Chirl-only contacts to an account",
            ) {
                write { granted ->
                    if (granted) {
                        model.loadAccounts()
                        movingLocal = true
                    } else model.notices.fail("Allow Chirl to change contacts in Android settings first.")
                }
            }
        }
        if (groups.isEmpty() && lost.isEmpty() && localOnly.isEmpty()) KnownRow(Glyph.Check, "All tidy", "Nobody is saved twice")
        SectionHead("Move", Modifier.padding(top = 8.dp))
        KnownRow(Glyph.In, "Import contacts", "From a contact card file, .vcf", trail = { Onward() }) {
            opener.launch(arrayOf(CARD_TYPE, "text/vcard", "text/directory"))
        }
        if (count > 0) KnownRow(Glyph.Out, "Export contacts", "The file isn’t locked. Notes stay out", trail = { Onward() }) { saver.launch("contacts.vcf") }
    }
}

/** Something to put right, with one button for it. With large text the button stands under the words. */
@Composable
private fun TidyRow(title: String, detail: String, lead: @Composable () -> Unit, label: String, says: String, act: () -> Unit) {
    val button: @Composable (Modifier) -> Unit = { QuietButton(label, it, says = says, tap = act) }
    val tight = cramped()
    ChirlRow(AnnotatedString(title), detail = AnnotatedString(detail), lead = lead, trail = if (tight) null else ({ button(Modifier) }))
    if (tight) button(Modifier.fillMaxWidth().padding(bottom = 8.dp))
}
