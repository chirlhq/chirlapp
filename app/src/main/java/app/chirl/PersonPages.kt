package app.chirl

import app.chirl.look.*
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.data.DeviceContacts
import app.chirl.data.Extra
import app.chirl.model.duplicates
import app.chirl.phone.ASK
import app.chirl.phone.BlockDialog
import app.chirl.phone.LineChoices
import app.chirl.phone.accounts
import app.chirl.phone.key
import app.chirl.phone.lineLabel
import app.chirl.phone.placeVoiceCall
import app.chirl.phone.videoLines
import app.chirl.reminders.birthdayReminder
import app.chirl.reminders.editReminder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WHATSAPP = "com.whatsapp"

internal fun Context.hasWhatsApp() =
    runCatching { packageManager.getPackageInfo(WHATSAPP, 0) }.isSuccess

/** Runs the action with the answer. It asks only when [permission] is first needed. */
@Composable
internal fun rememberPermission(permission: String): ((Boolean) -> Unit) -> Unit {
    val context = LocalContext.current
    var next by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            next?.invoke(it)
            next = null
        }
    return { action ->
        if (context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            action(true)
        else {
            next = action
            launcher.launch(permission)
        }
    }
}

@Composable
private fun PersonHead(person: Person, detail: String) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Face(person, 84.dp)
        Text(
            person.name,
            Modifier.padding(top = 14.dp),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (detail != person.name)
            Text(
                detail,
                Modifier.padding(top = 2.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
    }
}

/** Two equal buttons for a question, with the main one on the right. */
@Composable
internal fun TwoChoices(
    no: String,
    yes: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    refuse: () -> Unit,
    accept: () -> Unit,
) {
    if (cramped()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SpringButton(accept, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled) {
                Text(yes)
            }
            SpringTonalButton(refuse, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(no) }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SpringTonalButton(refuse, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(no) }
        SpringButton(accept, Modifier.weight(1.2f).heightIn(min = 48.dp), enabled = enabled) {
            if (icon != null) {
                Icon(icon, null)
                Spacer(Modifier.width(8.dp))
            }
            Text(yes)
        }
    }
}

/**
 * Chooses how to make a video call. The SIM is offered only when the carrier supports it, and
 * nothing opens without a tap.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoSheet(person: Person, number: String, dismiss: () -> Unit) {
    val context = LocalContext.current
    val lines = remember { videoLines(context) }
    val whatsapp = remember { context.hasWhatsApp() }
    var way by remember { mutableStateOf(if (lines.isNotEmpty()) "sim" else "whatsapp") }
    ModalBottomSheet(dismiss, sheetState = rememberModalBottomSheetState(true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PersonHead(person, number)
            if (lines.isNotEmpty() && whatsapp)
                Column {
                    ChoiceRow("Your carrier", way == "sim") { way = "sim" }
                    ChoiceRow("WhatsApp", way == "whatsapp") { way = "whatsapp" }
                }
            Panel(
                when {
                    way == "sim" ->
                        "Your carrier makes this call with your SIM. It works when the other phone and network also support video. Your carrier may charge for it."
                    whatsapp ->
                        (if (lines.isEmpty()) "Your SIM doesn’t offer video calls. " else "") + "WhatsApp opens this conversation, and you start the call there."
                    else ->
                        "Your SIM doesn’t offer video calls, and WhatsApp isn’t installed on this device."
                }
            )
            TwoChoices(
                "Cancel",
                "Continue",
                Glyph.Video,
                enabled = way == "sim" || whatsapp,
                refuse = dismiss,
            ) {
                dismiss()
                if (way == "sim") placeVoiceCall(context, number, video = true)
                else videoHandoff(context, number)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(
    person: Person,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    if (choosing) {
        PersonPicker(state, "Send to", dismiss) { _, number ->
            dismiss()
            model.addToDraft(number, person.words())
            go(Screen(Page.Chat, number))
        }
        return
    }
    ModalBottomSheet(dismiss) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Share ${person.name}", Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge)
            Column {
                MenuRow(Glyph.Note, "Contact card", "Opens in other contacts apps") {
                    scope.launch {
                        try {
                            shareCard(context, person)
                        } catch (_: java.io.IOException) {
                            model.notices.fail("Couldn’t make the contact card. Your phone may be full.")
                        }
                        dismiss()
                    }
                }
                MenuRow(Glyph.Message, "Text message", "Name and number as a text") {
                    choosing = true
                }
                MenuRow(Glyph.Share, "Another app", "Name and number as words") {
                    shareWords(context, person)
                    dismiss()
                }
            }
        }
    }
}

private fun ringtoneName(context: Context, sound: String?): String =
    when (sound) {
        null -> "Same as other calls"
        "" -> "Silent"
        else ->
            runCatching { RingtoneManager.getRingtone(context, sound.toUri())?.getTitle(context) }
                .getOrNull() ?: "Custom"
    }

@OptIn(ExperimentalMaterial3Api::class)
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
    val blocked = state.directory.blocked(number)
    val twins =
        remember(state.people, person) {
            duplicates(state.contacts).find { g -> g.any { it.id == person.id } }
                ?.filter { it.id != person.id }
                .orEmpty()
        }
    val lines = remember(state.grants) { accounts(context) }
    val video = remember(state.grants) { videoLines(context).isNotEmpty() }
    val whatsapp = remember { context.hasWhatsApp() }
    val line = state.prefs?.callLines?.get(addressKey(number)).orEmpty()

    when (open) {
        "video" -> VideoSheet(person, number) { open = "" }
        "share" -> ShareSheet(person, state, model, go) { open = "" }
        "line" ->
            ModalBottomSheet({ open = "" }) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    Text(
                        "SIM for ${person.name}",
                        Modifier.padding(8.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    LineChoices(line, "" to "Same as other calls") { key ->
                        model.change { prefs ->
                            val all = prefs.callLines - person.numbers.map(::addressKey).toSet()
                            prefs.copy(
                                callLines =
                                    if (key.isEmpty()) all
                                    else all + person.numbers.map { addressKey(it) to key }
                            )
                        }
                        open = ""
                    }
                }
            }
        "main" ->
            ModalBottomSheet({ open = "" }) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    Text("Main number", Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge)
                    Column {
                        person.numbers.forEach { n ->
                            ChoiceRow(n, n == number) {
                                model.change { it.copy(preferred = it.preferred + (person.id to n)) }
                                open = ""
                            }
                        }
                    }
                }
            }
        "block" ->
            BlockDialog(person.name, { open = "" }) {
                model.block(person.numbers, true)
                open = ""
            }
        "delete" -> {
            val notes =
                (state.notes as? Content.Ready)?.value.orEmpty().count { it.personId == person.id }
            AlertDialog(
                onDismissRequest = { open = "" },
                title = { Text("Delete ${person.name}?") },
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
                confirmButton = {
                    TextButton({
                        open = ""
                        changing { model.remove(person) { go(Screen(Page.Contacts)) } }
                    }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { TextButton({ open = "" }) { Text("Cancel") } },
            )
        }
        "merge" -> {
            if (twins.isEmpty()) open = ""
            else MergeDialog(listOf(person) + twins, model, ::changing, { open = "" }) { keep ->
                open = ""
                if (keep.id != person.id) {
                    go(Screen(Page.Contacts))
                    go(Screen(Page.Timeline, keep.id))
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PersonHead(person, number)
            (problem ?: state.error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Column {
                person.numbers.forEach { n ->
                    MenuRow(Glyph.Phone, extra.labels[addressKey(n)] ?: "Mobile", n) {
                        placeVoiceCall(context, n)
                    }
                }
                if (person.numbers.size > 1)
                    MenuRow(Glyph.List, "Main number", number) { open = "main" }
                MenuRow(Glyph.Message, "Text message", "") {
                    go(Screen(Page.Chat, number))
                }
                MenuRow(
                    Glyph.Video,
                    "Video call",
                    when {
                        video && whatsapp -> "With your carrier or WhatsApp"
                        video -> "With your carrier"
                        whatsapp -> "In WhatsApp"
                        else -> "Needs WhatsApp or a SIM that offers it"
                    },
                ) {
                    open = "video"
                }
                if (person.email.isNotBlank())
                    MenuRow(Glyph.Mail, "Email", person.email) {
                        launchExternal(
                            context,
                            Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", person.email, null)),
                        )
                    }
                if (extra.address.isNotBlank())
                    MenuRow(Glyph.Place, "Address", extra.address.replace('\n', ' ')) {
                        launchExternal(
                            context,
                            Intent(Intent.ACTION_VIEW, ("geo:0,0?q=" + Uri.encode(extra.address)).toUri()),
                        )
                    }
                if (whatsapp)
                    MenuRow(Glyph.Open, "Open WhatsApp", "Messages stay there") {
                        videoHandoff(context, number)
                    }
            }
            Column {
                if (person.company.isNotBlank())
                    MenuRow(Glyph.Shop, "Company", person.company)
                MenuRow(
                    Glyph.Cake,
                    "Birthday reminder",
                    when {
                        birthdayReminder(state, person) != null -> person.birthday + ", reminder on"
                        person.birthday.isNotBlank() -> person.birthday
                        else -> "Choose a date"
                    },
                ) {
                    go(
                        birthdayReminder(state, person)?.let { editReminder(it) }
                            ?: Screen(Page.Reminder, person.id, "birthday")
                    )
                }
                if (lines.size > 1)
                    MenuRow(
                        Glyph.Sim,
                        "SIM for calls",
                        when (line) {
                            "" -> "Same as other calls"
                            ASK -> "Ask each time"
                            else ->
                                lines.find { l -> l.key == line }
                                    ?.let { lineLabel(context, it) } ?: "Missing SIM"
                        },
                    ) {
                        open = "line"
                    }
                val keys = person.numbers.map(::addressKey).toSet()
                SwitchRow(
                    Glyph.BellOff,
                    "Mute messages",
                    "New texts arrive without an alert.",
                    state.prefs?.muted.orEmpty().containsAll(keys),
                ) { on ->
                    model.change { it.copy(muted = if (on) it.muted + keys else it.muted - keys) }
                }
                // Android applies a ringtone only to contacts in its own list.
                if (device)
                    MenuRow(Glyph.Tune, "Ringtone", ringtoneName(context, extra.ringtone)) {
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
                if (state.blocked != null)
                    MenuRow(
                        Glyph.Block,
                        if (blocked) "Unblock" else "Block",
                        if (blocked) "Calls and texts don’t reach you" else "Off",
                    ) {
                        if (blocked) model.block(person.numbers, false)
                        else open = "block"
                    }
            }
            Column {
                MenuRow(Glyph.Share, "Share contact", "") { open = "share" }
                if (twins.isNotEmpty())
                    MenuRow(
                        Glyph.Merge,
                        if (twins.size == 1) "Merge duplicate" else "Merge duplicates",
                        twins.take(3).joinToString(", ") { it.phone },
                    ) {
                        open = "merge"
                    }
                if (!device)
                    MenuRow(
                        Glyph.AddPerson,
                        "Copy to device contacts",
                        "Choose an account in Contacts",
                    ) {
                        deviceEditor(context, person)
                    }
                Row(
                    Modifier.fillMaxWidth()
                        .clickableRow { open = "delete" }
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(Glyph.Bin, null, tint = MaterialTheme.colorScheme.error)
                    Text("Delete contact", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)
                }
            }
            Text(
                when {
                    !device -> "Saved in Chirl on this device"
                    extra.account.isNotEmpty() -> "Saved in ${extra.account}"
                    else -> "Saved in this device’s contacts"
                },
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
        SpringButton(
            {
                if (device) deviceEditor(context, person)
                else go(Screen(Page.EditContact, person.id))
            },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp),
        ) {
            Icon(Glyph.Edit, null)
            Spacer(Modifier.width(8.dp))
            Text("Edit contact")
        }
    }
}

/** A device contact is kept, because other apps use it too. */
@Composable
internal fun MergeDialog(
    people: List<Person>,
    model: ConnectModel,
    /** Asks for write access when a device contact changes. */
    changing: (() -> Unit) -> Unit,
    dismiss: () -> Unit,
    done: (Person) -> Unit,
) {
    val keep = people.find { it.lookupUri != null } ?: people.first()
    val others = people.filter { it.id != keep.id }
    val shown = listOf(keep) + others.take(if (others.size > 4) 3 else 4)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Merge ${people.size} contacts?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                shown.forEach {
                    PersonLine(it, it.phone + if (it.lookupUri == null) ", kept in Chirl" else ", on this phone")
                }
                if (shown.size < people.size) Text("And ${people.size - shown.size} more")
                Text(
                    if (others.any { it.lookupUri != null })
                        "Android shows them as one contact and picks the name. Their numbers, notes and reminders stay."
                    else
                        "Chirl keeps ${keep.name} with the numbers, notes and reminders of all of them.",
                    Modifier.padding(top = 8.dp),
                )
                // Only numbers can be added to a contact of the phone, so say what does not come along.
                val lost =
                    if (keep.lookupUri == null) emptyList()
                    else
                        others.filter { it.lookupUri == null }.let { ours ->
                            listOfNotNull(
                                "email".takeIf { ours.any { it.email.isNotBlank() && it.email != keep.email } },
                                "company".takeIf { ours.any { it.company.isNotBlank() && it.company != keep.company } },
                                "birthday".takeIf { ours.any { it.birthday.isNotBlank() && it.birthday != keep.birthday } },
                                "photo".takeIf { ours.any { it.photo != null } },
                            )
                        }
                if (lost.isNotEmpty())
                    Text(
                        "Not kept from the Chirl contact: ${lost.joinToString(", ")}. Add it in Contacts first if you need it.",
                        Modifier.padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
            }
        },
        confirmButton = {
            TextButton({
                val work = { model.merge(keep, others, done) }
                dismiss()
                if (people.any { it.lookupUri != null }) changing(work) else work()
            }) {
                Text("Merge")
            }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun ChannelsScreen(state: AppState) {
    val context = LocalContext.current
    val lines = remember(state.grants) { app.chirl.sms.smsLines(context).map { it.label } }
    val video = remember(state.grants) { videoLines(context) }
    PageColumn {
        Panel(
            "SMS & MMS / " +
                if (lines.isEmpty()) "No SIM" else lines.joinToString(" or ")
        )
        fun state(on: Boolean, yes: String, no: String) = if (on) yes else no
        Channel("Video calls", state(video.isNotEmpty(), "Your SIM offers them. The other phone must support them too.", "Your SIM doesn’t offer them. Android shows this for each SIM."))
        Channel("RCS", "Unavailable. Android doesn’t let other apps use it, so texts go as SMS or MMS.")
        Channel(
            "WhatsApp",
            state(
                remember { context.hasWhatsApp() },
                "Open a conversation from contact details. History stays in WhatsApp.",
                "Not installed on this device.",
            ),
        )
    }
}

@Composable
private fun Channel(title: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionHead(title)
        Text(text)
    }
}

/** Moving contacts in and out, duplicates, and notes whose contact is gone. */
@Composable
internal fun ContactToolsScreen(state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var merging by remember { mutableStateOf<List<Person>?>(null) }
    var attach by remember { mutableStateOf<String?>(null) }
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
                    message =
                        if (exportCards(context, people, uri)) "Exported ${people.size} contacts"
                        else "Couldn’t write this file. Try another folder."
                }
        }
    val groups = remember(state.people) { duplicates(state.contacts) }
    val ids = remember(state.people) { state.contacts.map { it.id }.toSet() }
    val lost =
        if (state.grants[Access.Contacts] != Grant.Ready || state.people == Content.Loading) emptyMap()
        else
            (state.notes as? Content.Ready)?.value.orEmpty().filter { it.personId !in ids }
                .groupBy { it.personId }
    merging?.let { group ->
        MergeDialog(
            group,
            model,
            { work ->
                write {
                    if (it) work()
                    else message = "Allow Chirl to change contacts in Android settings first."
                }
            },
            { merging = null },
        ) {}
    }
    attach?.let { from ->
        PersonPicker(state, "Whose notes are these?", { attach = null }, typing = false, whole = true) {
            person,
            _ ->
            if (person != null) model.moveNotes(from, person.id)
            attach = null
        }
    }
    PageColumn {
        Column {
            MenuRow(Glyph.File, "Import contacts", "From a contact card file (.vcf)") {
                opener.launch(arrayOf(CARD_TYPE, "text/vcard", "text/directory"))
            }
            if (state.contacts.isNotEmpty())
                MenuRow(
                    Glyph.Save,
                    "Export contacts",
                    "The file isn’t encrypted. Private notes are left out.",
                ) {
                    saver.launch("contacts.vcf")
                }
        }
        (state.error ?: message)?.let { Text(it) }
        SectionHead("Duplicates")
        if (groups.isEmpty())
            Text("No duplicates found", color = MaterialTheme.colorScheme.onSurfaceVariant)
        else
            Column {
                groups.forEach { group ->
                    MenuRow(
                        Glyph.Merge,
                        group.map { it.name }.distinct().joinToString(", "),
                        "${group.size} contacts",
                    ) {
                        merging = group
                    }
                }
            }
        if (lost.isNotEmpty()) {
            SectionHead("Notes without a contact")
            Column {
                lost.forEach { (id, notes) ->
                    MenuRow(Glyph.Note, notes.first().text.take(80), "Choose who they belong to") {
                        attach = id
                    }
                }
            }
        }
    }
}

