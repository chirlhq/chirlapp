package app.chirl

import androidx.compose.foundation.layout.FlowRow
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.launch

internal val avatarPalette =
    listOf(
        Color(0xFFC6E6D0),
        Color(0xFFFFE0B9),
        Color(0xFFB5E8DE),
        Color(0xFFFFD2DA),
        Color(0xFFC9E2FF),
    )

@Composable
fun ContactForm(
    onSave: (Person, ByteArray?) -> Unit,
    saving: Boolean,
    saveError: String?,
    onBack: () -> Unit,
    showBird: Boolean = true,
    initial: Person? = null,
    prefill: String = "",
) {
    var name by rememberSaveable { mutableStateOf(initial?.name ?: "") }
    var phone by rememberSaveable { mutableStateOf(initial?.phone ?: prefill) }
    var email by rememberSaveable { mutableStateOf(initial?.email ?: "") }
    var company by rememberSaveable { mutableStateOf(initial?.company ?: "") }
    var birthday by rememberSaveable { mutableStateOf(initial?.birthday ?: "") }
    var hue by rememberSaveable { mutableIntStateOf(initial?.hue ?: 0) }
    var others by rememberSaveable { mutableStateOf(initial?.otherNumbers.orEmpty()) }
    var photo by rememberSaveable { mutableStateOf(initial?.photo) }
    var bytes by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    var photoError by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null)
                scope.launch {
                    val small =
                        shrinkPhoto(ImageDecoder.createSource(context.contentResolver, uri))
                    photoError = small == null
                    if (small != null) {
                        photo = newPhotoKey()
                        bytes = small
                    }
                }
        }
    var attempted by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable {
        mutableStateOf(
            listOfNotNull(
                "email".takeIf { email.isNotBlank() },
                "company".takeIf { company.isNotBlank() },
                "birthday".takeIf { birthday.isNotBlank() },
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
            others != initial?.otherNumbers.orEmpty() ||
            photo != initial?.photo ||
            birthday != initial?.birthday.orEmpty()
    val phoneValid = validMobile(phone)
    val othersValid = others.all { it.isBlank() || validMobile(it) }
    val nameValid = name.isNotBlank()
    val emailValid =
        email.isBlank() || android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val nameFocus = remember { FocusRequester() }
    val emailFocus = remember { FocusRequester() }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val guard = LocalLeaveGuard.current
    UnsavedEdits(dirty || saving) { if (!saving) confirmDiscard = true }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(16.dp))
            Box {
                val picked = bytes
                val image =
                    remember(picked) {
                        picked?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                    }
                Box(
                    Modifier.clip(CircleShape)
                        .clickable(onClickLabel = "Choose a photo", role = Role.Button) {
                            picker.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        }
                        .semantics { contentDescription = "Contact photo" }
                ) {
                    if (image != null)
                        Image(
                            image,
                            null,
                            Modifier.size(84.dp),
                            contentScale = ContentScale.Crop,
                        )
                    else Face(Person("", name, "", hue = hue, photo = photo), 84.dp)
                }
                if (showBird)
                    Bird(Modifier.align(Alignment.BottomEnd).offset(x = 18.dp).size(38.dp))
            }
            Row {
                TextButton({
                    picker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }) {
                    Text(if (photo == null) "Add photo" else "Change photo")
                }
                if (photo != null)
                    TextButton({
                        photo = null
                        bytes = null
                    }) {
                        Text("Remove photo")
                    }
            }
            if (photoError)
                Text("Couldn’t read this photo.", color = MaterialTheme.colorScheme.error)
            // A photo covers the colour, so there is nothing to choose.
            if (photo == null) Row(
                Modifier.padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                avatarPalette.forEachIndexed { i, color ->
                    Box(
                        Modifier.size(48.dp)
                            .selectable(hue == i, role = Role.RadioButton) { hue = i }
                            .semantics { contentDescription = "Avatar color ${i + 1}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(32.dp)
                                .then(
                                    if (hue == i)
                                        Modifier.border(
                                            2.dp,
                                            MaterialTheme.colorScheme.primary,
                                            CircleShape,
                                        )
                                    else Modifier
                                )
                                .padding(4.dp)
                                .background(color, CircleShape)
                        )
                    }
                }
            }
            ConnectField(
                name,
                { name = it },
                "Full name",
                Modifier.fillMaxWidth(),
                error = attempted && !nameValid,
                errorText = if (attempted && !nameValid) "Enter a name" else null,
                imeAction = ImeAction.Next,
                focusRequester = nameFocus,
            )
            Spacer(Modifier.height(16.dp))
            ConnectField(
                phone,
                { phone = it },
                "Mobile number",
                Modifier.fillMaxWidth(),
                keyboardType = KeyboardType.Phone,
                imeAction = ImeAction.Next,
                error = attempted && !phoneValid,
                errorText = if (attempted && !phoneValid) "Check the mobile number" else null,
                focusRequester = focus,
            )
            others.forEachIndexed { i, value ->
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ConnectField(
                        value,
                        { v -> others = others.toMutableList().also { it[i] = v } },
                        "Another number",
                        Modifier.weight(1f),
                        keyboardType = KeyboardType.Phone,
                        error = attempted && value.isNotBlank() && !validMobile(value),
                        errorText =
                            if (attempted && value.isNotBlank() && !validMobile(value))
                                "Check this number"
                            else null,
                    )
                    SpringIconButton({ others = others.filterIndexed { n, _ -> n != i } }) {
                        Icon(Icons.Default.Close, "Remove this number")
                    }
                }
            }
            if (others.size < 8)
                QuickAction("Add number", Icons.Default.Phone, Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    others = others + ""
                }
            listOf(
                    Triple("email", "Add email", Icons.Default.Email),
                    Triple("company", "Add company", Icons.Default.Business),
                    Triple("birthday", "Add birthday", Icons.Default.Cake),
                )
                .forEach { (key, title, icon) ->
                    if (key in expanded) {
                        val value =
                            when (key) {
                                "email" -> email
                                "company" -> company
                                else -> birthday
                            }
                        ConnectField(
                            value,
                            { v ->
                                when (key) {
                                    "email" -> email = v
                                    "company" -> company = v
                                    else -> birthday = v
                                }
                            },
                            when (key) {
                                "email" -> "Email"
                                "company" -> "Company"
                                else -> "Birthday"
                            },
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            keyboardType =
                                if (key == "email") KeyboardType.Email else KeyboardType.Text,
                            focusRequester = if (key == "email") emailFocus else null,
                            error = key == "email" && attempted && !emailValid,
                            errorText =
                                if (key == "email" && attempted && !emailValid)
                                    "Check the email address"
                                else null,
                        )
                    } else
                        QuickAction(title, icon, Modifier.fillMaxWidth()) {
                            expanded = expanded + key
                        }
                }
            Text(
                "Saved privately in Chirl on this device",
                Modifier.padding(top = 14.dp, bottom = 18.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            saveError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        ActionTray {
            SpringButton(
                onClick = {
                    attempted = true
                    when {
                        !nameValid -> {
                            nameFocus.requestFocus()
                            keyboard?.show()
                        }
                        !phoneValid -> {
                            focus.requestFocus()
                            keyboard?.show()
                        }
                        !othersValid -> Unit
                        !emailValid -> {
                            emailFocus.requestFocus()
                            keyboard?.show()
                        }
                        else -> {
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
                            )
                        }
                    }
                },
                enabled = !saving,
                modifier = Modifier.heightIn(min = ACTION),
            ) {
                if (saving)
                    CircularProgressIndicator(
                        Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                    )
                else {
                    Icon(Icons.Default.Check, null)
                    Spacer(Modifier.width(10.dp))
                    Text(if (initial == null) "Save contact" else "Save changes")
                }
            }
        }
    }
    if (confirmDiscard)
        AlertDialog(
            onDismissRequest = {
                confirmDiscard = false
                guard.stay()
            },
            title = { Text("Discard contact?") },
            text = { Text("Your unsaved changes will be lost.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        onBack()
                    }
                ) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        confirmDiscard = false
                        guard.stay()
                    }
                ) {
                    Text("Keep editing")
                }
            },
        )
}

