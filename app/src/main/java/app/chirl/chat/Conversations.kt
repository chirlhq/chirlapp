package app.chirl.chat

import androidx.compose.ui.draw.clip
import app.chirl.look.*
import app.chirl.smart.Lane
import app.chirl.smart.Payment
import app.chirl.smart.threadLane
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.phone.placeVoiceCall
import app.chirl.sms.*
import app.chirl.phone.displayNumber
import app.chirl.phone.VideoSheet
import androidx.compose.ui.semantics.heading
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
    // What waits stands first, so nothing new is ever below the edge of the screen.
    val waiting = remember(inLane, archive, lane) { if (archive || lane != Lane.Personal) emptyList() else inLane.filter { it.unread > 0 } }
    val shown =
        remember(shelf, inLane, archive, unreadOnly, waiting) {
            if (archive) shelf
            else if (unreadOnly) inLane.filter { it.unread > 0 }
            else if (waiting.isEmpty()) inLane
            else waiting + inLane.filter { it.unread == 0 }
        }
    val draftFor = remember(state.drafts) { state.drafts.orEmpty().associateBy { addressKey(it.number) } }
    var moving by remember { mutableStateOf(false) }
    var keeping by remember { mutableStateOf(false) }
    val access = state.grants[Access.Sms]
    val paid = remember(state.payments) { state.payments.associateBy { it.id } }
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
    val less =
        if (!selecting) emptyList()
        else {
            val keys = selected.map { it.address }.toSet()
            val unpin = keys.isNotEmpty() && prefs.pinned.containsAll(keys)
            listOf(
                Part(if (unpin) "Unpin" else "Pin", Glyph.Pin, enabled = keys.isNotEmpty()) {
                    // Undo gives back exactly the ones that were pinned before.
                    val before = prefs.pinned.intersect(keys)
                    model.change { it.copy(pinned = if (unpin) it.pinned - keys else it.pinned + keys) }
                    picked.close()
                    model.notices.offer(if (unpin) "Unpinned" else "Pinned", "Undo") {
                        model.change { it.copy(pinned = it.pinned - keys + before) }
                    }
                },
                Part("Move to…", Glyph.Swap, enabled = keys.isNotEmpty() && selected.none { it.latest.members.isNotEmpty() }) { moving = true },
            )
        }
    if (archive)
        PageHead(detail = if (shelf.isEmpty()) null else "A new text brings them back") {
            SpringIconButton({ go(Screen(Page.Search)) }) { Icon(Glyph.Search, "Search") }
        }
    else
        PageHead {
            SpringIconButton({ go(Screen(Page.Starred)) }) { Icon(Glyph.Star, "Starred texts") }
            MoreMenu(
                go,
                if (shown.isNotEmpty() && handled) picked::start else null,
                unreadOnly,
                if (handled) ({ model.places.unread(!unreadOnly) }) else null,
            )
        }
    if (selecting)
        SelectionTop(selected.size, shown.size, picked::close, less) { all ->
            picked.choose(if (all) shown.map { it.address } else emptyList())
        }
    ListWithAction(
        "New message",
        Glyph.Edit,
        { go(Screen(Page.NewMessage)) },
        // The button beside the tabs does this.
        show = false,
    ) { room ->
    LazyColumn(Modifier.fillMaxSize().padding(top = if (archive && !selecting) 8.dp else 0.dp), list, contentPadding = room) {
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
            item { SectionHead("Drafts") }
            items(draftOnly, key = { "draft-" + it.number }) { draft ->
                MenuRow(
                    Glyph.Edit,
                    groupMembers(draft.number)?.let { state.groupName(it) }
                        ?: state.owner(draft.number)?.name
                        ?: app.chirl.phone.displayNumber(draft.number),
                    draft.body.take(70),
                ) {
                    go(Screen(Page.Chat, draft.number))
                }
            }
        }
        if (handled)
            when (state.messages) {
                Content.Loading -> {
                    item {
                        StateHead("Sorting your texts", "People first, then money, updates and offers.")
                    }
                    item { WaitingRows() }
                }
                Content.Retry -> item { Failed("Couldn’t read your messages", model::retry) }
                else -> {
                    val top = !archive && !selecting && !unreadOnly
                    if (top && lane == Lane.Personal) item(key = "code") { LiveStrip(state) }
                    if (top && lane == Lane.Updates) item(key = "updates") { UpdatesTop(state, go) }
                    if (top && lane == Lane.Offers)
                        item(key = "offers") {
                            OffersTop(state, inLane, go) { old -> trash(old) {} }
                        }
                    if (top && lane == Lane.Money) item(key = "money") { MoneyTop(state, go) }
                    if (unreadOnly && !archive && !selecting)
                        item(key = "unread") { SectionHead("Only unread", action = "Show all") { model.places.unread(false) } }
                    else if (top && lane != Lane.Personal && shown.isNotEmpty()) item(key = "texts") { SectionHead("Texts") }
                    if (shown.isEmpty())
                        item {
                            if (archive)
                                EmptyState(
                                    Art.Trays,
                                    "Nothing archived",
                                    "Archived conversations wait here until a new message arrives.",
                                )
                            else if (unreadOnly && inLane.isNotEmpty()) EmptyState(Art.Trays, "All read in ${lane.title}")
                            else if (open.isEmpty()) EmptyState(Art.Trays, "No messages yet")
                            else EmptyState(Art.Trays, "Nothing in ${lane.title}")
                        }
                    val split = top && waiting.isNotEmpty()
                    fun rows(list: List<Conversation>) =
                    items(
                        list,
                        key = { "thread-" + it.address },
                        contentType = { "thread" },
                    ) { conversation ->
                        Box(if (LocalReducedMotion.current) Modifier else Modifier.animateItem()) {
                            val row = @Composable {
                                ConversationRow(
                                    conversation,
                                    state,
                                    draftFor[conversation.address],
                                    selecting,
                                    selected = conversation.address in picked.ids,
                                    lane = if (archive) laneOf(conversation) else lane,
                                    payment = paid[conversation.latest.id],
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
                                    Swipe(if (archive) "Unarchive" else "Archive", if (archive) Glyph.Unarchive else Glyph.Archive, leaves = true) {
                                        shelve(!archive)
                                        model.notices.offer(moved(1, if (archive) "back" else "to Archived"), "Undo") { shelve(archive) }
                                    },
                                    row,
                                )
                            } else row()
                        }
                    }
                    if (split) {
                        item(key = "waiting") {
                            SectionHead("Unread", action = "Mark all read") {
                                model.markRead(waiting.flatMap { it.messages }.filter { it.unread })
                            }
                        }
                        rows(waiting)
                        if (shown.size > waiting.size) item(key = "earlier") { SectionHead("Earlier") }
                        rows(shown.drop(waiting.size))
                    } else rows(shown)
                    if (archive && shown.isNotEmpty() && !selecting)
                        item(key = "how") { Footnote("Hold a conversation to select it, then unarchive.") }
                    // What a lane keeps beside its texts stands under them, so the texts come first.
                    if (top && lane == Lane.Money)
                        item(key = "accounts") {
                            MenuRow(Glyph.Wallet, "Accounts", "Payments and bills, by account", quiet = true) { go(Screen(Page.Accounts)) }
                        }
                    if (top && lane == Lane.Updates)
                        item(key = "codes") {
                            MenuRow(
                                Glyph.Key,
                                "Codes",
                                when (val days = prefs.codesFor) {
                                    0 -> "Kept until you delete them"
                                    1 -> "Cleared after a day"
                                    else -> "Cleared after $days days"
                                },
                                quiet = true,
                            ) {
                                go(Screen(Page.Codes))
                            }
                        }
                    if (top && lane == Lane.Offers)
                        item(key = "rule") {
                            MenuRow(
                                Glyph.Bin,
                                "Clear old offers",
                                if (prefs.offersFor == 0) "Off. Offers stay until you delete them" else "Older than ${prefs.offersFor} days go to Trash",
                                quiet = true,
                            ) {
                                keeping = true
                            }
                        }
                    if (!archive && !selecting && shelf.isNotEmpty())
                        item(key = "archived") {
                            MenuRow(Glyph.Archive, "Archived", if (shelf.size == 1) "1 conversation" else "${shelf.size} conversations", quiet = true) {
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
                    QuietButton("Open SMS app") {
                        launchExternal(
                            context,
                            Intent.makeMainSelectorActivity(
                                Intent.ACTION_MAIN,
                                Intent.CATEGORY_APP_MESSAGING,
                            ),
                        )
                    }
                }
            }
        }
    }
    }
    if (moving) {
        val one = selected.singleOrNull()?.latest
        MoveSheet(
            one?.let { senderTitle(it.number, selected.single().messages) },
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
            SelectionAction(
                Glyph.Read,
                "Read",
                selected.any { it.unread > 0 },
            ) {
                model.markRead(selected.flatMap { it.messages }.filter { it.unread })
                picked.close()
                model.notices.tell(if (keys.size == 1) "Marked as read" else "${keys.size} marked as read")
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
                if (archive) "Unarchive" else "Archive",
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
    lane: Lane,
    payment: Payment?,
    hold: () -> Unit,
    open: () -> Unit,
) {
    val latest = conversation.latest
    val colors = MaterialTheme.colorScheme
    val person = state.directory.person(latest.personId)
    val group = latest.members.isNotEmpty()
    val name =
        if (group) state.groupName(latest.members)
        else person?.name ?: senderTitle(latest.number, conversation.messages)
    val unread = conversation.unread > 0
    val weight = if (unread) FontWeight.SemiBold else FontWeight.Normal
    val beside = LocalBeside.current?.takeIf { it.page == Page.Chat }?.id
    val here = beside != null && addressKey(beside) == conversation.address
    Row(
        Modifier.fillMaxWidth()
            .bleed()
            .clip(Corners.Row)
            .background(if (selected) colors.surfaceContainer else lit(here).takeOrElse { Color.Transparent })
            .combinedClickable(onLongClickLabel = "Select", onLongClick = hold, onClick = open)
            .semantics { this.selected = selected || here }
            .heightIn(min = 72.dp)
            .padding(horizontal = 4.dp + Bleed, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SenderFace(conversation, person, lane, payment, state)
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    name,
                    Modifier.weight(1f, fill = false),
                    fontWeight = FontWeight.SemiBold,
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
if (draft != null) "Draft: " + draft.body else rowWords(latest, payment),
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
        // The tick takes the place of the time, so nothing else in the row moves.
        if (selecting) CheckBox(selected)
        else Column(Modifier.align(Alignment.Top).padding(top = 6.dp), Arrangement.spacedBy(4.dp), Alignment.End) {
            Text(rowTime(latest.timestamp), style = MaterialTheme.typography.bodySmall, color = if (unread) colors.primary else colors.onSurfaceVariant)
            if (unread)
                Box(
                    Modifier.defaultMinSize(20.dp, 20.dp)
                        .background(colors.primary, CircleShape)
                        .padding(horizontal = 6.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "${conversation.unread} unread" },
                    Alignment.Center,
                ) {
                    Text(
                        conversation.unread.toString(),
                        Modifier.silent(),
                        color = colors.onPrimary,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    )
                }
        }
    }
}

