package app.chirl.chat

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import app.chirl.smart.findLinks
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
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.phone.placeVoiceCall
import app.chirl.sms.*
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
    /** Says what was done, with a way back. */
    offer: (String, () -> Unit) -> Unit,
    /** Moves to Trash without asking, because Undo follows. */
    sweep: (List<Interaction>) -> Unit,
    /** Shows the archived conversations instead of the others. */
    archive: Boolean = false,
) {
    val context = LocalContext.current
    val prefs = state.prefs ?: Preferences()
    val (shelf, open) =
        remember(state.conversations, prefs) {
            state.conversations.sortedByDescending { it.address in prefs.pinned }
                .partition { it.shelved(prefs) }
        }
    val shown = if (archive) shelf else open
    // Anything still waiting here was given up on.
    LaunchedEffect(Unit) { model.dropShared() }
    val access = state.grants[Access.Sms]
    val drafts = state.drafts.orEmpty()
    val known = remember(state.conversations) { state.conversations.map { it.address }.toSet() }
    val draftOnly =
        if (archive) emptyList() else drafts.filter { addressKey(it.number) !in known }
    val handled = access == Grant.Ready
    val picked = rememberSaveable(saver = Selection.Saver) { Selection() }
    val selected = shown.filter { it.address in picked.ids }
    val selecting = picked.active && handled
    LaunchedEffect(selecting) { covering(selecting) }
    DisposableEffect(Unit) { onDispose { covering(false) } }
    BackHandler(selecting) { picked.close() }
    if (selecting)
        SelectionTop(selected.size, shown.size, picked::close) { all ->
            picked.choose(if (all) shown.map { it.address } else emptyList())
        }
    ListWithAction(
        "New message",
        Icons.Outlined.Edit,
        { go(Screen(Page.NewMessage)) },
        show = !selecting && !archive,
        also = {
            // Planned texts stay reachable after SMS access is gone, because they need attention then.
            if (handled || state.scheduled.isNotEmpty()) SpringTonalButton({ go(Screen(Page.Scheduled)) }, Modifier.heightIn(min = 48.dp)) {
                if (state.scheduled.any { it.hold != Hold.None }) {
                    Icon(
                        Icons.Outlined.ErrorOutline,
                        "Needs you",
                        Modifier.size(18.dp),
                        MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text("Scheduled")
            }
        },
    ) { room ->
    LazyColumn(Modifier.fillMaxSize(), contentPadding = room) {
        if (handled && !selecting && !archive)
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
        if (handled && !selecting && !archive)
            item {
                val tight = cramped()
                Row(
                    if (tight) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                            "Finance" to Page.Finance,
                            "OTPs" to Page.Codes,
                            "Spam" to Page.Protection,
                        )
                        .forEach { (label, page) ->
                            Surface(
                                { go(Screen(page)) },
                                (if (tight) Modifier else Modifier.weight(1f)).heightIn(min = 48.dp),
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        label,
                                        Modifier.padding(horizontal = 16.dp),
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                }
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
                    groupMembers(draft.number)?.let(state::names)
                        ?: state.owner(draft.number)?.name
                        ?: draft.number,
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
                                if (shown.isNotEmpty())
                                    TextButton(picked::start) { Text("Select") }
                            }
                        }
                    if (shown.isEmpty())
                        item {
                            if (archive)
                                EmptyState(
                                    Art.Trays,
                                    "Nothing archived",
                                    "Archived conversations wait here until a new message arrives.",
                                )
                            else EmptyState(Art.Trays, "No messages yet")
                        }
                    items(
                        shown,
                        key = { "thread-" + it.address },
                        contentType = { "thread" },
                    ) { conversation ->
                        val key = conversation.address
                        val at = conversation.latest.timestamp
                        val on = prefs.swipes && !selecting
                        SwipeRow(
                            if (!on) null
                            else if (archive)
                                Swipe("Restore", Icons.Outlined.Unarchive, leaves = true) {
                                    model.change { it.copy(shelved = it.shelved - key) }
                                    offer("Back in Messages") {
                                        model.change { it.copy(shelved = it.shelved + (key to at)) }
                                    }
                                }
                            else
                                Swipe("Archive", Icons.Outlined.Archive, leaves = true) {
                                    model.change { it.copy(shelved = it.shelved + (key to at)) }
                                    offer("Archived") {
                                        model.change { it.copy(shelved = it.shelved - key) }
                                    }
                                },
                            if (!on) null
                            else
                                Swipe(
                                    "Delete",
                                    Icons.Outlined.Delete,
                                    danger = true,
                                    leaves = true,
                                ) {
                                    sweep(conversation.messages)
                                },
                            if (LocalReducedMotion.current) Modifier else Modifier.animateItem(),
                        ) {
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
                    if (!archive && !selecting && shelf.isNotEmpty())
                        item(key = "archived") {
                            MenuRow(Icons.Outlined.Archive, "Archived", "${shelf.size}") {
                                go(Screen(Page.Archived))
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
            val keys = selected.map { it.address }.toSet()
            val some = keys.isNotEmpty()
            val unpin = some && prefs.pinned.containsAll(keys)
            SelectionAction(Icons.Outlined.PushPin, if (unpin) "Unpin" else "Pin", some) {
                model.change {
                    it.copy(pinned = if (unpin) it.pinned - keys else it.pinned + keys)
                }
                picked.close()
            }
            val unmute = some && prefs.muted.containsAll(keys)
            SelectionAction(
                if (unmute) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff,
                if (unmute) "Unmute" else "Mute",
                some,
            ) {
                model.change { it.copy(muted = if (unmute) it.muted - keys else it.muted + keys) }
                picked.close()
            }
            SelectionAction(
                if (archive) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                if (archive) "Restore" else "Archive",
                some,
            ) {
                model.change {
                    if (archive) it.copy(shelved = it.shelved - keys)
                    else
                        it.copy(
                            shelved =
                                it.shelved +
                                    selected.associate { c -> c.address to c.latest.timestamp }
                        )
                }
                picked.close()
            }
            SelectionAction(
                Icons.Outlined.MarkChatRead,
                "Read",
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

/** A newer message brings an archived conversation back. */
internal fun Conversation.shelved(prefs: Preferences) =
    (prefs.shelved[address] ?: -1) >= latest.timestamp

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
        Face(person, group = group)
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    name,
                    Modifier.weight(1f, fill = false),
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (conversation.address in state.prefs?.pinned.orEmpty())
                    Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp), colors.onSurfaceVariant)
                if (conversation.address in state.prefs?.muted.orEmpty())
                    Icon(
                        Icons.Outlined.NotificationsOff,
                        "Muted",
                        Modifier.size(14.dp),
                        colors.onSurfaceVariant,
                    )
            }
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
    val members = messages.firstOrNull()?.members?.ifEmpty { null } ?: groupMembers(number).orEmpty()
    val group = members.isNotEmpty()
    val replies = if (group) members.all(::canReply) else canReply(number)
    var showGroup by remember { mutableStateOf(false) }
    if (showGroup)
        GroupSheet(
            members,
            state,
            address in state.prefs?.muted.orEmpty(),
            { on ->
                model.change { it.copy(muted = if (on) it.muted + address else it.muted - address) }
            },
            go,
        ) {
            showGroup = false
        }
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
    /** The message opened in Select text, if any. */
    var reading by remember(number) { mutableStateOf<String?>(null) }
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
                .clickable {
                    if (group) showGroup = true
                    else go(
                        person?.let { Screen(Page.Timeline, it.id) }
                            ?: Screen(Page.Unknown, number)
                    )
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Face(person, group = group)
            Column {
                Text(
                    if (group) state.names(members) else person?.name ?: number,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (group) "${members.size} people" else "View timeline",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (replies && !group) {
            SpringIconButton({ placeVoiceCall(context, number) }) {
                Icon(Icons.Outlined.Call, "Call")
            }
            VideoButton(person, number)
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
                            go,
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
    reading?.let { words ->
        AlertDialog(
            onDismissRequest = { reading = null },
            confirmButton = { TextButton({ reading = null }) { Text("Done") } },
            title = { Text("Select text") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Press and drag over the words, then tap Copy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    SelectionContainer { Text(linked(words), style = MaterialTheme.typography.bodyLarge) }
                }
            },
        )
    }
    if (selecting) {
        SelectionActions {
            // Long press already chooses messages, so picking words happens in a window of its own.
            SelectionAction(
                Icons.Outlined.TextFields,
                "Select text",
                selected.size == 1 && selected.single().written.isNotBlank(),
            ) {
                reading = selected.single().written
                picked.close()
            }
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
            SelectionAction(
                Icons.AutoMirrored.Outlined.Forward,
                "Forward",
                selected.any { it.written.isNotBlank() || it.media.any(Media::forwards) },
            ) {
                val chosenNow = selected.reversed()
                scope.launch {
                    val media = chosenNow.flatMap { it.media }.filter(Media::forwards)
                    val files =
                        media.take(MAX_PHOTOS).mapNotNull {
                            if (it.image) keepPhoto(context, partUri(it.id))
                            else keepCard(context, partUri(it.id))
                        }
                    val words = chosenNow.map { it.written }.filter(String::isNotBlank)
                    if (words.isEmpty() && files.isEmpty()) problem = "Couldn’t read this attachment."
                    else {
                        model.share(words.joinToString("\n"), files)
                        picked.close()
                        go(Screen(Page.NewMessage))
                    }
                }
            }
            SelectionAction(Icons.Outlined.Delete, "Delete", selected.isNotEmpty(), danger = true) {
                trash(selected, picked::close)
            }
        }
        return
    }
    if (!replies) {
        Text(
            if (group) "Someone in this group can’t receive replies."
            else "This sender can’t receive replies.",
            Modifier.padding(16.dp),
            color = colors.onSurfaceVariant,
        )
        return
    }
    // Remembered from when the chat opened, because reading it clears the count.
    val missed = rememberSaveable(address) { messages.count { it.unread && it.code == null } }
    if (missed >= 3 && !group && state.prefs?.summaries == true)
        SpringTonalButton(
            { go(Screen(Page.Summary, "chat:$number")) },
            Modifier.padding(bottom = 4.dp).heightIn(min = 48.dp),
        ) {
            Icon(Icons.AutoMirrored.Outlined.Notes, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Sum up $missed new messages")
        }
    PlannedHint(state.scheduled.filter { addressKey(it.number) == address }, go)
    val haptics = LocalHapticFeedback.current
    Composer(
        number,
        state,
        model,
        go,
        group,
        withLine = ::withLine,
        report = {
            problem = it
            if (it != null) haptics.performHapticFeedback(HapticFeedbackType.Reject)
        },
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
internal fun VideoButton(person: Person?, number: String) {
    var asking by remember { mutableStateOf(false) }
    SpringIconButton({ asking = true }) { Icon(Icons.Outlined.Videocam, "Video call") }
    if (asking)
        VideoSheet(person ?: Person("", number, number, hue = 3), number) { asking = false }
}

@Composable
private fun Bubble(
    message: Interaction,
    download: () -> Unit,
    report: (String) -> Unit,
    go: (Screen) -> Unit,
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
        message.media.forEach { MediaTile(it, shape, go, report) }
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
                Text(linked(text), Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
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
                        message.pending -> " / Sending"
                        message.delivered -> " / Delivered"
                        else -> " / Sent"
                    },
                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
    }
}

/** Web and mail addresses underlined in the link colour. Tapping one opens it. */
@Composable
internal fun linked(text: String): AnnotatedString {
    val color = MaterialTheme.colorScheme.primary
    return remember(text, color) {
        val links = findLinks(text)
        if (links.isEmpty()) AnnotatedString(text)
        else
            buildAnnotatedString {
                append(text)
                val style = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
                links.forEach { addLink(LinkAnnotation.Url(it.target, style), it.range.first, it.range.last + 1) }
            }
    }
}
