package app.chirl.chat

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import app.chirl.*
import app.chirl.sms.MAX_PHOTOS
import app.chirl.sms.keepPhoto
import app.chirl.sms.photosAllowed
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Replaces the selected text, or inserts at the cursor. */
internal fun TextFieldValue.insert(value: String): TextFieldValue {
    val start = selection.min
    return copy(
        text = text.replaceRange(start, selection.max, value),
        selection = TextRange(start + value.length),
        composition = null,
    )
}

@Composable
internal fun Composer(
    number: String,
    state: AppState,
    model: ConnectModel,
    go: (Screen) -> Unit,
    /** A group only works as a multimedia message. */
    group: Boolean,
    withLine: ((Int) -> Unit) -> Unit,
    report: (String?) -> Unit,
    line: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    val address = remember(number) { addressKey(number) }
    val body = state.drafts?.find { addressKey(it.number) == address }?.body.orEmpty()
    var field by
        rememberSaveable(number, stateSaver = TextFieldValue.Saver) {
            mutableStateOf(TextFieldValue(body, TextRange(body.length)))
        }
    LaunchedEffect(body) {
        // Typing is ahead of the screen state, so compare with the newest draft.
        val draft = model.draft(number)
        if (draft != field.text) field = TextFieldValue(draft, TextRange(draft.length))
    }
    var photos by rememberSaveable(number) { mutableStateOf(emptyList<String>()) }
    var emoji by rememberSaveable(number) { mutableStateOf(false) }
    // Also true when this screen opens again while the message is still being stored.
    val sending = address in state.sending
    var adding by remember(number) { mutableStateOf(false) }
    LaunchedEffect(sending) {
        // Photos that were sent are gone, also when another screen started the sending.
        if (!sending && photos.isNotEmpty())
            photos = withContext(Dispatchers.IO) { photos.filter { File(it).exists() } }
    }
    val picker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)
        ) { picked ->
            if (picked.isNotEmpty())
                scope.launch {
                    adding = true
                    report(null)
                    val room = MAX_PHOTOS - photos.size
                    val kept = picked.take(room).map { keepPhoto(context, it)?.path }
                    photos = photos + kept.filterNotNull()
                    adding = false
                    if (null in kept) report("Couldn’t read one of these photos.")
                    else if (picked.size > room) report("You can send up to $MAX_PHOTOS photos.")
                    // Back from the photo picker, ready to write a caption.
                    runCatching { focus.requestFocus() }
                }
        }
    fun edit(next: TextFieldValue) {
        val changed = next.text != field.text
        field = next
        if (changed) model.editDraft(number, next.text)
    }
    val arrived by model.files.collectAsState()
    LaunchedEffect(arrived[address]) {
        val files = arrived[address] ?: return@LaunchedEffect
        photos = (photos + files).distinct().take(MAX_PHOTOS)
        model.takeFiles(number)
    }
    var tray by rememberSaveable(number) { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    if (sharing)
        PersonPicker(state, "Send a contact", { sharing = false }, typing = false, whole = true) { who, _ ->
            sharing = false
            tray = false
            if (who != null)
                scope.launch {
                    if (photos.size < MAX_PHOTOS)
                        photos = photos + cardFile(context, who).path
                    else report("You can send up to $MAX_PHOTOS attachments.")
                }
        }
    val touches = remember { MutableInteractionSource() }
    LaunchedEffect(touches) {
        touches.interactions.collect { if (it is PressInteraction.Press) emoji = false }
    }
    BackHandler(emoji || tray) {
        emoji = false
        tray = false
    }

    if (photos.isNotEmpty() || adding)
        Row(
            Modifier.padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            photos.forEach { path ->
                key(path) {
                    PickedPhoto(File(path)) {
                        if (!sending) {
                            photos = photos - path
                            File(path).delete()
                        }
                    }
                }
            }
            if (adding) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    val parts =
        remember(field.text) {
            if (field.text.length < 60) 1
            else android.telephony.SmsMessage.calculateLength(field.text, false)[0]
        }
    val hint =
        when {
            photos.any { it.endsWith(".vcf") } ->
                "Sends as a multimedia message (MMS). Your carrier may charge."
            photos.isNotEmpty() ->
                "Sends as a photo message (MMS), made smaller to fit. Your carrier may charge."
            group && field.text.isNotEmpty() ->
                "Everyone gets this as one group message (MMS). Your carrier may charge."
            parts > 1 -> "Sends as $parts texts"
            else -> null
        }
    if (hint != null)
        Text(
            hint,
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    if (tray)
        Surface(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceContainer,
        ) {
            Row(Modifier.padding(8.dp)) {
                val room = !sending && !adding && photos.size < MAX_PHOTOS
                TrayItem(Icons.Outlined.Image, "Photo", room) {
                    tray = false
                    picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                }
                TrayItem(Icons.Outlined.Person, "Contact", room) { sharing = true }
                // Photos and groups go as multimedia, which can't be scheduled safely yet.
                if (!group)
                    TrayItem(Icons.Outlined.Schedule, "Schedule", !sending && photos.isEmpty()) {
                        tray = false
                        go(Screen(Page.Schedule, number))
                    }
            }
        }
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            field,
            ::edit,
            Modifier.weight(1f).focusRequester(focus),
            enabled = state.drafts != null,
            // Disabling the field would drop focus and close the keyboard after every send.
            readOnly = sending,
            placeholder = { Text(if (photos.isEmpty()) "Message" else "Caption") },
            maxLines = 5,
            shape = RoundedCornerShape(26.dp),
            interactionSource = touches,
            leadingIcon = {
                SpringIconButton(
                    {
                        tray = !tray
                        if (tray) emoji = false
                    }
                ) {
                    Icon(
                        if (tray) Icons.Outlined.Close else Icons.Outlined.Add,
                        if (tray) "Close attachments" else "Attach",
                    )
                }
            },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    line()
                    SpringIconButton({
                        emoji = !emoji
                        if (emoji) keyboard?.hide() else keyboard?.show()
                    }) {
                        Icon(
                            if (emoji) Icons.Outlined.Keyboard else Icons.Outlined.EmojiEmotions,
                            if (emoji) "Keyboard" else "Emoji",
                        )
                    }
                }
            },
            colors =
                TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
        )
        Spacer(Modifier.width(6.dp))
        SpringFilledIconButton(
            {
                if (!sending)
                    withLine { line ->
                        val files = photos.map(::File)
                        if ((files.isNotEmpty() || group) && !photosAllowed(context, line)) {
                            report("The carrier for this SIM doesn’t support multimedia messages.")
                            return@withLine
                        }
                        model.sendMessage(number, field.text, files, line) { saved ->
                            if (saved) {
                                photos = emptyList()
                                edit(TextFieldValue(""))
                            } else
                                report(
                                    if (files.isEmpty())
                                        "Couldn’t save this message. Your text is still here."
                                    else "Couldn’t prepare these attachments. They are still here."
                                )
                        }
                    }
            },
            Modifier.size(ACTION),
            enabled = (field.text.isNotBlank() || photos.isNotEmpty()) && !sending && !adding,
        ) {
            if (sending && photos.isNotEmpty())
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else Icon(Icons.AutoMirrored.Outlined.Send, "Send")
        }
    }
    if (emoji) EmojiPanel { if (!sending) edit(field.insert(it)) }
}

@Composable
private fun RowScope.TrayItem(icon: ImageVector, label: String, enabled: Boolean, click: () -> Unit) {
    TextButton(
        click,
        Modifier.weight(1f).heightIn(min = 48.dp),
        enabled,
        colors =
            ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, maxLines = 1)
    }
}

@Composable
private fun EmojiPanel(pick: (String) -> Unit) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    val current by rememberUpdatedState(pick)
    key(dark) {
        AndroidView(
            factory = { base ->
                // The picker follows the system theme, but Connect has its own setting.
                val config = Configuration(base.resources.configuration)
                config.uiMode =
                    (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                        if (dark) Configuration.UI_MODE_NIGHT_YES
                        else Configuration.UI_MODE_NIGHT_NO
                val themed = ContextThemeWrapper(base, app.chirl.R.style.EmojiTheme)
                themed.applyOverrideConfiguration(config)
                EmojiPickerView(themed).apply {
                    emojiGridColumns = 8
                    setOnEmojiPickedListener { current(it.emoji) }
                }
            },
            modifier = Modifier.fillMaxWidth().height(300.dp),
        )
    }
}
