package app.chirl

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.chirl.look.*
import app.chirl.model.AccountOptions
import app.chirl.model.ContactTarget
import app.chirl.phone.ASK
import app.chirl.phone.LineChoices
import app.chirl.phone.accounts
import app.chirl.phone.key
import app.chirl.phone.lineLabel
import java.util.UUID
import kotlinx.coroutines.launch

/** What Chirl keeps beside a new contact. No other app sees it. */
data class Beside(
    /** SIM for calls, or empty for the same as other calls. */
    val line: String = "",
    val note: String = "",
)

private const val NUMBERS = 8

@Composable
fun ContactForm(
    onSave: (Person, ByteArray?, Beside) -> Unit,
    saving: Boolean,
    saveError: String?,
    onBack: () -> Unit,
    initial: Person? = null,
    /** A number that came from somewhere else: the first of a new contact, or one more of [initial]. */
    prefill: String = "",
    /** Where a new contact is saved. Null when editing an existing Chirl contact or in isolated tests. */
    saveTo: ContactTarget? = null,
    accounts: AccountOptions = AccountOptions(),
    onPickSaveTo: ((ContactTarget) -> Unit)? = null,
) {
    val before = initial?.otherNumbers.orEmpty()
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var phone by rememberSaveable { mutableStateOf(initial?.phone ?: prefill) }
    var email by rememberSaveable { mutableStateOf(initial?.email ?: "") }
    var company by rememberSaveable { mutableStateOf(initial?.company ?: "") }
    var birthday by rememberSaveable { mutableStateOf(initial?.birthday ?: "") }
    var hue by rememberSaveable { mutableIntStateOf(initial?.hue ?: 0) }
    var others by rememberSaveable {
        mutableStateOf(if (initial == null || prefill.isBlank() || initial.numbers.any { matchNumber(it, prefill) }) before else before + prefill)
    }
    var photo by rememberSaveable { mutableStateOf(initial?.photo) }
    var bytes by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    var line by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var photoError by remember { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null)
                scope.launch {
                    val small = shrinkPhoto(ImageDecoder.createSource(context.contentResolver, uri))
                    photoError = small == null
                    if (small != null) {
                        photo = newPhotoKey()
                        bytes = small
                    }
                }
        }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable {
        mutableStateOf(
            listOfNotNull(
                "email".takeIf { email.isNotBlank() },
                "birthday".takeIf { birthday.isNotBlank() },
                "company".takeIf { company.isNotBlank() },
            )
        )
    }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val dirty =
        hue != (initial?.hue ?: 0) ||
            name != initial?.name.orEmpty() ||
            phone != (initial?.phone ?: prefill) ||
            email != initial?.email.orEmpty() ||
            company != initial?.company.orEmpty() ||
            others != before ||
            photo != initial?.photo ||
            birthday != initial?.birthday.orEmpty() ||
            line.isNotEmpty() ||
            note.isNotBlank()
    val emailValid = email.isBlank() || Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val nameFocus = remember { FocusRequester() }
    val phoneFocus = remember { FocusRequester() }
    val emailFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val guard = LocalLeaveGuard.current
    UnsavedEdits(dirty || saving) { if (!saving) confirmDiscard = true }
    // A field that was just added is the one to write in.
    var added by remember { mutableStateOf("") }
    @Composable
    fun Modifier.asked(key: String, focus: FocusRequester = remember { FocusRequester() }): Modifier {
        LaunchedEffect(Unit) {
            if (added == key) {
                added = ""
                focus.requestFocus()
            }
        }
        return focusRequester(focus)
    }

    fun save() {
        attempted = true
        val wrong =
            when {
                name.isBlank() -> nameFocus
                !validMobile(phone) -> phoneFocus
                others.any { it.isNotBlank() && !validMobile(it) } -> return
                !emailValid -> emailFocus
                else -> null
            }
        if (wrong != null) {
            wrong.requestFocus()
            keyboard?.show()
            return
        }
        focusManager.clearFocus()
        keyboard?.hide()
        onSave(
            Person(
                initial?.id ?: UUID.randomUUID().toString(),
                name.trim(),
                phone.trim(),
                email.trim(),
                company.trim(),
                birthday.trim(),
                hue,
                others.map(String::trim).filter(String::isNotEmpty),
                photo = photo,
            ),
            bytes,
            Beside(line, note.trim()),
        )
    }

    when (sheet) {
        "colour" ->
            ChirlSheet("Pick a colour", { sheet = "" }) {
                Colours(name, hue) {
                    hue = it
                    sheet = ""
                }
            }
        "line" ->
            ChirlSheet("Call from", { sheet = "" }) {
                LineChoices(line, "" to "Same as other calls") {
                    line = it
                    sheet = ""
                }
            }
        "note" ->
            ChirlSheet("Note", { sheet = "" }, "Only you see this.") {
                WordsBox("What to remember", note, { note = it })
                BigButton("Done", icon = Glyph.Check) { sheet = "" }
            }
        "saveTo" ->
            SaveToSheet(saveTo, accounts, includeChirl = true, close = { sheet = "" }) {
                onPickSaveTo?.invoke(it)
                sheet = ""
            }
    }

    FootPage({
        saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        BigButton(if (saving) "Saving" else if (initial == null) "Save contact" else "Save changes", enabled = !saving, icon = Glyph.Check, tap = ::save)
    }) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 18.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
            val picked = bytes
            val image = remember(picked) { picked?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
            val size = if (cramped()) 72.dp else 96.dp
            Box(
                Modifier.clip(Corners.Bar)
                    .clickable(onClickLabel = "Choose a photo", role = Role.Button, onClick = pick)
                    .semantics { contentDescription = "Contact photo" }
            ) {
                if (image != null) Image(image, null, Modifier.size(size).clip(Corners.Bar), contentScale = ContentScale.Crop)
                else Face(Person("", name, "", hue = hue, photo = photo), size)
            }
            Column {
                QuietButton(if (photo == null) "Add photo" else "Change photo", icon = Glyph.Image, tap = pick)
                // A photo covers the colour, and synced/device contacts use a colour derived from their id.
                if (photo == null && (saveTo == null || saveTo is ContactTarget.Chirl))
                    WordLink("Or pick a colour", Glyph.Palette) { sheet = "colour" }
                else if (photo != null)
                    WordLink("Remove photo", Glyph.Close) {
                        photo = null
                        bytes = null
                    }
            }
        }
        if (photoError) Text("Couldn’t read this photo.", Modifier.padding(start = 4.dp, bottom = 12.dp), color = MaterialTheme.colorScheme.error)
        val next = KeyboardOptions(imeAction = ImeAction.Next)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FieldBox(
                Glyph.Person, "Name", name, { name = it }, Modifier.focusRequester(nameFocus),
                "Enter a name".takeIf { attempted && name.isBlank() },
                next.copy(capitalization = KeyboardCapitalization.Words),
            )
            FieldBox(
                Glyph.Phone, "Number", phone, { phone = it }, Modifier.focusRequester(phoneFocus),
                "Check this number".takeIf { attempted && !validMobile(phone) },
                next.copy(keyboardType = KeyboardType.Phone),
            )
            others.forEachIndexed { i, value ->
                FieldBox(
                    Glyph.Phone, "Another number", value, { v -> others = others.toMutableList().also { it[i] = v } }, Modifier.asked("number"),
                    "Check this number".takeIf { attempted && value.isNotBlank() && !validMobile(value) },
                    next.copy(keyboardType = KeyboardType.Phone),
                    trail = {
                        SpringIconButton({ others = others.filterIndexed { n, _ -> n != i } }, Modifier.padding(end = 8.dp)) { Icon(Glyph.Close, "Remove this number") }
                    },
                )
            }
            if ("email" in expanded)
                FieldBox(
                    Glyph.Mail, "Email", email, { email = it }, Modifier.asked("email", emailFocus),
                    "Check the email address".takeIf { attempted && !emailValid },
                    next.copy(keyboardType = KeyboardType.Email),
                )
            if ("birthday" in expanded) FieldBox(Glyph.Cake, "Birthday, such as 12 March", birthday, { birthday = it }, Modifier.asked("birthday"), options = next)
            if ("company" in expanded)
                FieldBox(Glyph.Shop, "Company", company, { company = it }, Modifier.asked("company"), options = next.copy(capitalization = KeyboardCapitalization.Words))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                @Composable
                fun Add(label: String, key: String, act: () -> Unit) =
                    QuietButton(label, icon = Glyph.Plus, says = "Add ${label.lowercase()}") {
                        added = key
                        act()
                    }
                if (others.size < NUMBERS) Add("Number", "number") { others = others + "" }
                listOf("Email", "Birthday", "Company").forEach { label ->
                    val key = label.lowercase()
                    if (key !in expanded) Add(label, key) { expanded = expanded + key }
                }
            }
        }
        if (initial == null) {
            if (saveTo != null && onPickSaveTo != null) {
                SaveToRow(saveTo) { sheet = "saveTo" }
            }
            val sims = remember { accounts(context).map { it.key to lineLabel(context, it) } }
            SectionHead("Only in Chirl", Modifier.padding(top = 4.dp))
            if (sims.size > 1)
                KnownRow(
                    Glyph.Sim,
                    "Call from",
                    if (line.isEmpty()) "Same as other calls" else if (line == ASK) "Ask each time" else sims.find { it.first == line }?.second ?: "Missing SIM",
                    trail = { Onward() },
                ) {
                    sheet = "line"
                }
            KnownRow(Glyph.Note, "Note", note.trim().ifEmpty { "Nothing yet" }, trail = { Onward() }) { sheet = "note" }
        }
        Footnote(saveTo?.footnote(withNotes = true) ?: "Saved privately on this phone.")
    }
    if (confirmDiscard)
        ChirlDialog(
            if (initial == null) "Discard contact?" else "Discard changes?",
            "Discard",
            "Keep editing",
            cancel = {
                confirmDiscard = false
                guard.stay()
            },
            text = { Text("What you changed is not saved.") },
        ) {
            confirmDiscard = false
            onBack()
        }
}

/** The colours a person can have, each on the face it would give them. */
@Composable
private fun Colours(name: String, hue: Int, choose: (Int) -> Unit) =
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        hues().forEachIndexed { i, colour ->
            Box(
                Modifier.clip(Corners.Note)
                    .then(if (hue == i) Modifier.background(MaterialTheme.colorScheme.surfaceContainer).border(2.dp, MaterialTheme.colorScheme.primary, Corners.Note) else Modifier)
                    .selectable(hue == i, role = Role.RadioButton) { choose(i) }
                    .semantics { contentDescription = "Colour ${i + 1}" }
                    .padding(12.dp)
            ) {
                // A face without a name has no colour yet, so the colour itself stands there.
                if (name.isBlank()) Box(Modifier.size(64.dp).background(colour.shape, Corners.Row))
                else Face(Person("", name, "", hue = i), 64.dp)
            }
        }
    }

internal fun validMobile(raw: String): Boolean {
    val number = raw.trim()
    return number.matches(Regex("""[+]?[0-9() .-]+""")) && number.count(Char::isDigit) in 3..15
}

internal fun initials(name: String): String =
    name
        .trim()
        .split(Regex("\\s+"))
        .filter(String::isNotBlank)
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercase() }
        .joinToString("")
