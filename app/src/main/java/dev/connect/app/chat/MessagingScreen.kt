package dev.connect.app.chat

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.connect.app.*
import dev.connect.app.phone.placeVoiceCall
import dev.connect.app.sms.TRASH_DAYS
import kotlinx.coroutines.launch

internal fun AppState.owner(number: String) =
    contacts.singleOrNull { p -> p.numbers.any { matchNumber(it, number) } }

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
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf<Pair<List<Interaction>, () -> Unit>?>(null) }
    fun show(text: String, undo: List<String> = emptyList()) {
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            val result =
                snackbars.showSnackbar(
                    text,
                    if (undo.isEmpty()) null else "Undo",
                    duration = if (undo.isEmpty()) SnackbarDuration.Short else SnackbarDuration.Long,
                )
            if (result == SnackbarResult.ActionPerformed) model.restoreTrash(undo, ::show)
        }
    }
    fun offer(text: String, undo: () -> Unit) {
        scope.launch {
            snackbars.currentSnackbarData?.dismiss()
            if (
                snackbars.showSnackbar(text, "Undo", duration = SnackbarDuration.Long) ==
                    SnackbarResult.ActionPerformed
            )
                undo()
        }
    }
    val sweep: (List<Interaction>) -> Unit = { model.moveToTrash(it, ::show) }
    /** [accepted] runs once the person has agreed, so Cancel keeps their selection. */
    fun trash(events: List<Interaction>, accepted: () -> Unit) {
        // One message can be undone at a glance. More than one is worth a question.
        if (events.size == 1) {
            accepted()
            model.moveToTrash(events, ::show)
        } else asking = events to accepted
    }
    asking?.let { (events, accepted) ->
        AlertDialog(
            onDismissRequest = { asking = null },
            title = { Text("Move ${events.size} messages to Trash?") },
            text = { Text("You can restore them for $TRASH_DAYS days.") },
            confirmButton = {
                TextButton({
                    asking = null
                    accepted()
                    model.moveToTrash(events, ::show)
                }) {
                    Text("Move to Trash")
                }
            },
            dismissButton = { TextButton({ asking = null }) { Text("Cancel") } },
        )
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
            Page.Messages -> Inbox(state, go, model, covering, ::trash, ::offer, sweep)
            Page.Trash -> TrashList(state, model, ::show)
            Page.Codes -> CodesList(state, go, ::trash)
            Page.Archived -> 
                Inbox(state, go, model, covering, ::trash, ::offer, sweep, archive = true)
            Page.NewMessage -> NewMessage(number, state, model, go)
            Page.Chat ->
                if (state.grants[Access.Sms] == Grant.Ready) 
                    Thread(number, state, go, model, back, ::trash)
                else Handoff(number, state, go, model::editDraft, back)
            else -> Unit
        }
    }
        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp))
    }
}

/** Used while another app handles texts. Connect keeps the draft and that app sends it. */
@Composable
private fun ColumnScope.Handoff(
    number: String,
    state: AppState,
    go: (Screen) -> Unit,
    edit: (String, String) -> Unit,
    back: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val person = state.owner(number)
    val body = state.drafts?.find { it.number == number }?.body.orEmpty()
    var photo by remember(number) { mutableStateOf<Uri?>(null) }
    var failed by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
            if (it != null) photo = it
        }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SpringIconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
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
            Icon(Icons.Outlined.Call, "Call")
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
            Icon(Icons.Outlined.AddPhotoAlternate, "Attach photo")
        }
        TextField(
            body,
            { edit(number, it) },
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
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Review in SMS app")
        }
    }
}
