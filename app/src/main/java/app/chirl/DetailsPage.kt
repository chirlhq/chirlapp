package app.chirl

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chirl.data.DeviceContacts
import app.chirl.data.Extra
import app.chirl.look.*
import app.chirl.model.duplicates
import app.chirl.phone.ASK
import app.chirl.phone.LineChoices
import app.chirl.phone.accounts
import app.chirl.phone.displayNumber
import app.chirl.phone.key
import app.chirl.phone.lineLabel
import app.chirl.phone.shortName
import app.chirl.reminders.birthdayReminder
import app.chirl.reminders.editReminder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun ringtoneName(context: Context, sound: String?): String =
    when (sound) {
        null -> "Same as other calls"
        "" -> "Silent"
        else ->
            runCatching { RingtoneManager.getRingtone(context, sound.toUri())?.getTitle(context) }
                .getOrNull() ?: "Custom"
    }

/** What is set for one person: how calls and texts from them behave, and the contact itself. */
@Composable
internal fun DetailsScreen(person: Person, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val number = person.preferred(state.prefs)
    val device = person.lookupUri != null
    var version by remember { mutableIntStateOf(0) }
    val extra by
        produceState(Extra(), person, version) {
            value =
                withContext(Dispatchers.IO) {
                    runCatching { DeviceContacts(context).extra(person) }.getOrDefault(Extra())
                }
        }
    var open by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val write = rememberPermission(Manifest.permission.WRITE_CONTACTS)
    fun changing(work: () -> Unit) {
        problem = null
        // Contacts saved in Chirl need no access.
        if (!device) work()
        else
            write {
                if (it) work()
                else problem = "Allow Chirl to change contacts in Android settings first."
            }
    }
    val ringtones =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode != Activity.RESULT_OK || data == null)
                return@rememberLauncherForActivityResult
            @Suppress("DEPRECATION")
            val sound = data.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            val general = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            model.setRingtone(person, if (sound == general) null else sound ?: Uri.EMPTY) { saved ->
                if (saved) version++ else problem = "Couldn’t change the ringtone."
            }
        }
    val twins =
        remember(state.people, person) {
            duplicates(state.contacts).find { g -> g.any { it.id == person.id } }
                ?.filter { it.id != person.id }
                .orEmpty()
        }
    val name = if (person.nameless) displayNumber(number) else person.name
    val short = if (person.nameless) "this contact" else shortName(person.name)
    val lines = remember(state.grants) { accounts(context) }
    val whatsapp = remember { context.hasWhatsApp() }
    val onWhatsApp = remember(person, extra.whatsapp) { person.numbers.filter { addressKey(it) in extra.whatsapp } }
    val whatsAppNumber =
        onWhatsApp.firstOrNull { matchNumber(it, number) } ?: onWhatsApp.firstOrNull() ?: number
    val accountOptions by model.accounts.collectAsStateWithLifecycle()
    val line = state.prefs?.callLines?.get(addressKey(number)).orEmpty()

    when (open) {
        "line" ->
            ChirlSheet("Call $short from", { open = "" }) {
                LineChoices(line, "" to "Same as other calls") { key ->
                    model.change { prefs ->
                        val all = prefs.callLines - person.numbers.map(::addressKey).toSet()
                        prefs.copy(callLines = if (key.isEmpty()) all else all + person.numbers.map { addressKey(it) to key })
                    }
                    open = ""
                }
            }
        "main" ->
            ChirlSheet("Main number", { open = "" }, "Calls and texts go here first.") {
                Column(Modifier.selectableGroup()) {
                    person.numbers.forEach { n ->
                        ChoiceRow(displayNumber(n), n == number) {
                            model.change { it.copy(preferred = it.preferred + (person.id to n)) }
                            open = ""
                        }
                    }
                }
            }
        "delete" -> {
            val notes = state.allNotes.count { it.personId == person.id }
            ChirlDialog(
                "Delete $name?",
                "Delete",
                danger = true,
                cancel = { open = "" },
                text = {
                    Text(
                        "This can’t be undone. Calls, texts and reminders stay." +
                            when {
                                notes == 1 -> " Their private note is deleted too."
                                notes > 1 -> " Their $notes private notes are deleted too."
                                else -> ""
                            } +
                            if (extra.account.isNotEmpty())
                                " It also disappears from ${extra.account}."
                            else ""
                    )
                },
            ) {
                open = ""
                changing { model.remove(person) { go(Screen(Page.Contacts)) } }
            }
        }
        "merge" -> {
            if (twins.isEmpty()) open = ""
            else
                MergeSheet(listOf(person) + twins, model, ::changing, { open = "" }) { keep ->
                    open = ""
                    if (keep.id != person.id) {
                        go(Screen(Page.Contacts))
                        go(Screen(Page.Timeline, keep.id))
                    }
                }
        }
        "move" ->
            SaveToSheet(
                selected = null,
                options = accountOptions,
                includeChirl = false,
                title = "Move $short to",
                close = { open = "" },
            ) { target ->
                open = ""
                model.moveToAccount(person, target) { moved ->
                    go(Screen(Page.Contacts))
                    go(Screen(Page.Timeline, moved.id))
                }
            }
    }

    PageHead(name, "Details")
    PageBody(0.dp) {
        (problem ?: state.error)?.let { Text(it, Modifier.padding(4.dp), color = MaterialTheme.colorScheme.error) }
        SectionHead("Calls and texts")
        if (person.numbers.size > 1) KnownRow(Glyph.Phone, "Main number", displayNumber(number), trail = { Onward() }) { open = "main" }
        if (lines.size > 1)
            KnownRow(
                Glyph.Sim,
                "SIM for calls",
                when (line) {
                    "" -> "Same as other calls"
                    ASK -> "Ask each time"
                    else -> lines.find { l -> l.key == line }?.let { lineLabel(context, it) } ?: "Missing SIM"
                },
                trail = { Onward() },
            ) {
                open = "line"
            }
        val keys = person.numbers.map(::addressKey).toSet()
        val muted = state.prefs?.muted.orEmpty().containsAll(keys)
        Wide { row ->
            PlainRow(
                Glyph.BellOff,
                AnnotatedString("Mute messages"),
                Modifier.toggleable(muted, role = Role.Switch) { on -> model.change { it.copy(muted = if (on) it.muted + keys else it.muted - keys) } }.then(row),
                "New texts arrive without an alert",
                trail = { Toggle(muted) },
            )
        }
        // Android applies a ringtone only to contacts in its own list.
        if (device)
            KnownRow(Glyph.Tune, "Ringtone", ringtoneName(context, extra.ringtone), trail = { Onward() }) {
                changing {
                    val current = extra.ringtone
                    ringtones.launch(
                        Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(
                                RingtoneManager.EXTRA_RINGTONE_TYPE,
                                RingtoneManager.TYPE_RINGTONE,
                            )
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Ringtone for ${person.name}")
                            .putExtra(
                                RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                                when (current) {
                                    null -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                                    "" -> null
                                    else -> current.toUri()
                                },
                            )
                    )
                }
            }
        if (whatsapp) {
            val whatsAppTitle = if (onWhatsApp.isNotEmpty()) "WhatsApp" else "Open WhatsApp"
            val whatsAppDetail =
                when {
                    onWhatsApp.isEmpty() -> "Messages stay there"
                    person.numbers.size > 1 && !matchNumber(whatsAppNumber, number) ->
                        "On WhatsApp (${displayNumber(whatsAppNumber)}) · Messages stay there"
                    else -> "On WhatsApp · Messages stay there"
                }
            KnownRow(Glyph.Open, whatsAppTitle, whatsAppDetail, trail = { Onward() }) {
                videoHandoff(context, whatsAppNumber)
            }
        }
        SectionHead("This contact", Modifier.padding(top = 8.dp))
        // Someone whose birthday is known has it on their page.
        if (person.birthday.isBlank())
            KnownRow(Glyph.Cake, "Birthday reminder", if (birthdayReminder(state, person) != null) "On" else "Choose a date", trail = { Onward() }) {
                go(birthdayReminder(state, person)?.let { editReminder(it) } ?: Screen(Page.Reminder, person.id, "birthday"))
            }
        if (twins.isNotEmpty())
            KnownRow(
                Glyph.Merge,
                if (twins.size == 1) "Merge duplicate" else "Merge duplicates",
                twins.take(3).joinToString(", ") { if (it.nameless) displayNumber(context, it.phone) else it.name + " " + displayNumber(context, it.phone) },
                trail = { Onward() },
            ) {
                open = "merge"
            }
        if (!device)
            KnownRow(Glyph.AddPerson, "Move to an account", "Stays if you uninstall or switch phones", trail = { Onward() }) {
                problem = null
                write { granted ->
                    if (granted) {
                        model.loadAccounts()
                        open = "move"
                    } else problem = "Allow Chirl to change contacts in Android settings first."
                }
            }
        KnownRow(Glyph.Bin, "Delete contact", "Calls and texts stay", MaterialTheme.colorScheme.error) { open = "delete" }
        Footnote(
            when {
                !device -> "Saved only in Chirl. Lost if you uninstall unless backed up."
                extra.account.isNotEmpty() -> "Saved in ${extra.account}."
                else -> "Saved in this device’s contacts."
            }
        )
    }
}
