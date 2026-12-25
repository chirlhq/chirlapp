package app.chirl.chat

import app.chirl.look.*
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
import app.chirl.smart.Lane
import app.chirl.smart.Journey
import app.chirl.smart.Parcel
import app.chirl.smart.cardDues
import app.chirl.smart.trips
import app.chirl.smart.parcels
import app.chirl.smart.threadLane
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.phone.placeVoiceCall
import app.chirl.sms.*
import app.chirl.phone.displayNumber
import androidx.compose.ui.semantics.heading
import java.time.LocalDate
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.Inbox(
    state: AppState,
    go: (Screen) -> Unit,
    model: ConnectModel,
    /** Tells the app to make room for the selection bars. */
    covering: (Boolean) -> Unit,
    trash: (List<Interaction>, () -> Unit) -> Unit,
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
    // Kept by the model, so the lane survives Android closing Chirl in the background.
    val laneName by model.places.lane.collectAsStateWithLifecycle()
    val lane = Lane.entries.find { it.name == laneName } ?: Lane.Personal
    // The model reads every conversation off the main thread. A conversation newer than that
    // reading goes by its sender until the next one.
    fun laneOf(c: Conversation) = c.chosenLane(prefs) ?: state.lanes[c.address] ?: c.quickLane(prefs)
    val counts =
        remember(open, state.lanes, prefs.lanes) { open.filter { it.unread > 0 }.groupingBy(::laneOf).eachCount() }
    val unreadOnly by model.places.unread.collectAsStateWithLifecycle()
    val inLane = remember(open, lane, state.lanes, prefs.lanes) { open.filter { laneOf(it) == lane } }
    val shown =
        remember(shelf, inLane, archive, unreadOnly) {
            if (archive) shelf else if (unreadOnly) inLane.filter { it.unread > 0 } else inLane
        }
    val draftFor = remember(state.drafts) { state.drafts.orEmpty().associateBy { addressKey(it.number) } }
    var moving by remember { mutableStateOf(false) }
    var keeping by remember { mutableStateOf(false) }
    val access = state.grants[Access.Sms]
    val drafts = state.drafts.orEmpty()
    val known = remember(state.conversations) { state.conversations.map { it.address }.toSet() }
    val draftOnly =
        if (archive || unreadOnly || lane != Lane.Personal) emptyList()
        else drafts.filter { addressKey(it.number) !in known }
    val handled = access == Grant.Ready
    val picked = rememberSaveable(saver = Selection.Saver) { Selection() }
    val selected = shown.filter { it.address in picked.ids }
    // A tab out of sight lets its selection go, so it never hides the bars of another tab.
    val active = LocalPageActive.current
    LaunchedEffect(active) { if (!active) picked.close() }
    val selecting = picked.active && handled && active
    LaunchedEffect(selecting) { covering(selecting) }
    DisposableEffect(Unit) { onDispose { covering(false) } }
    BackHandler(selecting) { picked.close() }
    val list =
        rememberKeptList(model.places, if (archive) "archived" else "inbox." + lane.name, state.messages is Content.Ready)
    if (selecting)
        SelectionTop(selected.size, shown.size, picked::close) { all ->
            picked.choose(if (all) shown.map { it.address } else emptyList())
        }
    ListWithAction(
        "New message",
        Glyph.Edit,
        { go(Screen(Page.NewMessage)) },
        // The button beside the tabs does this.
        show = false,
    ) { room ->
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = room) {
        if (handled && !selecting && !archive) {
            // Pinned under the header, so another lane is one tap away from anywhere in the list.
            stickyHeader(key = "lanes", contentType = "lanes") {
                Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                    Lanes(lane, counts) { model.places.lane(it.name) }
                }
            }
        }
        // Planned texts live in Reminders. One that needs the person shows here too, and so do all of
        // them after SMS access is gone.
        if (!selecting && !archive && state.scheduled.isNotEmpty() && (!handled || lane == Lane.Personal && state.scheduled.any { it.hold != Hold.None }))
            item(key = "scheduled") {
                val stuck = state.scheduled.any { it.hold != Hold.None }
                MenuRow(
                    if (stuck) Glyph.Warn else Glyph.Clock,
                    "Scheduled texts",
                    if (stuck) "One of them needs you"
                    else if (state.scheduled.size == 1) "1 text" else "${state.scheduled.size} texts",
                ) {
                    go(Screen(Page.Scheduled))
                }
            }
        if (access == Grant.Ask)
            item {
                MenuRow(
                    Glyph.Message,
                    "Turn on SMS access",
                    "Chirl needs it to show, send and receive your texts.",
                ) {
                    go(Screen(Page.Setup))
                }
            }
        if (draftOnly.isNotEmpty() && !selecting) {
            item { app.chirl.look.SectionHead("Drafts") }
            items(draftOnly, key = { "draft-" + it.number }) { draft ->
                MenuRow(
                    Glyph.Edit,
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
                Content.Loading -> item { Loading() }
                Content.Retry -> item { Failed("Couldn’t read your messages", model::retry) }
                else -> {
                    if (!selecting)
                        item {
                            Row(
                                Modifier.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f)) { app.chirl.look.SectionHead(if (archive) "Conversations" else lane.title) }
                                if (archive) {
                                    if (shown.isNotEmpty()) TextButton(picked::start) { Text("Select") }
                                } else {
                                    PickChip("Unread", unreadOnly) { model.places.unread(!unreadOnly) }
                                    SpringIconButton({ go(Screen(Page.Starred)) }) {
                                        Icon(Glyph.Star, "Starred texts")
                                    }
                                    MoreMenu(go, if (shown.isNotEmpty()) picked::start else null)
                                }
                            }
                        }
                    val top = !archive && !selecting && !unreadOnly
                    if (top && lane == Lane.Updates) item(key = "updates") { UpdatesTop(state, go) }
                    if (top && lane == Lane.Offers) item(key = "offers") { OffersTop(state) { keeping = true } }
                    // In Money the senders stand between two rows of their own, in one group.
                    val money = top && lane == Lane.Money
                    val before = if (money) 1 else 0
                    val rows = shown.size + if (money) 2 else 0
                    if (money) item(key = "money") { ListRow(0, rows) { MoneyTop(go) } }
                    if (shown.isEmpty() && !money && !(top && (lane == Lane.Updates || lane == Lane.Offers && state.offers.isNotEmpty())))
                        item {
                            if (archive)
                                EmptyState(
                                    Art.Trays,
                                    "Nothing archived",
                                    "Archived conversations wait here until a new message arrives.",
                                )
                            else if (unreadOnly && inLane.isNotEmpty())
                                EmptyState(Art.Trays, "All read in ${lane.title}") {
                                    SpringTonalButton({ model.places.unread(false) }) { Text("Show all") }
                                }
                            else if (open.isEmpty()) EmptyState(Art.Trays, "No messages yet")
                            else EmptyState(Art.Trays, "Nothing in ${lane.title}")
                        }
                    itemsIndexed(
                        shown,
                        key = { _, it -> "thread-" + it.address },
                        contentType = { _, _ -> "thread" },
                    ) { i, conversation ->
                        ListRow(
                            i + before,
                            rows,
                            if (LocalReducedMotion.current) Modifier else Modifier.animateItem(),
                        ) {
                            val row = @Composable {
                                ConversationRow(
                                    conversation,
                                    state,
                                    draftFor[conversation.address],
                                    selecting,
                                    selected = conversation.address in picked.ids,
                                    hold = { picked.toggle(conversation.address) },
                                ) {
                                    if (selecting) picked.toggle(conversation.address)
                                    else go(Screen(Page.Chat, conversation.latest.number))
                                }
                            }
                            if (prefs.rowSwipes && !selecting) {
                                val number = conversation.latest.number
                                val stamp = mapOf(conversation.address to conversation.latest.timestamp)
                                val shelve = { on: Boolean ->
                                    model.change { if (on) it.copy(shelved = it.shelved + stamp) else it.copy(shelved = it.shelved - stamp.keys) }
                                }
                                SwipeRow(
                                    if (callable(conversation)) Swipe("Call", Glyph.Phone) { placeVoiceCall(context, number) } else null,
                                    Swipe(if (archive) "Restore" else "Archive", if (archive) Glyph.Unarchive else Glyph.Archive, leaves = true) {
                                        shelve(!archive)
                                        model.notices.offer(moved(1, if (archive) "back" else "to Archived"), "Undo") { shelve(archive) }
                                    },
                                    row,
                                )
                            } else row()
                        }
                    }
                    if (money)
                        item(key = "accounts") {
                            ListRow(rows - 1, rows) {
                                MenuRow(Glyph.Card, "Accounts", "Payments and bills, by account", quiet = true) { go(Screen(Page.Accounts)) }
                            }
                        }
                    if (top && lane == Lane.Offers) item(key = "quiet") { Footnote("Offers never make a sound.") }
                    if (!archive && !selecting && shelf.isNotEmpty())
                        item(key = "archived") {
                            MenuRow(Glyph.Archive, "Archived", "${shelf.size}") {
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
    if (moving) {
        val one = selected.singleOrNull()?.latest
        MoveSheet(
            one?.let { state.owner(it.number)?.name ?: it.number },
            selected.map { laneOf(it) }.distinct().singleOrNull(),
            { moving = false },
            one?.takeUnless { state.directory.blocked(it.number) }?.let {
                {
                    model.block(it.number, true)
                    moving = false
                    picked.close()
                }
            },
        ) { to ->
            val keys = selected.map { it.address }
            val before = prefs.lanes
            model.change { it.copy(lanes = it.lanes + keys.associateWith { to.name }) }
            moving = false
            picked.close()
            model.places.lane(to.name)
            model.notices.offer(moved(keys.size, "to ${to.title}"), "Undo") {
                model.change { it.copy(lanes = it.lanes - keys.toSet() + before.filterKeys { k -> k in keys }) }
            }
        }
    }
    if (keeping)
        KeepSheet(prefs.offersFor, { keeping = false }) { days ->
            model.change { it.copy(offersFor = days) }
            keeping = false
        }
    if (selecting)
        SelectionActions {
            val keys = selected.map { it.address }.toSet()
            val some = keys.isNotEmpty()
            val unpin = some && prefs.pinned.containsAll(keys)
            SelectionAction(Glyph.Pin, if (unpin) "Unpin" else "Pin", some) {
                // Undo gives back exactly the ones that were pinned before.
                val before = prefs.pinned.intersect(keys)
                model.change { it.copy(pinned = if (unpin) it.pinned - keys else it.pinned + keys) }
                picked.close()
                model.notices.offer(if (unpin) "Unpinned" else "Pinned", "Undo") {
                    model.change { it.copy(pinned = it.pinned - keys + before) }
                }
            }
            val unmute = some && prefs.muted.containsAll(keys)
            SelectionAction(
                if (unmute) Glyph.Bell else Glyph.BellOff,
                if (unmute) "Unmute" else "Mute",
                some,
            ) {
                val before = prefs.muted.intersect(keys)
                model.change { it.copy(muted = if (unmute) it.muted - keys else it.muted + keys) }
                picked.close()
                model.notices.offer(if (unmute) "Notifications on" else "Muted", "Undo") {
                    model.change { it.copy(muted = it.muted - keys + before) }
                }
            }
            SelectionAction(
                if (archive) Glyph.Unarchive else Glyph.Archive,
                if (archive) "Restore" else "Archive",
                some,
            ) {
                val stamps = selected.associate { c -> c.address to c.latest.timestamp }
                val shelve = { on: Boolean ->
                    model.change { if (on) it.copy(shelved = it.shelved + stamps) else it.copy(shelved = it.shelved - keys) }
                }
                shelve(!archive)
                picked.close()
                model.notices.offer(moved(keys.size, if (archive) "back" else "to Archived"), "Undo") { shelve(archive) }
            }
            SelectionAction(Glyph.Swap, "Move", some && selected.none { it.latest.members.isNotEmpty() }) {
                moving = true
            }
            SelectionAction(
                Glyph.Read,
                "Read",
                selected.any { it.unread > 0 },
            ) {
                model.markRead(selected.flatMap { it.messages }.filter { it.unread })
                picked.close()
                model.notices.tell(if (keys.size == 1) "Marked as read" else "${keys.size} marked as read")
            }
            SelectionAction(Glyph.Bin, "Delete", selected.isNotEmpty(), danger = true) {
                trash(selected.flatMap { it.messages }, picked::close)
            }
        }
}

/** A bank, a shop and a group have no number to call, and a likely scam gets no quick way to call it. */
private fun callable(conversation: Conversation): Boolean {
    val latest = conversation.latest
    if (latest.members.isNotEmpty() || latest.number.isBlank() || app.chirl.smart.isService(latest.number)) return false
    val received = conversation.messages.firstOrNull { it.incoming }
    return latest.personId.isNotEmpty() || received == null || app.chirl.smart.scamSigns(latest.number, received.written).isEmpty()
}

/** "Moved 3 conversations to Money", in the words the notices use. */
private fun moved(count: Int, where: String) =
    if (count == 1) "Moved $where" else "Moved $count conversations $where"

/** A newer message brings an archived conversation back. */
internal fun Conversation.chosenLane(prefs: Preferences): Lane? =
    prefs.lanes[address]?.let { name -> Lane.entries.find { it.name == name } }

/** The person's choice first. A group is always people. */
internal fun Conversation.lane(prefs: Preferences): Lane =
    chosenLane(prefs)
        ?: if (latest.members.isNotEmpty()) Lane.Personal
        else threadLane(latest.number, messages, saved = latest.personId.isNotEmpty())

/** From the sender alone, while the texts are still being read. */
private fun Conversation.quickLane(prefs: Preferences): Lane =
    chosenLane(prefs)
        ?: if (latest.members.isNotEmpty()) Lane.Personal
        else app.chirl.smart.laneOf(latest.number, "", saved = latest.personId.isNotEmpty())


internal fun Conversation.shelved(prefs: Preferences) =
    (prefs.shelved[address] ?: -1) >= latest.timestamp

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
    val person = state.directory.person(latest.personId)
    val group = latest.members.isNotEmpty()
    val name =
        if (group) state.names(latest.members)
        else person?.name ?: latest.number.ifBlank { "Unknown sender" }
    val unread = conversation.unread > 0
    val weight = if (unread) FontWeight.SemiBold else FontWeight.Normal
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .combinedClickable(onLongClickLabel = "Select", onLongClick = hold, onClick = open)
            .semantics { this.selected = selected }
            .heightIn(min = 74.dp)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) CheckCircle(selected)
        Face(person, group = group, number = latest.number)
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    name,
                    Modifier.weight(1f, fill = false),
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (conversation.address in state.prefs?.pinned.orEmpty())
                    Icon(Glyph.Pin, "Pinned", Modifier.size(14.dp), colors.onSurfaceVariant)
                if (conversation.address in state.prefs?.muted.orEmpty())
                    Icon(
                        Glyph.BellOff,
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
        Column(Modifier.align(Alignment.Top).padding(top = 3.dp), Arrangement.spacedBy(4.dp), Alignment.End) {
            When(rowTime(latest.timestamp))
            if (unread)
                Box(
                    Modifier.defaultMinSize(22.dp, 22.dp)
                        .background(colors.primary, CircleShape)
                        .padding(horizontal = 6.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "${conversation.unread} unread" },
                    Alignment.Center,
                ) {
                    Text(
                        conversation.unread.toString(),
                        Modifier.silent(),
                        color = colors.onPrimary,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    )
                }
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
    /** A text to show first, such as the one tapped in Starred. */
    find: String? = null,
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
    // Android answers slowly about SIMs, so they are read off the main thread each time the chat shows.
    var lines by remember { mutableStateOf(emptyList<SmsLine>()) }
    var resumed by remember { mutableStateOf(false) }
    LaunchedEffect(resumed) {
        if (resumed) lines = withContext(Dispatchers.IO) { smsLines(context) }
    }
    LifecycleResumeEffect(address) {
        OpenChat.address = address
        // The chat itself shows what did not go out.
        messages.firstOrNull()?.let { app.chirl.sms.hideUnsent(context, it.thread) }
        resumed = true
        onPauseOrDispose {
            if (OpenChat.address == address) OpenChat.address = null
            resumed = false
        }
    }
    // Calls stand between the texts, so the page tells one story. A group has no calls.
    val calls =
        remember(state.events, address, person, group) {
            if (group) emptyList()
            else state.events.filter { it.id.startsWith("call-") && (if (person != null) it.personId == person.id else it.address == address) }
        }
    val story = remember(messages, calls) { newestFirst(messages, calls) }
    val callLines = callLineNames(state)
    val list = rememberLazyListState()
    val atEnd by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    // A text counts as read once the newest messages are in view, not while scrolled up.
    LaunchedEffect(messages, resumed, atEnd) {
        val unread = messages.filter { it.unread }
        if (resumed && atEnd && unread.isNotEmpty()) model.markRead(unread)
    }
    val chosen = state.prefs?.lines?.get(address)
    val choice = remember(lines, chosen) { smsLine(context, chosen) }
    var picking by remember { mutableStateOf(false) }
    // Problems are told the way every other failure is, at the bottom of the app.
    var problem by remember(number) { mutableStateOf<String?>(null) }
    LaunchedEffect(problem) {
        problem?.let {
            model.notices.fail(it)
            problem = null
        }
    }
    /** A text that may have gone out already, waiting for a yes before it is sent again. */
    var resend by remember(number) { mutableStateOf<Interaction?>(null) }
    var retrying by remember(number) { mutableStateOf(emptySet<String>()) }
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

    /** Sends a failed text again. A second tap waits for the first one. */
    fun again(message: Interaction) {
        if (message.id in retrying) return
        withLine { line ->
            retrying = retrying + message.id
            model.retryMessage(message, line) {
                retrying = retrying - message.id
                if (!it) problem = "Couldn’t retry this message."
            }
        }
    }

    val suspect =
        remember(messages, person, group, state.prefs?.trusted) {
            person == null && !group && address !in state.prefs?.trusted.orEmpty() &&
                messages.firstOrNull { it.incoming }?.let { app.chirl.smart.scamSigns(number, it.written).isNotEmpty() } == true
        }
    val picked = rememberSaveable(address, saver = Selection.Saver) { Selection() }
    val selected = messages.filter { it.id in picked.ids }
    val selecting = picked.active
    BackHandler(selecting) { picked.close() }
    if (selecting)
        SelectionTop(selected.size, messages.size, picked::close) { all ->
            picked.choose(if (all) messages.map { it.id } else emptyList())
        }
    else Row(
        Modifier.heightIn(min = 60.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BackButton(back)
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
            Face(person, 42.dp, group = group, number = number)
            Column {
                Text(
                    if (group) state.names(members) else person?.name ?: displayNumber(number),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 24.sp),
                )
                Text(
                    when {
                        group -> "${members.size} people"
                        person == null && app.chirl.smart.isService(number) -> "Business sender"
                        person == null -> "Not in your contacts"
                        else -> story.firstOrNull()?.let { lastWords(it) } ?: "No texts yet"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 19.sp),
                    color = colors.onSurfaceVariant,
                )
            }
        }
        // Calling back is what a scam wants, so its page has no button for it.
        if (replies && !group && !suspect) {
            SpringIconButton({ placeVoiceCall(context, number) }) {
                Icon(Glyph.Phone, "Call")
            }
            VideoButton(person, number)
        }
    }

    // A fake bill is easiest to see beside the sender of the real ones.
    val honest = remember(state.payments) { state.money.firstOrNull { it.asks() && it.money.channel != app.chirl.smart.Channel.Card }?.message?.number }
    val newest = messages.firstOrNull()
    // Saved, so a photo opened from the chat or a turn of the phone keeps the New message button.
    var seen by rememberSaveable(address) { mutableStateOf(newest?.id) }
    var waiting by rememberSaveable(address) { mutableStateOf(false) }
    LaunchedEffect(newest?.id) {
        if (newest != null && newest.id != seen) {
            // The list is reversed, so the old newest message is now at index 1.
            if (!newest.incoming || list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
            else waiting = true
            seen = newest.id
        }
    }
    LaunchedEffect(atEnd) { if (atEnd) waiting = false }
    // Once only, so coming back or a new text does not scroll away from where the person was.
    var found by rememberSaveable(address, find) { mutableStateOf(find == null) }
    LaunchedEffect(messages.isEmpty(), find) {
        val at = if (found) -1 else story.indexOfFirst { it.id == find }
        if (at >= 0) {
            list.scrollToItem(at)
            found = true
        }
    }
    Box(Modifier.weight(1f).fillMaxWidth()) {
        if (messages.isEmpty() && state.messages == Content.Loading) Loading(Modifier.align(Alignment.Center))
        LazyColumn(Modifier.fillMaxSize(), list, reverseLayout = true) {
            itemsIndexed(
                story,
                key = { _, it -> it.id },
                contentType = { _, it -> if (it.id.startsWith("call-")) "call" else "message" },
            ) { index, message ->
                val still = LocalReducedMotion.current
                Column(
                    if (still) Modifier
                    else Modifier.animateItem(tween(120), Springs.sent(), tween(90))
                ) {
                    val day = dayOf(message.timestamp)
                    if (story.getOrNull(index + 1)?.let { dayOf(it.timestamp) } != day)
                        Text(
                            lastDay(day),
                            Modifier.padding(start = 4.dp, top = 12.dp, bottom = 8.dp).semantics { heading() },
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    if (message.id.startsWith("call-")) {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            CallPill(message, hueOf(person)) { go(message.destination()) }
                            if (!message.missed)
                                Text(
                                    callFoot(message, callLines),
                                    Modifier.padding(start = 16.dp, top = 4.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                        }
                        return@Column
                    }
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
                            busy = message.id in retrying,
                            starred = state.prefs?.starred(message) == true,
                            signs =
                                remember(message.written, person, group, state.prefs?.trusted) {
                                    if (!message.incoming || person != null || group || address in state.prefs?.trusted.orEmpty())
                                        emptyList()
                                    else app.chirl.smart.scamSigns(number, message.written)
                                },
                            honest = honest,
                            block = { model.block(number, true) }.takeUnless { state.directory.blocked(number) },
                            trust = { model.change { it.copy(trusted = it.trusted + address) } },
                        ) {
                            if (message.unconfirmed) resend = message
                            else again(message)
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
                Icon(Glyph.Down, null)
                Text("New message")
            }
    }
    resend?.let { message ->
        AlertDialog(
            onDismissRequest = { resend = null },
            title = { Text("Send this text again?") },
            text = { Text("It may have gone out already. Sending again could give them two.") },
            confirmButton = {
                TextButton({
                    resend = null
                    again(message)
                }) {
                    Text("Send again")
                }
            },
            dismissButton = { TextButton({ resend = null }) { Text("Cancel") } },
        )
    }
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
                Glyph.Letters,
                "Select text",
                selected.size == 1 && selected.single().written.isNotBlank(),
            ) {
                reading = selected.single().written
                picked.close()
            }
            SelectionAction(
                Glyph.Copy,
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
                Glyph.Forward,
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
                        if (files.size < media.size)
                            model.notices.fail("Forwarding ${files.size} of ${media.size} attachments")
                        model.share(words.joinToString("\n"), files)
                        picked.close()
                        go(Screen(Page.NewMessage))
                    }
                }
            }
            val unstar = selected.isNotEmpty() && selected.all { state.prefs?.starred(it) == true }
            SelectionAction(
                if (unstar) Glyph.StarOn else Glyph.Star,
                if (unstar) "Unstar" else "Star",
                selected.isNotEmpty(),
            ) {
                val these = selected
                model.change { it.star(these, !unstar) }
                picked.close()
                model.notices.offer(if (unstar) "Star removed" else "Starred", "Undo") {
                    model.change { it.star(these, unstar) }
                }
            }
            SelectionAction(Glyph.Bin, "Delete", selected.isNotEmpty(), danger = true) {
                // An empty chat has nothing to show, so deleting all of it goes back too.
                val everything = selected.size == messages.size
                trash(selected, picked::close)
                if (everything) back()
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
            Icon(Glyph.Note, null, Modifier.size(20.dp))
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
        from = lines.find { it.id == (choice as? LineChoice.Ready)?.id }?.label.takeIf { lines.size > 1 },
        choose = { picking = true }.takeIf { lines.size > 1 || choice !is LineChoice.Ready },
    )
    if (picking && lines.isNotEmpty())
        ChirlSheet("Send from", { picking = false }) {
            Group {
                lines.forEach { line ->
                    AnswerRow(line.label, chosen = line.id == (choice as? LineChoice.Ready)?.id) {
                        picking = false
                        problem = null
                        model.change { it.copy(lines = it.lines + (address to line.id)) }
                    }
                }
            }
        }
}

@Composable
internal fun VideoButton(person: Person?, number: String) {
    var asking by remember { mutableStateOf(false) }
    SpringIconButton({ asking = true }) { Icon(Glyph.Video, "Video call") }
    if (asking)
        VideoSheet(person ?: Person("", number, number, hue = 3), number) { asking = false }
}

@Composable
private fun Bubble(
    message: Interaction,
    download: () -> Unit,
    report: (String) -> Unit,
    go: (Screen) -> Unit,
    busy: Boolean,
    starred: Boolean,
    signs: List<String>,
    honest: String?,
    block: (() -> Unit)?,
    trust: () -> Unit,
    retry: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val mine = !message.incoming
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        val shape = if (mine) Corners.Mine else Corners.Theirs
        val links = signs.isNotEmpty() && findLinks(message.written).isNotEmpty()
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
            Said(mine) {
                Text(
                    // A suspicious link stays off until the person says that the sender is fine.
                    if (signs.isNotEmpty()) struckLinks(text)
                    // A link in your own bubble keeps the colour of the words, which is easy to read there.
                    else linked(text, if (mine) colors.onPrimary else colors.primary),
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        if (message.code != null) CopyCode(message)
        if (message.failed || message.undelivered)
            TextButton(retry, enabled = !busy) {
                Icon(
                    Glyph.Warn,
                    null,
                    Modifier.size(16.dp),
                    tint = colors.error,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        message.undelivered -> "Not delivered. Send again"
                        message.unconfirmed -> "May not have sent. Send again"
                        else -> "Not sent. Retry"
                    },
                    color = colors.error,
                )
            }
        else
            Row(
                Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (starred) Icon(Glyph.StarOn, "Starred", Modifier.size(14.dp), colors.primary)
                Text(
                    message.time +
                        when {
                            links -> ", link turned off"
                            !mine -> ""
                            message.pending -> ", sending"
                            message.delivered -> ", delivered"
                            else -> ", sent"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        if (signs.isNotEmpty()) ScamCard(signs, honest?.takeIf { BILLS.containsMatchIn(text) }, block, trust)
    }
}

/** A scam that talks about a bill can be checked against the real one. */
private val BILLS = Regex("""\b(?:bill|electric\w*|power|gas|water)\b""", RegexOption.IGNORE_CASE)

/** Says why, so the person can judge. */
@Composable
private fun ScamCard(signs: List<String>, honest: String?, block: (() -> Unit)?, trust: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SpeakCard(Modifier.padding(top = 16.dp), colors.errorContainer, colors.onErrorContainer, padding = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(Glyph.Warn, null, Modifier.size(30.dp))
            Text("This may be a scam", style = MaterialTheme.typography.headlineSmall.copy(fontSize = 27.sp, lineHeight = 31.sp))
        }
        Column(Modifier.padding(start = 4.dp)) {
            signs.forEach { sign ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("•", Modifier.silent())
                    Text(sign, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp))
                }
            }
        }
        honest?.let { Text("Your real bills come from $it.", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp)) }
        Joined(
            listOfNotNull(block?.let { Part("Block", Glyph.Shield, tap = it) }, Part("Not a scam", tap = trust)),
            quiet = colors.background,
            main = if (block != null) 0 else -1,
            height = 60.dp,
            round = 28.dp,
            strong = colors.error,
            onStrong = colors.onError,
        )
    }
}

/** The words as they came, with each link struck out and not tappable. */
@Composable
private fun struckLinks(text: String): AnnotatedString {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    return remember(text, quiet) {
        buildAnnotatedString {
            append(text)
            findLinks(text).forEach { addStyle(SpanStyle(color = quiet, textDecoration = TextDecoration.LineThrough), it.range.first, it.range.last + 1) }
        }
    }
}

/** Web and mail addresses underlined in the link colour. Tapping one opens it. */
@Composable
internal fun linked(text: String, color: Color = MaterialTheme.colorScheme.primary): AnnotatedString {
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
