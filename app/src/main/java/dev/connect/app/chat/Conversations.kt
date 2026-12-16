package dev.connect.app.chat

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.connect.app.*
import dev.connect.app.art.Art
import dev.connect.app.art.EmptyState
import dev.connect.app.phone.placeVoiceCall
import dev.connect.app.sms.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.Inbox(
    state: AppState,
    go: (Screen) -> Unit,
    model: ConnectModel,
    /** Tells the app to make room for the selection bars. */
    covering: (Boolean) -> Unit,
    trash: (List<Interaction>, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val access = state.grants[Access.Sms]
    val drafts = state.drafts.orEmpty()
    val known = remember(state.conversations) { state.conversations.map { it.address }.toSet() }
    val draftOnly = drafts.filter { addressKey(it.number) !in known }
    val handled = access == Grant.Ready
    val picked = rememberSaveable(saver = Selection.Saver) { Selection() }
    val selected = state.conversations.filter { it.address in picked.ids }
    val selecting = picked.active && handled
    LaunchedEffect(selecting) { covering(selecting) }
    DisposableEffect(Unit) { onDispose { covering(false) } }
    BackHandler(selecting) { picked.close() }
    if (selecting)
        SelectionTop(selected.size, state.conversations.size, picked::close) { all ->
            picked.choose(if (all) state.conversations.map { it.address } else emptyList())
        }
    ListWithAction(
        "New message",
        Icons.Outlined.Edit,
        { go(Screen(Page.NewMessage)) },
        show = !selecting,
    ) { room ->
    LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
        if (handled && !selecting)
            item {
                Surface(
                    onClick = { go(Screen(Page.Search)) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Search, null)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "Search people, calls, messages",
                            Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        SpringIconButton({ go(Screen(Page.Trash)) }) {
                            Icon(Icons.Outlined.DeleteOutline, "Trash")
                        }
                    }
                }
            }
        if (handled && !selecting)
            item {
                AssistChip(
                    { go(Screen(Page.Codes)) },
                    { Text("OTPs") },
                    leadingIcon = { Icon(Icons.Outlined.Password, null, Modifier.size(18.dp)) },
                )
            }
        if (access == Grant.Ask)
            item {
                MenuRow(
                    Icons.Outlined.ChatBubbleOutline,
                    "Turn on SMS access",
                    "Chirl needs it to show, send and receive your texts.",
                ) {
                    go(Screen(Page.Setup))
                }
            }
        if (draftOnly.isNotEmpty() && !selecting) {
            item { Heading("Drafts") }
            items(draftOnly, key = { "draft-" + it.number }) { draft ->
                MenuRow(
                    Icons.Outlined.Edit,
                    state.owner(draft.number)?.name ?: draft.number,
                    draft.body.take(70),
                ) {
                    go(Screen(Page.Chat, draft.number))
                }
            }
        }
        if (handled)
            when (state.messages) {
                Content.Loading -> item { CircularProgressIndicator(Modifier.padding(16.dp)) }
                Content.Retry ->
                    item { EmptyState(Art.Unplugged, "Couldn’t read your messages") }
                else -> {
                    if (!selecting)
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { Heading("Conversations") }
                                if (state.conversations.isNotEmpty())
                                    TextButton(picked::start) { Text("Select") }
                            }
                        }
                    if (state.conversations.isEmpty())
                        item { EmptyState(Art.Trays, "No messages yet") }
                    items(
                        state.conversations,
                        key = { "thread-" + it.address },
                        contentType = { "thread" },
                    ) { conversation ->
                        ConversationRow(
                            conversation,
                            state,
                            drafts.find { addressKey(it.number) == conversation.address },
                            selecting,
                            selected = conversation.address in picked.ids,
                            hold = { picked.toggle(conversation.address) },
                        ) {
                            if (selecting) picked.toggle(conversation.address)
                            else go(Screen(Page.Chat, conversation.latest.number))
                        }
                    }
                }
            }
        else {
            item {
                EmptyState(
                    Art.Trays,
                    "Messages are in your SMS app",
                    "Your message history stays there. Chirl keeps text drafts on this device.",
                ) {
                    TextButton({
                        launchExternal(
                            context,
                            Intent.makeMainSelectorActivity(
                                Intent.ACTION_MAIN,
                                Intent.CATEGORY_APP_MESSAGING,
                            ),
                        )
                    }) {
                        Text("Open SMS app")
                    }
                }
            }
        }
    }
    }
    if (selecting)
        SelectionActions {
            SelectionAction(
                Icons.Outlined.MarkChatRead,
                "Mark read",
                selected.any { it.unread > 0 },
            ) {
                model.markRead(selected.flatMap { it.messages }.filter { it.unread })
                picked.close()
            }
            SelectionAction(Icons.Outlined.Delete, "Delete", selected.isNotEmpty(), danger = true) {
                trash(selected.flatMap { it.messages }, picked::close)
            }
        }
}