internal fun validMobile(raw: String): Boolean {
    val number = raw.trim()
    return number.matches(Regex("""[+]?[0-9() .-]+""")) && number.count(Char::isDigit) in 7..15
}

internal fun initials(name: String): String =
    name
        .trim()
        .split(Regex("\\s+"))
        .filter(String::isNotBlank)
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercase() }
        .joinToString("")

@Composable
fun ConnectField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    error: Boolean = false,
    errorText: String? = null,
    focusRequester: FocusRequester? = null,
) {
    Column(modifier) {
        OutlinedTextField(
            value,
            onValueChange,
            label = { Text(label) },
            modifier =
                Modifier.fillMaxWidth()
                    .then(
                        if (focusRequester != null) Modifier.focusRequester(focusRequester)
                        else Modifier
                    ),
            singleLine = true,
            isError = error,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
            shape = RoundedCornerShape(16.dp),
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    focusedLabelColor = MaterialTheme.colorScheme.primary,
                ),
        )
        if (errorText != null)
            Text(
                errorText,
                Modifier.padding(start = 8.dp, top = 6.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
    }
}

@Composable
fun QuickAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier.heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(
            label,
            Modifier.weight(1f).padding(start = 18.dp),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleMedium,
        )
        Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun SimSelector(
    availableLabels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (availableLabels.size > 1)
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            availableLabels.forEachIndexed { i, label ->
                FilterChip(selected == i, { onSelect(i) }, label = { Text(label) })
            }
        }
}

@Composable
fun ActionTray(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    // One row when everything fits, more rows with very large text.
    FlowRow(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
