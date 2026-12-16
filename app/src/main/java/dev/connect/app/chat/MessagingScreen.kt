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

private fun AppState.owner(number: String) =
    contacts.singleOrNull { p -> p.numbers.any { matchNumber(it, number) } }

@Composable
fun MessagingScreen(
    route: Screen,
    state: AppState,
    go: (Screen) -> Unit,
    edit: (String, String) -> Unit,
    back: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val number = route.id.orEmpty()
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        if (state.draftError)
            Text("Draft storage unavailable. Keep this screen open.", color = colors.error)
        when (route.page) {
            Page.Messages -> {
                LazyColumn(Modifier.weight(1f)) {
                    item {
                        Text(
                            "Drafts",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    items(state.drafts.orEmpty(), key = { it.number }) { draft ->
                        MenuRow(
                            Icons.Outlined.Edit,
                            state.owner(draft.number)?.name ?: draft.number,
                            draft.body.take(70),
                        ) {
                            go(Screen(Page.Chat, draft.number))
                        }
                    }
                    item {
                        Text(
                            "Your message history stays in your SMS app. Connect keeps text drafts on this device.",
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                    item {
                        TextButton({
                            launchExternal(
                                context,
                                android.content.Intent.makeMainSelectorActivity(
                                    android.content.Intent.ACTION_MAIN,
                                    android.content.Intent.CATEGORY_APP_MESSAGING,
                                ),
                            )
                        }) {
                            Text("Open SMS app")
                        }
                    }
                }
                SpringButton(
                    { go(Screen(Page.NewMessage)) },
                    Modifier.fillMaxWidth().padding(vertical = 12.dp).height(56.dp),
                ) {
                    Icon(Icons.Outlined.Edit, null)
                    Spacer(Modifier.width(8.dp))
                    Text("New message")
                }
            }
            Page.NewMessage -> {
                var query by remember { mutableStateOf(number) }
                ConnectField(query, { query = it }, "Name or number", Modifier.fillMaxWidth())
                val address = query.trim()
                LazyColumn {
                    if (
                        address.matches(Regex("[+]?[0-9 ()-]+")) &&
                            address.count(Char::isDigit) >= 3
                    )
                        item {
                            MenuRow(Icons.Outlined.ChatBubbleOutline, "Write message", address) {
                                go(Screen(Page.Chat, address))
                            }
                        }
                    state.contacts.forEach { p ->
                        items(
                            p.numbers.filter {
                                p.name.contains(address, true) || it.contains(address)
                            }
                        ) { n ->
                            MenuRow(Icons.Outlined.Person, p.name, n) { go(Screen(Page.Chat, n)) }
                        }
                    }
                }
            }
            Page.Chat -> {
                val person = state.owner(number)
                val body = state.drafts?.find { it.number == number }?.body.orEmpty()
                var photo by remember(number) { mutableStateOf<Uri?>(null) }
                var failed by remember { mutableStateOf(false) }
                var video by remember { mutableStateOf(false) }
                val picker =
                    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
                        if (it != null) photo = it
                    }
                if (video)
                    AlertDialog(
                        onDismissRequest = { video = false },
                        title = { Text("Open WhatsApp?") },
                        text = { Text("Start the video call from the WhatsApp conversation.") },
                        confirmButton = {
                            TextButton({
                                video = false
                                videoHandoff(context, number)
                            }) {
                                Text("Continue")
                            }
                        },
                        dismissButton = { TextButton({ video = false }) { Text("Cancel") } },
                    )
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
                    SpringIconButton({ video = true }) { Icon(Icons.Outlined.Videocam, "Video call") }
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
            else -> Unit
        }
    }
}