@Composable
internal fun ImportScreen(source: String, state: AppState, model: ConnectModel, go: (Screen) -> Unit) {
    val context = LocalContext.current
    var failed by remember { mutableStateOf(false) }
    val found by
        produceState<Pair<List<Person>, Map<String, ByteArray>>?>(null, source) {
            val cards = readCardFile(context, source.toUri())
            if (cards == null) failed = true else value = people(cards)
        }
    val all = found?.first
    when {
        failed -> {
            EmptyState(Art.Unplugged, "Couldn’t read this file")
            return
        }
        all == null -> {
            Loading()
            return
        }
        all.isEmpty() -> {
            EmptyState(Art.CardFile, "No contacts with a number in this file")
            return
        }
    }
    val fresh =
        remember(all, state.people) {
            val taken = state.contacts.flatMap { it.numbers }.map(::addressKey).toMutableSet()
            // A file can also list the same person twice.
            all.filter { p -> p.numbers.none { addressKey(it) in taken }.also { if (it) taken += p.numbers.map(::addressKey) } }
        }
    val ids = fresh.map { it.id }.toSet()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f)) {
            items(all, key = { it.id }) { person ->
                PersonLine(
                    // Its photo is not saved yet, so only initials can show.
                    person.copy(photo = null),
                    if (person.id in ids) person.numbers.joinToString(", ") else "Already saved",
                )
            }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text(
            "Saved privately in Chirl on this device",
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        SpringButton(
            {
                val photos = found?.second.orEmpty()
                val used = fresh.mapNotNull { it.photo }.toSet()
                model.addAll(fresh, photos.filterKeys { it in used }) {
                    go(fresh.singleOrNull()?.let { Screen(Page.Timeline, it.id) } ?: Screen(Page.Contacts))
                }
            },
            Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 48.dp),
            enabled = fresh.isNotEmpty() && !state.saving,
        ) {
            Text(
                when (fresh.size) {
                    0 -> "Nothing new to save"
                    1 -> "Save contact"
                    else -> "Save ${fresh.size} contacts"
                }
            )
        }
    }
}
