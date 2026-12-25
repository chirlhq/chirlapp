package app.chirl.chat

import app.chirl.look.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.chirl.*
import app.chirl.phone.placeVoiceCall
import app.chirl.sms.TRASH_DAYS
import kotlinx.coroutines.launch

internal fun AppState.owner(number: String) =
    directory.owner(number)

internal fun AppState.names(numbers: List<String>) =
    numbers.joinToString(", ") { owner(it)?.name ?: it }

@Composable
fun MessagingScreen(
    route: Screen,
    state: AppState,
    go: (Screen) -> Unit,
    model: ConnectModel,
    back: () -> Unit,
    covering: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val number = route.id.orEmpty()
    /** [accepted] runs as the messages go. Trash keeps them, and the notice offers Undo. */
    fun trash(events: List<Interaction>, accepted: () -> Unit) {
        accepted()
        model.moveToTrash(events)
    }
    Box(Modifier.fillMaxSize().imePadding()) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        state.moving?.let { (done, total) ->
            LinearProgressIndicator(
                { done.toFloat() / maxOf(total, 1) },
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
            )
            Text("Moving to Trash", style = MaterialTheme.typography.bodySmall)
        }
        if (state.restoring) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
            Text("Restoring", style = MaterialTheme.typography.bodySmall)
        }
        if (state.draftError)
            Text("Draft storage unavailable. Keep this screen open.", color = colors.error)
        when (route.page) {
            Page.Messages -> Inbox(state, go, model, covering, ::trash)
            Page.Trash -> TrashList(state, model)
            Page.Codes -> CodesList(state, go, ::trash)
            Page.Starred -> StarredList(state, go, model)
            Page.Archived -> 
                Inbox(state, go, model, covering, ::trash, archive = true)
            Page.NewMessage -> NewMessage(number, state, model, go)
            Page.Chat ->
                if (state.grants[Access.Sms] == Grant.Ready) 
                    Thread(number, state, go, model, back, ::trash, route.item)
                else Handoff(number, state, go, model, back)
            else -> Unit
        }
    }
    }
}

/** Used while another app handles texts. Connect keeps the draft and that app sends it. */
@Composable
private fun ColumnScope.Handoff(
    number: String,
    state: AppState,
    go: (Screen) -> Unit,
    model: ConnectModel,
    back: () -> Unit,
) {
    val edit = model::editDraft
    val draft = model::draft
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val person = state.owner(number)
    // The field keeps its own text, so the cursor never jumps while the draft is saved.
    val loaded = state.drafts != null
    var body by rememberSaveable(number, loaded) { mutableStateOf(draft(number)) }
    var photo by rememberSaveable(number) { mutableStateOf<Uri?>(null) }
    var failed by remember { mutableStateOf(false) }
    // What another app shared goes along. The other SMS app takes one at a time.
    val shared by model.files.collectAsState()
    val first = shared[addressKey(number)]?.firstOrNull()
    LaunchedEffect(first) {
        if (first == null) return@LaunchedEffect
        photo = app.chirl.sms.shareable(context, java.io.File(first))
        if (shared[addressKey(number)].orEmpty().size > 1) model.notices.fail("Your SMS app takes one attachment at a time")
        model.attach(number) { emptyList() }
    }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
            if (it != null) photo = it
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
        BackButton(back)
        TextButton(
            {
                go(
                    person?.let { Screen(Page.Timeline, it.id) }
                        ?: Screen(Page.Unknown, number)
                )
            },
            Modifier.weight(1f),
        ) {
            Text(
                person?.name ?: number,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
        }
        SpringIconButton({ placeVoiceCall(context, number) }) {
            Icon(Glyph.Phone, "Call")
        }
        VideoButton(person, number)
    }
    Spacer(Modifier.weight(1f))
    Text(
        if (failed) "Couldn’t open an SMS app. Your text is still here."
        else if (photo != null)
            "Check the recipient and photo in your SMS app. Only text is saved here."
        else
            "Review and send in your SMS app. This draft stays here until you clear it.",
        style = MaterialTheme.typography.bodySmall,
        color = if (failed) colors.error else colors.onSurfaceVariant,
        modifier = Modifier.padding(12.dp),
    )
    if (photo != null) TextButton({ photo = null }) { Text("Remove photo") }
    Row(
        Modifier.padding(bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpringIconButton({ picker.launch("image/*") }) {
            Icon(Glyph.Image, "Attach photo")
        }
        TextField(
            body,
            {
                body = it
                edit(number, it)
            },
            Modifier.weight(1f),
            enabled = state.drafts != null,
            placeholder = { Text("Message") },
            maxLines = 4,
            shape = RoundedCornerShape(26.dp),
            colors =
                TextFieldDefaults.colors(
                    focusedIndicatorColor =
                        androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor =
                        androidx.compose.ui.graphics.Color.Transparent,
                ),
        )
        Spacer(Modifier.width(6.dp))
        SpringFilledIconButton(
            { failed = !reviewMessage(context, number, body, photo) },
            enabled = body.isNotBlank() || photo != null,
        ) {
            Icon(Glyph.Open, "Review in SMS app")
        }
    }
}
