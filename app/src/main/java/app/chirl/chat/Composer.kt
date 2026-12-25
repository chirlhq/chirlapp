package app.chirl.chat

import app.chirl.look.*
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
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
    /** The SIM that sends, when there are several. */
    from: String?,
    choose: (() -> Unit)?,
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
    // Kept by the model: choosing messages or leaving the chat takes this composer off the screen.
    val waiting by model.files.collectAsState()
    val photos = waiting[address].orEmpty()
    var emoji by rememberSaveable(number) { mutableStateOf(false) }
    // Also true when this screen opens again while the message is still being stored.
    val sending = address in state.sending
    var adding by remember(number) { mutableStateOf(false) }
    LaunchedEffect(sending) {
        // Photos that were sent are gone, also when another screen started the sending.
        if (!sending && photos.isNotEmpty())
            withContext(Dispatchers.IO) { photos.filterNot { File(it).exists() } }
                .let { gone -> if (gone.isNotEmpty()) model.attach(number) { it - gone.toSet() } }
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
                    model.attach(number) { it + kept.filterNotNull() }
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
    var tray by rememberSaveable(number) { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    if (sharing)
        PersonPicker(state, "Send a contact", { sharing = false }, typing = false, whole = true) { who, _ ->
            sharing = false
            tray = false
            if (who != null)
                scope.launch {
                    val card = runCatching { cardFile(context, who).path }.getOrNull()
                    if (card == null) report("Couldn’t prepare this contact. Your phone may be full.")
                    else model.attach(number) { it + card }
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
                            model.attach(number) { it - path }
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
            else android.telephony.SmsMessage.calculateLength(signed(field.text, state.prefs?.signature.orEmpty()), false)[0]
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
    val still = LocalReducedMotion.current
    AnimatedVisibility(
        tray,
        enter = if (still) EnterTransition.None else expandVertically(Springs.fold()) + fadeIn(),
        exit = if (still) ExitTransition.None else shrinkVertically(Springs.fold()) + fadeOut(),
    ) {
        Box(Modifier.padding(top = 8.dp)) {
            val room = !sending && !adding && photos.size < MAX_PHOTOS
            Joined(
                listOfNotNull(
                    Part("Photo", Glyph.Image, enabled = room) {
                        tray = false
                        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                    },
                    Part("Contact", Glyph.Person, enabled = room) { sharing = true },
                    Part("Emoji", Glyph.Smile) {
                        tray = false
                        emoji = true
                        keyboard?.hide()
                    },
                    choose?.let {
                        Part("SIM", Glyph.Sim, "Choose the SIM to send from") {
                            tray = false
                            it()
                        }
                    },
                ),
                main = -1,
                tall = true,
            )
        }
    }
    Row(
        Modifier.padding(top = 12.dp, bottom = 12.dp),
        Arrangement.spacedBy(6.dp),
        Alignment.Bottom,
    ) {
        Box(Modifier.height(60.dp), Alignment.Center) {
            CloseDot(
                {
                    tray = !tray
                    if (tray) emoji = false
                },
                if (tray) Glyph.Close else Glyph.Image,
                if (tray) "Close attachments" else "Add photos and more",
            )
        }
        TextField(
            field,
            ::edit,
            Modifier.weight(1f).heightIn(min = 60.dp).focusRequester(focus),
            enabled = state.drafts != null,
            // Disabling the field would drop focus and close the keyboard after every send.
            readOnly = sending,
            placeholder = {
                Text(
                    if (photos.isNotEmpty()) "Caption" else if (from != null) "Text from $from" else "Message",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            maxLines = 5,
            shape = Corners.Write,
            interactionSource = touches,
            trailingIcon = {
                if (emoji)
                    SpringIconButton({
                        emoji = false
                        keyboard?.show()
                    }) {
                        Icon(Glyph.Keys, "Keyboard")
                    }
                // Photos and groups go as multimedia, which can't be scheduled safely yet.
                else if (!group && photos.isEmpty())
                    SpringIconButton({ go(Screen(Page.Schedule, number)) }, enabled = !sending) { Icon(Glyph.Clock, "Schedule this text") }
            },
            colors =
                TextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainer,
                    unfocusedContainerColor = colors.surfaceContainer,
                    disabledContainerColor = colors.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
        )
        val ready = (field.text.isNotBlank() || photos.isNotEmpty()) && !sending && !adding
        fun send() = withLine { line ->
            val files = photos.map(::File)
            if ((files.isNotEmpty() || group) && !photosAllowed(context, line)) {
                report("The carrier for this SIM doesn’t support multimedia messages.")
                return@withLine
            }
            val words = field.text
            model.sendMessage(number, signed(words, state.prefs?.signature.orEmpty()), files, line, words) { saved ->
                if (saved) edit(TextFieldValue(""))
                else
                    report(
                        if (files.isEmpty()) "Couldn’t save this message. Your text is still here."
                        else "Couldn’t prepare these attachments. They are still here."
                    )
            }
        }
        val pressed = remember { MutableInteractionSource() }
        Surface(
            ::send,
            Modifier.size(60.dp).squish(pressed, .9f),
            enabled = ready,
            shape = Corners.Field,
            color = colors.primary,
            contentColor = colors.onPrimary,
            interactionSource = pressed,
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (sending && photos.isNotEmpty()) CircularProgressIndicator(Modifier.size(22.dp), colors.onPrimary, strokeWidth = 2.dp)
                else Icon(Glyph.Send, "Send", Modifier.alpha(if (ready) 1f else .6f))
            }
        }
    }
    if (emoji) EmojiPanel { if (!sending) edit(field.insert(it)) }
}

/** The text with the person's signature under it. A photo without words stays without. */
internal fun signed(text: String, signature: String) =
    if (signature.isBlank() || text.isBlank()) text else text.trimEnd() + "\n" + signature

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