@Composable
internal fun Heading(text: String) {
    Text(
        text,
        Modifier.padding(top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun dayLabel(date: LocalDate): String =
    when (date) {
        LocalDate.now() -> "Today"
        LocalDate.now().minusDays(1) -> "Yesterday"
        else -> date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
    }

private fun date(time: Long): LocalDate =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
private fun ConversationRow(
    conversation: Conversation,
    state: AppState,
    draft: Draft?,
    selecting: Boolean,
    selected: Boolean,
    hold: () -> Unit,
    open: () -> Unit,
) {
    val latest = conversation.latest
    val colors = MaterialTheme.colorScheme
    val person = state.contacts.find { it.id == latest.personId }
    val group = latest.members.isNotEmpty()
    val name =
        if (group) state.names(latest.members)
        else person?.name ?: latest.number.ifBlank { "Unknown sender" }
    val unread = conversation.unread > 0
    val weight = if (unread) FontWeight.SemiBold else FontWeight.Normal
    Row(
        Modifier.fillMaxWidth()
            .padding(vertical = if (selecting) 2.dp else 0.dp)
            .background(
                if (selected) colors.secondaryContainer else Color.Transparent,
                RoundedCornerShape(20.dp),
            )
            .combinedClickable(onLongClickLabel = "Select", onLongClick = hold, onClick = open)
            .semantics { this.selected = selected }
            .padding(vertical = 10.dp)
            .padding(end = if (selecting) 12.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) CheckCircle(selected, Modifier.padding(start = 8.dp))
        Avatar(person, group)
        Column(Modifier.weight(1f)) {
            Text(
                name,
                fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    draft != null -> "Draft: " + draft.body
                    latest.failed -> "Not sent: " + latest.label
                    latest.incoming -> latest.label
                    else -> "You: " + latest.label
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = weight,
                color =
                    when {
                        draft == null && latest.failed -> colors.error
                        unread -> colors.onSurface
                        else -> colors.onSurfaceVariant
                    },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            val day = date(latest.timestamp)
            Text(
                if (day == LocalDate.now()) latest.time else localTime(latest.timestamp, "d MMM"),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = weight,
            )
            if (unread)
                Text(
                    conversation.unread.toString(),
                    Modifier.padding(top = 4.dp)
                        .background(colors.primary, CircleShape)
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                        .semantics { contentDescription = "${conversation.unread} unread" },
                    color = colors.onPrimary,
                    style = MaterialTheme.typography.labelSmall,
                )
        }
    }
}

@Composable
internal fun Avatar(person: Person?, group: Boolean = false) {
    Box(
        Modifier.size(48.dp)
            .background(avatarPalette[(person?.hue ?: 3).mod(avatarPalette.size)], CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (group) Icon(Icons.Outlined.Group, null, tint = Color(0xff193c30))
        else Text(
            person?.let { initials(it.name) } ?: "?",
            color = Color(0xff193c30),
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
internal fun ColumnScope.Thread(
    number: String,
    state: AppState,
    go: (Screen) -> Unit,
    model: ConnectModel,
    back: () -> Unit,
    trash: (List<Interaction>, () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val address = remember(number) { addressKey(number) }
    val person = state.owner(number)
    val messages =
        remember(state.conversations, address) {
            state.conversations.find { it.address == address }?.messages.orEmpty()
        }
    val replies = canReply(number)
    val members = messages.firstOrNull()?.members.orEmpty()
    val group = members.isNotEmpty()
    var lines by remember { mutableStateOf(smsLines(context)) }
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(address) {
        lines = smsLines(context)
        OpenChat.address = address
        resumed = true
        onPauseOrDispose {
            if (OpenChat.address == address) OpenChat.address = null
            resumed = false
        }
    }
    LaunchedEffect(messages, resumed) {
        val unread = messages.filter { it.unread }
        if (resumed && unread.isNotEmpty()) model.markRead(unread)
    }
    val chosen = state.prefs?.lines?.get(address)
    val choice = remember(lines, chosen) { smsLine(context, chosen) }
    var picking by remember { mutableStateOf(false) }
    var problem by remember(number) { mutableStateOf<String?>(null) }
    var sending by remember(number) { mutableStateOf(false) }

    /** Runs [use] with a valid SIM, or explains what to choose. It never swaps the SIM itself. */
    fun withLine(use: (Int) -> Unit) {
        problem = null
        when (val current = smsLine(context, chosen)) {
            is LineChoice.Ready -> use(current.id)
            LineChoice.Ask -> picking = true
            LineChoice.Missing -> {
                lines = smsLines(context)
                if (lines.isEmpty()) problem = "No SIM is available. Your text is still here."
                else {
                    problem = "The SIM for this conversation is missing. Choose another."
                    picking = true
                }
            }
        }
    }

    val picked = rememberSaveable(address, saver = Selection.Saver) { Selection() }
    val selected = messages.filter { it.id in picked.ids }
    val selecting = picked.active
    BackHandler(selecting) { picked.close() }
    if (selecting)
        SelectionTop(selected.size, messages.size, picked::close) { all ->
            picked.choose(if (all) messages.map { it.id } else emptyList())
        }
    else Row(verticalAlignment = Alignment.CenterVertically) {
        SpringIconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
        Row(
            Modifier.weight(1f)
                .clickable(enabled = !group) {
                    go(
                        person?.let { Screen(Page.Timeline, it.id) }
                            ?: Screen(Page.Unknown, number)
                    )
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Avatar(person, group)
            Column {
                Text(
                    if (group) state.names(members) else person?.name ?: number,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (group) "Group conversation" else "View timeline",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (replies) {
            SpringIconButton({ placeVoiceCall(context, number) }) {
                Icon(Icons.Outlined.Call, "Call")
            }
            VideoButton(number)
        }
    }

    val list = rememberLazyListState()
    val newest = messages.firstOrNull()
    var seen by remember(address) { mutableStateOf(newest?.id) }
    var waiting by remember(address) { mutableStateOf(false) }
    LaunchedEffect(newest?.id) {
        if (newest != null && newest.id != seen) {
            // The list is reversed, so the old newest message is now at index 1.
            if (!newest.incoming || list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
            else waiting = true
            seen = newest.id
        }
    }
    val atEnd by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    LaunchedEffect(atEnd) { if (atEnd) waiting = false }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (messages.isEmpty() && state.messages == Content.Loading)
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        LazyColumn(Modifier.fillMaxSize(), list, reverseLayout = true) {
            itemsIndexed(
                messages,
                key = { _, it -> it.id },
                contentType = { _, _ -> "message" },
            ) { index, message ->
                val still = LocalReducedMotion.current
                Column(
                    if (still) Modifier
                    else Modifier.animateItem(tween(120), spring(.7f, 420f), tween(90))
                ) {
                    val day = date(message.timestamp)
                    if (messages.getOrNull(index + 1)?.let { date(it.timestamp) } != day)
                        Text(
                            dayLabel(day),
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    message.sender?.let {
                        Text(
                            state.owner(it)?.name ?: it,
                            Modifier.padding(start = 8.dp, top = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Selectable(
                        message.id in picked.ids,
                        selecting,
                        { picked.toggle(message.id) },
                    ) {
                        Bubble(
                            message,
                            {
                                problem = null
                                model.downloadPhoto(message) {
                                    problem = "Couldn’t start the download. Try again."
                                }
                            },
                            { problem = it },
                        ) {
                            withLine { line ->
                                model.retryMessage(message, line) {
                                    if (!it) problem = "Couldn’t retry this message."
                                }
                            }
                        }
                    }
                }
            }
        }
        if (waiting)
            SpringButton(
                { scope.launch { list.animateScrollToItem(0) } },
                Modifier.align(Alignment.BottomCenter).padding(8.dp),
            ) {
                Icon(Icons.Outlined.KeyboardArrowDown, null)
                Text("New message")
            }
    }
    problem?.let { Text(it, Modifier.padding(8.dp), color = colors.error) }
    if (selecting) {
        SelectionActions {
            SelectionAction(
                Icons.Outlined.ContentCopy,
                "Copy",
                selected.any { it.written.isNotBlank() },
            ) {
                copyText(
                    context,
                    selected.reversed().map { it.written }.filter(String::isNotBlank)
                        .joinToString("\n"),
                )
                picked.close()
            }
            SelectionAction(Icons.Outlined.Delete, "Delete", selected.isNotEmpty(), danger = true) {
                trash(selected, picked::close)
            }
        }
        return
    }
    if (!replies) {
        Text(
            if (group) "Chirl can’t reply to groups yet." else "This sender can’t receive replies.",
            Modifier.padding(16.dp),
            color = colors.onSurfaceVariant,
        )
        return
    }
    Composer(
        number,
        state,
        model,
        withLine = ::withLine,
        report = { problem = it },
    ) {
        if (lines.size > 1 || choice !is LineChoice.Ready)
            LineMenu(lines, (choice as? LineChoice.Ready)?.id, picking, { picking = it }) { line ->
                problem = null
                model.change { it.copy(lines = it.lines + (address to line)) }
            }
    }
}

@Composable
private fun LineMenu(
    lines: List<SmsLine>,
    current: Int?,
    open: Boolean,
    setOpen: (Boolean) -> Unit,
    choose: (Int) -> Unit,
) {
    Box {
        TextButton({ setOpen(true) }, enabled = lines.isNotEmpty()) {
            Text(
                lines.find { it.id == current }?.label
                    ?: if (lines.isEmpty()) "No SIM" else "Choose SIM"
            )
        }
        DropdownMenu(open && lines.isNotEmpty(), { setOpen(false) }) {
            lines.forEach { line ->
                DropdownMenuItem(
                    { Text(line.label) },
                    {
                        setOpen(false)
                        choose(line.id)
                    },
                )
            }
        }
    }
}

@Composable
private fun VideoButton(number: String) {
    val context = LocalContext.current
    var asking by remember { mutableStateOf(false) }
    SpringIconButton({ asking = true }) { Icon(Icons.Outlined.Videocam, "Video call") }
    if (asking)
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text("Open WhatsApp?") },
            text = { Text("Start the video call from the WhatsApp conversation.") },
            confirmButton = {
                TextButton({
                    asking = false
                    videoHandoff(context, number)
                }) {
                    Text("Continue")
                }
            },
            dismissButton = { TextButton({ asking = false }) { Text("Cancel") } },
        )
}

@Composable
private fun Bubble(
    message: Interaction,
    download: () -> Unit,
    report: (String) -> Unit,
    retry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val mine = !message.incoming
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        val shape =
            if (mine) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
            else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
        message.media.forEach { MediaTile(it, shape, report) }
        message.download?.let { DownloadCard(message, it, shape, download) }
        // A photo without text has no caption, and a waiting one has nothing to show yet.
        val text = message.written
        if (text.isNotBlank() && emojiOnly(text))
            Text(
                text,
                Modifier.padding(horizontal = 8.dp),
                fontSize = 44.sp,
                lineHeight = 54.sp,
            )
        else if (text.isNotBlank() || (message.media.isEmpty() && message.download == null))
            Surface(
                Modifier.widthIn(max = 300.dp),
                shape = shape,
                color = if (mine) colors.secondaryContainer else colors.surfaceContainer,
                contentColor = if (mine) colors.onSecondaryContainer else colors.onSurface,
            ) {
                Text(text, Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        if (message.code != null) CopyCode(message)
        if (message.failed)
            TextButton(retry) {
                Icon(
                    Icons.Outlined.ErrorOutline,
                    null,
                    Modifier.size(16.dp),
                    tint = colors.error,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (message.unconfirmed) "May not have sent. Send again" else "Not sent. Retry",
                    color = colors.error,
                )
            }
        else
            Text(
                message.time +
                    when {
                        !mine -> ""
                        message.pending -> " · Sending"
                        message.delivered -> " · Delivered"
                        else -> " · Sent"
                    },
                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
    }
}
